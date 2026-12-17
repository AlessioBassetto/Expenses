package it.alessiobassetto.expenses.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.alessiobassetto.expenses.BuildConfig
import it.alessiobassetto.expenses.data.prefs.ThemeMode
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.engine.calendar.ItalianCalendar
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.notifications.BackgroundWork
import it.alessiobassetto.expenses.security.BiometricUnlock
import it.alessiobassetto.expenses.security.Pin
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Keypad
import it.alessiobassetto.expenses.ui.common.KeypadKey
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.LocalContainer
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.LocalMessages
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.NavRow
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.lock.PinDots
import it.alessiobassetto.expenses.ui.nav.BackupRoute
import it.alessiobassetto.expenses.ui.nav.CategoriesRoute
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.nav.UpdatesRoute
import it.alessiobassetto.expenses.widget.WidgetUpdater
import kotlinx.coroutines.launch
import java.time.Instant

private data class FinanceSettings(
    val fixedMonthly: Money,
    val leadDays: Int,
    val notifyHour: Int,
    val patronDay: String?,
    val microThreshold: Money,
)

private enum class SettingsDialog { FIXED, PATRON, MICRO, PIN_SET, PIN_THEN_LOCK }

private val LEAD_OPTIONS = listOf(3, 7, 14, 30)
private val HOUR_OPTIONS = listOf(7, 8, 9, 12, 18, 20)
private val LOCK_AFTER = listOf(0 to "Subito", 30 to "30 s", 60 to "1 min", 300 to "5 min")

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val container = LocalContainer.current
    val messages = LocalMessages.current
    val actions = rememberActions()
    val context = LocalContext.current
    val device by container.prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    val finance by rememberLive {
        FinanceSettings(
            fixedMonthly = salary.standardFixedSavings(),
            leadDays = overview.defaultLeadDays(),
            notifyHour = settings.getLong(SettingKeys.ALERTS_NOTIFY_HOUR)?.toInt() ?: BackgroundWork.DEFAULT_NOTIFY_HOUR,
            patronDay = settings.get(SettingKeys.PATRON_DAY),
            microThreshold = reality.microThreshold(),
        )
    }
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    val biometricAvailable = BiometricUnlock.isAvailable(context)
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) messages.show("Senza permesso Android non mostra le notifiche: puoi concederlo dalle impostazioni di sistema")
    }

    fun device(block: suspend () -> Unit, refreshWidgets: Boolean = false) {
        container.appScope.launch {
            block()
            if (refreshWidgets) WidgetUpdater.refreshNow(context.applicationContext)
        }
    }

    SubScreen(title = "Impostazioni", onBack = nav::back) { padding ->
        ScreenList(padding) {
            val d = device
            val f = finance
            if (d == null || f == null) {
                item { Loading() }
                return@ScreenList
            }

            item { SectionTitle("Risparmio e stipendio") }
            item {
                SectionCard {
                    NavRow("Uscita fissa di risparmio", if (f.fixedMonthly.isPositive) "${Fmt.money(f.fixedMonthly)} al mese, scalata da ogni stipendio" else "Non impostata") {
                        dialog = SettingsDialog.FIXED
                    }
                    NavRow("Stipendio e giorno di paga", "Correzioni del singolo mese e piano debiti", "💶") { nav.go(SalaryRoute()) }
                    NavRow(
                        "Santo patrono",
                        f.patronDay?.let { "Festivo il " + it.split("-").reversed().joinToString("/") } ?: "Nessuno (conta per l'ultimo giorno lavorativo)",
                    ) { dialog = SettingsDialog.PATRON }
                }
            }

            item { SectionTitle("Avvisi e notifiche") }
            item {
                SectionCard {
                    Text("Preavviso predefinito delle scadenze", style = MaterialTheme.typography.bodyLarge)
                    ChoiceChips(LEAD_OPTIONS, f.leadDays, { "$it giorni" }, { days ->
                        actions.run(done = "Preavviso: $days giorni") { settings.putLong(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS, days.toLong()) }
                    })
                    Muted("Si può cambiare anche sulla singola scadenza.")
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        "Notifiche",
                        d.notificationsEnabled,
                        { enabled ->
                            device({ container.prefs.setNotificationsEnabled(enabled) })
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        subtitle = "Una sola notifica al giorno: scadenze nel giorno di preavviso e alla scadenza, stipendio da inserire",
                    )
                    if (d.notificationsEnabled) {
                        Text("Ora della notifica", style = MaterialTheme.typography.bodyMedium)
                        ChoiceChips(HOUR_OPTIONS, f.notifyHour, { hourLabel(it) }, { hour ->
                            actions.run(done = "Notifica alle ${hourLabel(hour)}") {
                                settings.putLong(SettingKeys.ALERTS_NOTIFY_HOUR, hour.toLong())
                                BackgroundWork.scheduleDaily(context.applicationContext, hour, replace = true)
                            }
                        })
                        TextButton(onClick = {
                            container.appLock.allowExternalActivity()
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                            )
                        }) { Text("Impostazioni di sistema delle notifiche") }
                    }
                }
            }

            item { SectionTitle("Sicurezza") }
            item {
                SectionCard {
                    SwitchRow(
                        "Blocco app",
                        d.lockEnabled,
                        { enabled ->
                            when {
                                !enabled -> device({ container.prefs.setLockEnabled(false); container.appLock.onLockSettingChanged() }, refreshWidgets = true)
                                (d.useBiometric && biometricAvailable) || d.hasPin ->
                                    device({ container.prefs.setLockEnabled(true); container.appLock.onLockSettingChanged() }, refreshWidgets = true)
                                else -> dialog = SettingsDialog.PIN_THEN_LOCK
                            }
                        },
                        subtitle = when {
                            biometricAvailable -> "Impronta, volto o blocco schermo del telefono"
                            d.hasPin -> "Con il PIN dedicato (il telefono non ha un blocco schermo)"
                            else -> "Il telefono non ha un blocco schermo: serve un PIN dedicato"
                        },
                    )
                    if (d.lockEnabled) {
                        SwitchRow(
                            "Sblocca con impronta / blocco schermo",
                            d.useBiometric,
                            { on ->
                                if (!on && !d.hasPin) {
                                    messages.show("Imposta prima un PIN dedicato: serve almeno un modo per sbloccare")
                                } else {
                                    device({ container.prefs.setUseBiometric(on) })
                                }
                            },
                            enabled = biometricAvailable,
                            subtitle = if (biometricAvailable) null else "Non disponibile: imposta un blocco schermo nel telefono",
                        )
                        Text("Blocca dopo", style = MaterialTheme.typography.bodyMedium)
                        ChoiceChips(LOCK_AFTER.map { it.first }, d.lockAfterSeconds, { s -> LOCK_AFTER.first { it.first == s }.second }, { s ->
                            device({ container.prefs.setLockAfterSeconds(s) })
                        })
                        Muted("Tempo in background prima che l'app chieda di nuovo lo sblocco.")
                        SwitchRow(
                            "Inserimento rapido senza sblocco",
                            d.quickAddWithoutUnlock,
                            { on -> device({ container.prefs.setQuickAddWithoutUnlock(on) }) },
                            subtitle = "\"+ Spesa\" dal widget e dalla scorciatoia si apre subito: non mostra saldi",
                        )
                    }
                    NavRow(
                        if (d.hasPin) "Cambia PIN dedicato" else "Imposta un PIN dedicato",
                        "Da ${Pin.MIN_LENGTH} a ${Pin.MAX_LENGTH} cifre, diverso da quello del telefono",
                    ) { dialog = SettingsDialog.PIN_SET }
                    if (d.hasPin) {
                        TextButton(onClick = {
                            if (d.lockEnabled && !(d.useBiometric && biometricAvailable)) {
                                messages.show("Senza PIN il blocco non avrebbe modo di sbloccarsi: attiva prima la biometria o disattiva il blocco")
                            } else {
                                device({ container.prefs.setPin(null, null) })
                                messages.show("PIN dedicato rimosso")
                            }
                        }) { Text("Rimuovi PIN dedicato") }
                    }
                    SwitchRow(
                        "Schermo protetto",
                        d.secureScreen,
                        { on -> device({ container.prefs.setSecureScreen(on) }) },
                        subtitle = "Niente screenshot e anteprima nascosta tra le app recenti",
                    )
                }
            }

            item { SectionTitle("Widget Home") }
            item {
                SectionCard {
                    SwitchRow(
                        "Nascondi importi nel widget Home",
                        d.hideWidgetAmounts,
                        { on -> device({ container.prefs.setHideWidgetAmounts(on) }, refreshWidgets = true) },
                        subtitle = "Le cifre diventano ••• € (per quando il telefono è in mano ad altri)",
                    )
                    SwitchRow(
                        "Nascondi in automatico con il blocco attivo",
                        d.hideWidgetWhenLocked,
                        { on -> device({ container.prefs.setHideWidgetWhenLocked(on) }, refreshWidgets = true) },
                    )
                }
            }

            item { SectionTitle("Aspetto e Dura Realtà") }
            item {
                SectionCard {
                    Text("Tema", style = MaterialTheme.typography.bodyLarge)
                    ChoiceChips(ThemeMode.entries, d.themeMode, {
                        when (it) { ThemeMode.DARK -> "Scuro"; ThemeMode.LIGHT -> "Chiaro"; ThemeMode.SYSTEM -> "Come il telefono" }
                    }, { mode -> device({ container.prefs.setThemeMode(mode) }, refreshWidgets = true) })
                    Spacer(Modifier.height(8.dp))
                    NavRow("Soglia micro-spese", "Sotto ${Fmt.money(f.microThreshold)} una spesa ripetuta conta come micro-spesa") {
                        dialog = SettingsDialog.MICRO
                    }
                    NavRow("Categorie", "Rinomina, aggiungi o archivia", "🏷️") { nav.go(CategoriesRoute) }
                }
            }

            item { SectionTitle("Dati") }
            item {
                SectionCard {
                    NavRow(
                        "Backup e ripristino",
                        d.lastBackupAtMillis?.let { "Ultimo backup: " + Fmt.dateTime(Instant.ofEpochMilli(it)) } ?: "Nessun backup fatto finora",
                        "💾",
                    ) { nav.go(BackupRoute) }
                    NavRow(
                        "Aggiornamenti",
                        if (d.autoUpdateCheck) "Controllo settimanale attivo" else "Controllo solo quando lo chiedi",
                        "🔄",
                    ) { nav.go(UpdatesRoute) }
                }
            }
            item {
                SectionCard {
                    LabelValue("Versione", BuildConfig.VERSION_NAME)
                    Muted(
                        "Tutti i dati restano su questo telefono: niente cloud, niente server, niente analytics. " +
                            "L'app si collega a internet solo per controllare gli aggiornamenti su GitHub, quando lo chiedi tu.",
                    )
                }
            }
        }
    }

    val f = finance
    when (dialog) {
        null -> {}
        SettingsDialog.FIXED -> AmountDialog(
            title = "Uscita fissa di risparmio",
            message = "Quanto mettere da parte ogni mese: viene scalato dallo stipendio appena lo inserisci e va nel Fondo. 0 per non usarla.",
            confirmLabel = "Salva",
            initial = f?.fixedMonthly,
            allowZero = true,
            onDismiss = { dialog = null },
        ) { amount, _ -> actions.run(done = "Quota fissa: ${Fmt.money(amount)} al mese") { salary.setStandardFixedSavings(amount) } }
        SettingsDialog.MICRO -> AmountDialog(
            title = "Soglia micro-spese",
            confirmLabel = "Salva",
            initial = f?.microThreshold,
            onDismiss = { dialog = null },
        ) { amount, _ -> actions.run(done = "Soglia aggiornata") { settings.putLong(SettingKeys.MICRO_EXPENSE_THRESHOLD_CENTS, amount.cents) } }
        SettingsDialog.PATRON -> PatronDialog(f?.patronDay, onDismiss = { dialog = null }) { value ->
            actions.run(done = if (value == null) "Patrono rimosso" else "Patrono salvato") {
                if (value == null) settings.remove(SettingKeys.PATRON_DAY) else settings.put(SettingKeys.PATRON_DAY, value)
            }
        }
        SettingsDialog.PIN_SET, SettingsDialog.PIN_THEN_LOCK -> {
            val thenLock = dialog == SettingsDialog.PIN_THEN_LOCK
            PinSetupDialog(onDismiss = { dialog = null }) { pin ->
                device({
                    val (hash, salt) = Pin.hash(pin)
                    container.prefs.setPin(hash, salt)
                    if (thenLock) {
                        container.prefs.setLockEnabled(true)
                        container.appLock.onLockSettingChanged()
                    }
                }, refreshWidgets = thenLock)
                messages.show(if (thenLock) "PIN impostato e blocco attivo" else "PIN impostato")
            }
        }
    }
}

