package it.alessiobassetto.expenses.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import it.alessiobassetto.expenses.widget.appContainer
import java.io.File

/**
 * Consegna l'APK verificato all'installatore di Android. È sempre Android a chiedere conferma
 * all'utente, e rifiuta da sé un APK firmato con una chiave diversa: qui si controlla prima, per
 * spiegare il problema in italiano invece di un generico "App non installata".
 */
object ApkInstaller {

    /** Android 8+: l'utente deve permettere a questa app di installare app (una volta, dalle impostazioni). */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())

    /** Stesso pacchetto, versione più nuova, stessa chiave di firma. */
    fun verify(context: Context, apk: File) {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk) ?: throw UpdateException("Il file scaricato non è un APK valido")
        if (archive.packageName != context.packageName) throw UpdateException("L'APK scaricato non è di questa app: scartato")

        val installed = installedInfo(pm, context.packageName)
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            throw UpdateException("L'APK scaricato non è più recente della versione installata")
        }

        val current = signers(installed, history = false)
        val incoming = signers(archive, history = true)
        // Se il sistema non espone i certificati dell'archivio, decide l'installatore (che controlla comunque).
        if (current.isNotEmpty() && incoming.isNotEmpty() && !incoming.containsAll(current)) {
            throw UpdateException(
                "L'aggiornamento è firmato con una chiave diversa da quella dell'app installata: Android non lo accetterebbe. " +
                    "Succede se l'app installata è una build di prova o è stata firmata con un'altra chiave.",
            )
        }
    }

    /** Apre una sessione dell'installatore; la conferma arriva come richiesta di Android a [UpdateInstallReceiver]. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Sempre la conferma esplicita dell'utente, anche quando Android potrebbe farne a meno.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("expenses.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName),
                    // Mutabile: è l'installatore a riempire stato ed eventuale richiesta di conferma.
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(callback.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(apk.path, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
    }

    /**
     * Impronte SHA-256 dei certificati. Con [history] si includono anche le chiavi precedenti dichiarate
     * dall'APK (rotazione della chiave): un aggiornamento firmato con una chiave ruotata resta valido.
     */
    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo, history: Boolean): Set<String> {
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            when {
                signing.hasMultipleSigners() -> signing.apkContentsSigners
                history -> signing.signingCertificateHistory
                else -> signing.apkContentsSigners
            } ?: return emptySet()
        } else {
            info.signatures ?: return emptySet()
        }
        return signatures.map { Checksums.sha256(it.toByteArray()) }.toSet()
    }

    fun failureMessage(status: Int, detail: String?): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "Installazione annullata"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android ha bloccato l'installazione"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "L'aggiornamento è in conflitto con l'app installata (chiave di firma diversa?)"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "L'aggiornamento non è compatibile con questo telefono"
        PackageInstaller.STATUS_FAILURE_INVALID -> "L'APK non è valido"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Spazio insufficiente per installare l'aggiornamento"
        else -> "Installazione non riuscita" + (detail?.takeIf(String::isNotBlank)?.let { ": $it" } ?: "")
    }
}

/**
 * Riceve le risposte dell'installatore. Non esportato: arriva solo tramite il PendingIntent creato
 * dall'app stessa in [ApkInstaller.install].
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val container = context.appContainer
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    container.updates.onInstallFailed(ApkInstaller.failureMessage(PackageInstaller.STATUS_FAILURE, null))
                    return
                }
                // La finestra di conferma di Android è un'uscita momentanea: non deve far scattare il blocco.
                container.appLock.allowExternalActivity()
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Log.w(TAG, "Conferma di installazione non avviata", e)
                    container.updates.onInstallFailed("Android non ha mostrato la richiesta di installazione: riprova con l'app aperta")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> container.updates.onInstalled()
            else -> container.updates.onInstallFailed(
                ApkInstaller.failureMessage(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)),
            )
        }
    }

    private companion object {
        const val TAG = "UpdateInstall"
    }
}
