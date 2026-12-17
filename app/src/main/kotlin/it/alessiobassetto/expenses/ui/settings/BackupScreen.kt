package it.alessiobassetto.expenses.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.alessiobassetto.expenses.data.backup.BackupException
import it.alessiobassetto.expenses.data.backup.BackupFile
import it.alessiobassetto.expenses.data.backup.BackupSummary
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.LocalContainer
import it.alessiobassetto.expenses.ui.common.LocalMessages
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.common.errorText
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme
import it.alessiobassetto.expenses.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

private const val MIN_PASSPHRASE = 8

/** Il backup in chiaro va ricordato solo come opzione esplicita: di default si cifra. */
@Composable
fun BackupScreen() {
    val nav = LocalNav.current
    val container = LocalContainer.current
    val messages = LocalMessages.current
    val context = LocalContext.current
    val device by container.prefs.settings.collectAsStateWithLifecycle(initialValue = null)

    var encrypt by rememberSaveable { mutableStateOf(true) }
    // remember e non rememberSaveable: la passphrase non finisce nello stato salvato dell'activity.
    val passphrase = remember { TextFieldState() }
    val confirm = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Pair<Uri, BackupFile>?>(null) }
    var restorePassphraseFor by remember { mutableStateOf<Uri?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }

    fun read(uri: Uri, secret: CharArray?) {
        busy = true
        container.appScope.launch {
            try {
                val file = container.backup.readFrom(context.contentResolver, uri, secret)
                pendingRestore = uri to file
                restorePassphraseFor = null
                restoreError = null
            } catch (e: BackupException.PassphraseRequired) {
                restorePassphraseFor = uri
                restoreError = null
            } catch (e: BackupException.WrongPassphraseOrCorrupted) {
                restorePassphraseFor = uri
                restoreError = e.message
            } catch (e: Exception) {
                restorePassphraseFor = null
                messages.show(errorText(e))
            } finally {
                secret?.fill(' ')
                busy = false
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val secret = if (encrypt) passphrase.text.toString().toCharArray() else null
        busy = true
        container.appScope.launch {
            try {
                val result = container.backup.exportTo(context.contentResolver, uri, secret)
                container.prefs.setLastBackupAt(System.currentTimeMillis())
                val s = result.summary
                messages.show(
                    "Backup salvato" + (if (result.encrypted) " e cifrato" else "") + ": ${Fmt.count(s.movements, "movimento", "movimenti")}" +
                        if (result.warnings.isNotEmpty()) " (${Fmt.count(result.warnings.size, "avviso", "avvisi")} sui dati)" else "",
                )
                withContext(Dispatchers.Main) {
                    passphrase.clearText()
                    confirm.clearText()
                }
            } catch (e: Exception) {
                messages.show(errorText(e))
            } finally {
                secret?.fill(' ')
                busy = false
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read(uri, null)
    }

    SubScreen(title = "Backup e ripristino", onBack = nav::back) { padding ->
        ScreenList(padding) {
            item {
                SectionCard {
                    Text(
                        "I dati vivono solo su questo telefono. Un backup è un file che salvi dove vuoi (cartella Download, chiavetta, PC): " +
                            "l'app non lo carica da nessuna parte.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    LabelValue(
                        "Ultimo backup",
                        device?.lastBackupAtMillis?.let { Fmt.dateTime(Instant.ofEpochMilli(it)) } ?: "mai",
                        valueColor = if (device?.lastBackupAtMillis == null) AppTheme.colors.warning else androidx.compose.ui.graphics.Color.Unspecified,
                    )
                }
            }
            item {
                SectionCard(title = "Esporta") {
                    SwitchRow(
                        "Cifra con una passphrase",
                        encrypt,
                        { encrypt = it },
                        subtitle = "AES-256-GCM. Senza passphrase il file è leggibile da chiunque lo apra.",
                    )
                    if (encrypt) {
                        SecretField(passphrase, "Passphrase (almeno $MIN_PASSPHRASE caratteri)")
                        SecretField(confirm, "Ripeti la passphrase", isError = confirm.text.isNotEmpty() && confirm.text.toString() != passphrase.text.toString())
                        Muted("Se la dimentichi, il backup non si può più aprire: nessuno può recuperarla.")
                    }
                    val ready = !busy && (!encrypt || (passphrase.text.length >= MIN_PASSPHRASE && passphrase.text.toString() == confirm.text.toString()))
                    Button(
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            container.appLock.allowExternalActivity()
                            exportLauncher.launch(container.backup.suggestedFileName(encrypt))
                        },
                    ) { Text(if (busy) "Attendi..." else "Scegli dove salvare") }
                }
            }
            item {
                SectionCard(title = "Ripristina", accent = AppTheme.colors.warning) {
                    Text(
                        "Il ripristino sostituisce tutti i dati attuali con quelli del backup. Prima viene salvata in automatico una copia " +
                            "di sicurezza dei dati attuali nella memoria privata dell'app.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            container.appLock.allowExternalActivity()
                            importLauncher.launch(arrayOf("*/*"))
                        },
                    ) { Text("Scegli un file di backup") }
                }
            }
        }
    }

    restorePassphraseFor?.let { uri ->
        val secret = remember(uri) { TextFieldState() }
        AlertDialog(
            onDismissRequest = { restorePassphraseFor = null; restoreError = null },
            title = { Text("Backup cifrato") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    restoreError?.let { Text(it, color = AppTheme.colors.debt) }
                    SecretField(secret, "Passphrase")
                }
            },
            confirmButton = {
                TextButton(enabled = secret.text.isNotEmpty() && !busy, onClick = { read(uri, secret.text.toString().toCharArray()); secret.clearText() }) { Text("Apri") }
            },
            dismissButton = { TextButton(onClick = { restorePassphraseFor = null; restoreError = null }) { Text("Annulla") } },
        )
    }

    pendingRestore?.let { (_, file) ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Ripristinare questo backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LabelValue("Creato il", Fmt.dateTime(file.exportedAt))
                    LabelValue("Versione app", file.appVersion)
                    SummaryLines(file.data.summary())
                    Spacer(Modifier.height(4.dp))
                    Text("Tutti i dati attuali verranno sostituiti.", color = AppTheme.colors.debt)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    busy = true
                    container.appScope.launch {
                        try {
                            val result = container.backup.restore(file)
                            WidgetUpdater.refreshNow(context.applicationContext)
                            messages.show("Ripristino completato: ${Fmt.count(result.summary.movements, "movimento", "movimenti")}")
                        } catch (e: Exception) {
                            messages.show(errorText(e))
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Ripristina", color = AppTheme.colors.debt) }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Annulla") } },
        )
    }
}

@Composable
private fun SummaryLines(s: BackupSummary) {
    LabelValue("Movimenti", s.movements.toString())
    if (s.firstMovement != null && s.lastMovement != null) {
        Muted("dal ${Fmt.date(s.firstMovement)} al ${Fmt.date(s.lastMovement)}")
    }
    LabelValue("Scadenze e abbonamenti", s.scheduledPayments.toString())
    LabelValue("Finanziamenti", s.externalLoans.toString())
    LabelValue("Prestiti dal Fondo", s.internalLoans.toString())
}

@Composable
private fun SecretField(state: TextFieldState, label: String, isError: Boolean = false) {
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        isError = isError,
        modifier = Modifier.fillMaxWidth(),
    )
}
