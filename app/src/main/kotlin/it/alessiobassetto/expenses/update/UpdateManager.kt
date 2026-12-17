package it.alessiobassetto.expenses.update

import android.content.Context
import android.util.Log
import it.alessiobassetto.expenses.data.prefs.DevicePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: AppVersion) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val read: Long, val total: Long) : UpdateState
    /** APK verificato e passato ad Android: si aspetta la conferma dell'utente nella finestra di sistema. */
    data class Installing(val release: ReleaseInfo) : UpdateState
    data class Failed(val message: String, val release: ReleaseInfo? = null) : UpdateState
}

/**
 * Controllo, download e installazione degli aggiornamenti. Non parte mai da solo: lo avvia il pulsante
 * nelle impostazioni o, se l'hai attivato, il controllo settimanale. Lo stato vive qui e non nella
 * schermata, così un download continua anche se cambi pagina.
 */
class UpdateManager(
    context: Context,
    private val prefs: DevicePrefs,
    private val scope: CoroutineScope,
    private val releases: GitHubReleases,
    val installed: AppVersion,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    private val downloadDir: File get() = File(appContext.cacheDir, "updates")

    /** Controllo chiesto dall'utente. */
    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            _state.value = try {
                val latest = fetchLatest()
                if (latest.version > installed) UpdateState.Available(latest) else UpdateState.UpToDate(latest.version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Controllo aggiornamenti non riuscito", e)
                UpdateState.Failed(describe(e))
            }
        }
    }

    /**
     * L'ultima release pubblicata. Il controllo conta come fatto se GitHub ha risposto, anche con "nessuna
     * release": solo un problema di rete fa riprovare il giorno dopo il controllo settimanale.
     */
    suspend fun fetchLatest(): ReleaseInfo {
        try {
            val latest = withContext(Dispatchers.IO) { releases.latest() }
            prefs.setLastUpdateCheckAt(System.currentTimeMillis())
            return latest
        } catch (e: UpdateException) {
            prefs.setLastUpdateCheckAt(System.currentTimeMillis())
            throw e
        }
    }

    fun downloadAndInstall(release: ReleaseInfo) {
        if (job?.isActive == true) return
        job = scope.launch {
            val dir = downloadDir
            val apk = File(dir, "Expenses-${release.version}.apk")
            try {
                _state.value = UpdateState.Downloading(release, 0, release.apk.size)
                withContext(Dispatchers.IO) {
                    dir.deleteRecursively()
                    if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Cartella temporanea non disponibile")
                    val expected = releases.expectedSha256(release)
                    var lastPercent = -1L
                    releases.download(release, expected, apk) { read, total ->
                        // Un aggiornamento per punto percentuale basta alla barra.
                        val percent = if (total > 0) read * 100 / total else read / PROGRESS_STEP_BYTES
                        if (percent != lastPercent) {
                            lastPercent = percent
                            _state.value = UpdateState.Downloading(release, read, total)
                        }
                    }
                    ApkInstaller.verify(appContext, apk)
                    _state.value = UpdateState.Installing(release)
                    ApkInstaller.install(appContext, apk)
                }
            } catch (e: CancellationException) {
                _state.value = UpdateState.Available(release)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Aggiornamento non riuscito", e)
                _state.value = UpdateState.Failed(describe(e), release)
            } finally {
                // L'installatore ha già la sua copia: il file scaricato non serve più.
                withContext(Dispatchers.IO + NonCancellable) { dir.deleteRecursively() }
            }
        }
    }

    fun cancelDownload() {
        job?.cancel()
    }

    internal fun onInstalled() {
        // Di norma Android chiude l'app per sostituirla e questo stato non si vede.
        _state.value = UpdateState.Idle
    }

    internal fun onInstallFailed(message: String) {
        val release = when (val s = _state.value) {
            is UpdateState.Installing -> s.release
            is UpdateState.Failed -> s.release
            else -> null
        }
        _state.value = UpdateState.Failed(message, release)
    }

    companion object {
        private const val TAG = "Updates"
        private const val PROGRESS_STEP_BYTES = 256L * 1024

        fun describe(e: Throwable): String = when (e) {
            is UpdateException -> e.message ?: "Aggiornamento non riuscito"
            is UnknownHostException, is ConnectException -> "Nessuna connessione con GitHub: controlla la rete e riprova"
            is SocketTimeoutException -> "GitHub non risponde: riprova più tardi"
            is SSLException -> "Connessione sicura non riuscita: controlla data e ora del telefono e riprova"
            is SecurityException -> "Android non permette l'installazione: concedi il permesso e riprova"
            is IOException -> "Errore di rete o di spazio sul telefono: riprova"
            else -> "Aggiornamento non riuscito"
        }
    }
}
