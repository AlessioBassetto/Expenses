package it.alessiobassetto.expenses.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.alessiobassetto.expenses.BuildConfig
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.LocalContainer
import it.alessiobassetto.expenses.ui.common.LocalMessages
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.Progress
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme
import it.alessiobassetto.expenses.update.ApkInstaller
import it.alessiobassetto.expenses.update.ReleaseInfo
import it.alessiobassetto.expenses.update.UpdatePolicy
import it.alessiobassetto.expenses.update.UpdateSchedule
import it.alessiobassetto.expenses.update.UpdateState
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale

/** Aggiornamenti da GitHub Releases: niente parte senza un tuo tocco, tranne il controllo settimanale se lo attivi. */
@Composable
fun UpdatesScreen() {
    val nav = LocalNav.current
    val container = LocalContainer.current
    val messages = LocalMessages.current
    val context = LocalContext.current
    val device by container.prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    val state by container.updates.state.collectAsStateWithLifecycle()
    // Il permesso si concede fuori dall'app: lo si rilegge ogni volta che si torna qui.
    var canInstall by remember { mutableStateOf(ApkInstaller.canInstall(context)) }
    LifecycleResumeEffect(Unit) {
        canInstall = ApkInstaller.canInstall(context)
        onPauseOrDispose { }
    }

    fun openExternal(intent: Intent) {
        container.appLock.allowExternalActivity()
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            messages.show("Nessuna app del telefono può aprire questa pagina")
        }
    }

    SubScreen(title = "Aggiornamenti", onBack = nav::back) { padding ->
        ScreenList(padding) {
            item {
                SectionCard {
                    LabelValue("Versione installata", BuildConfig.VERSION_NAME)
                    LabelValue(
                        "Ultimo controllo",
                        device?.lastUpdateCheckAtMillis?.let { Fmt.dateTime(Instant.ofEpochMilli(it)) } ?: "mai",
                    )
                    Spacer(Modifier.height(4.dp))
                    Muted(
                        "Il controllo legge la pagina pubblica delle release del progetto su GitHub. Non invia nessun dato " +
                            "dell'app: GitHub vede solo l'indirizzo IP del telefono, come per qualsiasi sito.",
                    )
                }
            }
            item {
                SectionCard {
                    val auto = device?.autoUpdateCheck ?: false
                    SwitchRow(
                        "Controllo automatico settimanale",
                        auto,
                        { enabled ->
                            container.appScope.launch {
                                container.prefs.setAutoUpdateCheck(enabled)
                                UpdateSchedule.apply(context.applicationContext, enabled)
                            }
                        },
                        subtitle = "Spento: l'app si collega solo quando premi il pulsante. Acceso: una volta a settimana, " +
                            "con una notifica se c'è una versione nuova. Non scarica né installa nulla da solo.",
                        enabled = device != null,
                    )
                }
            }
            item {
                StateCard(
                    state = state,
                    canInstall = canInstall,
                    onCheck = container.updates::check,
                    onInstall = container.updates::downloadAndInstall,
                    onCancel = container.updates::cancelDownload,
                    onAllowInstall = { openExternal(ApkInstaller.permissionIntent(context)) },
                    onOpenPage = { url -> if (UpdatePolicy.isTrustedUrl(url)) openExternal(Intent(Intent.ACTION_VIEW, url.toUri())) },
                )
            }
            item {
                SectionCard(title = "Come funziona") {
                    Muted(
                        "1. L'app scarica l'APK della release e ne verifica lo SHA-256.\n" +
                            "2. Controlla che sia questa app, più recente e firmata con la stessa chiave.\n" +
                            "3. Android ti chiede conferma: i dati restano dove sono.",
                    )
                }
            }
        }
    }
}