@Composable
private fun PatronDialog(current: String?, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.split("-")?.reversed()?.joinToString("/") ?: "") }
    // Scritto GG/MM, salvato MM-GG.
    val parts = text.trim().split("/", "-", ".")
    val normalized = if (parts.size == 2) two(parts[1]) + "-" + two(parts[0]) else null
    val valid = text.isBlank() || (normalized != null && ItalianCalendar.parsePatronDay(normalized) != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Santo patrono") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("Il patrono del tuo comune è festivo: se cade a fine mese sposta il giorno di paga. Es. Roma 29/06, Milano 07/12.")
                TextInput(text, { text = it }, "Giorno (GG/MM)", isError = !valid, supporting = if (!valid) "Scrivi per esempio 29/06" else "Vuoto = nessun patrono")
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(if (text.isBlank()) null else normalized); onDismiss() }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Nuovo PIN da scrivere due volte. */
@Composable
private fun PinSetupDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    var pin by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (first == null) "Nuovo PIN" else "Ripeti il PIN") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Muted(error ?: "Da ${Pin.MIN_LENGTH} a ${Pin.MAX_LENGTH} cifre, poi OK")
                Spacer(Modifier.height(12.dp))
                PinDots(pin.length)
                Spacer(Modifier.height(12.dp))
                Keypad(
                    onKey = { key ->
                        when (key) {
                            is KeypadKey.Digit -> if (pin.length < Pin.MAX_LENGTH) pin += key.value
                            KeypadKey.Backspace -> pin = pin.dropLast(1)
                            KeypadKey.Confirm -> when {
                                !Pin.isValid(pin) -> error = "Servono da ${Pin.MIN_LENGTH} a ${Pin.MAX_LENGTH} cifre"
                                first == null -> { first = pin; pin = ""; error = null }
                                first == pin -> { onSet(pin); onDismiss() }
                                else -> { first = null; pin = ""; error = "I due PIN non coincidono: ricomincia" }
                            }
                            else -> {}
                        }
                    },
                    bottomLeft = KeypadKey.Confirm,
                    keyHeight = 48.dp,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

private fun hourLabel(hour: Int): String = hour.toString().padStart(2, '0') + ":00"

private fun two(value: String): String = (value.trim().toIntOrNull() ?: 0).toString().padStart(2, '0')