@Composable
private fun StateCard(
    state: UpdateState,
    canInstall: Boolean,
    onCheck: () -> Unit,
    onInstall: (ReleaseInfo) -> Unit,
    onCancel: () -> Unit,
    onAllowInstall: () -> Unit,
    onOpenPage: (String) -> Unit,
) {
    SectionCard(accent = accentFor(state)) {
        when (state) {
            UpdateState.Idle -> {
                Text("Cerca una versione nuova su GitHub.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onCheck, modifier = Modifier.fillMaxWidth()) { Text("Controlla aggiornamenti") }
            }
            UpdateState.Checking -> {
                Text("Controllo in corso…", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is UpdateState.UpToDate -> {
                Text("Hai già l'ultima versione.", style = MaterialTheme.typography.bodyLarge, color = AppTheme.colors.saving)
                Muted("Ultima pubblicata: ${state.latest}")
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onCheck, modifier = Modifier.fillMaxWidth()) { Text("Controlla di nuovo") }
            }
            is UpdateState.Available -> {
                ReleaseSummary(state.release)
                Spacer(Modifier.height(8.dp))
                if (canInstall) {
                    Button(onClick = { onInstall(state.release) }, modifier = Modifier.fillMaxWidth()) { Text("Scarica e installa") }
                } else {
                    Text(
                        "Per installare, Android deve permettere a Expenses di installare app. Lo concedi una volta, " +
                            "poi torna qui.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppTheme.colors.warning,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onAllowInstall, modifier = Modifier.fillMaxWidth()) { Text("Consenti l'installazione") }
                }
                PageLink(state.release, onOpenPage)
            }
            is UpdateState.Downloading -> {
                Text("Download della versione ${state.release.version}…", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                if (state.total > 0) {
                    Progress((state.read.toFloat() / state.total).coerceIn(0f, 1f), MaterialTheme.colorScheme.primary)
                    Muted("${bytes(state.read)} di ${bytes(state.total)}")
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Muted(bytes(state.read))
                }
                TextButton(onClick = onCancel) { Text("Annulla") }
            }
            is UpdateState.Installing -> {
                Text("Conferma l'installazione nella finestra di Android.", style = MaterialTheme.typography.bodyLarge)
                Muted("Al termine l'app si chiude e si riapre aggiornata, con tutti i dati. Se la finestra non è comparsa, riprova.")
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onInstall(state.release) }, modifier = Modifier.fillMaxWidth()) { Text("Riprova") }
            }
            is UpdateState.Failed -> {
                Text(state.message, style = MaterialTheme.typography.bodyMedium, color = AppTheme.colors.debt)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val release = state.release
                    if (release != null && canInstall) {
                        Button(onClick = { onInstall(release) }, modifier = Modifier.weight(1f)) { Text("Riprova") }
                        OutlinedButton(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Ricontrolla") }
                    } else {
                        Button(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Riprova") }
                    }
                }
                state.release?.let { PageLink(it, onOpenPage) }
            }
        }
    }
}

@Composable
private fun ReleaseSummary(release: ReleaseInfo) {
    Text(
        "Disponibile la versione ${release.version}",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = AppTheme.colors.saving,
    )
    val details = listOfNotNull(
        release.publishedAt?.let { "pubblicata il " + Fmt.dateTime(it) },
        release.apk.size.takeIf { it > 0 }?.let(::bytes),
    )
    if (details.isNotEmpty()) Muted(details.joinToString(" · "))
    if (release.notes.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text("Novità", style = MaterialTheme.typography.labelLarge)
        Muted(release.notes, maxLines = 12)
    }
}

@Composable
private fun PageLink(release: ReleaseInfo, onOpenPage: (String) -> Unit) {
    val url = release.pageUrl ?: return
    TextButton(onClick = { onOpenPage(url) }) { Text("Apri la release su GitHub") }
}

@Composable
private fun accentFor(state: UpdateState) = when (state) {
    is UpdateState.Available -> AppTheme.colors.saving
    is UpdateState.Failed -> AppTheme.colors.debt
    else -> null
}

private fun bytes(value: Long): String = when {
    value >= 1_048_576 -> String.format(Locale.ITALY, "%.1f MB", value / 1_048_576.0)
    value >= 1_024 -> String.format(Locale.ITALY, "%.0f kB", value / 1_024.0)
    else -> "$value byte"
}
