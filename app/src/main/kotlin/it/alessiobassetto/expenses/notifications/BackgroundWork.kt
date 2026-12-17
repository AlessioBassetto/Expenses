package it.alessiobassetto.expenses.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.alessiobassetto.expenses.AppContainer
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import it.alessiobassetto.expenses.widget.WidgetUpdater
import it.alessiobassetto.expenses.widget.appContainer
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Il lavoro giornaliero: addebiti automatici, notifica unica delle scadenze, promemoria stipendio e backup. */
object BackgroundWork {

    const val DEFAULT_NOTIFY_HOUR = 9
    private const val DAILY_WORK = "daily-alerts"
    private const val BACKUP_REMINDER_DAYS = 30L

    /** All'avvio dell'app: programma il giro giornaliero se manca e registra subito gli addebiti automatici scaduti. */
    fun ensureScheduled(context: Context, container: AppContainer) {
        val app = context.applicationContext
        container.appScope.launch {
            val hour = notifyHour(container)
            enqueue(app, hour, ExistingWorkPolicy.KEEP)
            // Residuo della 0.1.0 di prova con il controllo aggiornamenti: il lavoro non esiste più.
            WorkManager.getInstance(app).cancelUniqueWork("update-check")
            runCatching { container.autoPost.run() }.onFailure { Log.w(TAG, "Addebiti automatici non riusciti", it) }
        }
    }

    /** Dopo un cambio d'orario dalle impostazioni. */
    fun scheduleDaily(context: Context, hour: Int, replace: Boolean) =
        enqueue(context.applicationContext, hour, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)

    internal fun scheduleNextFromWorker(context: Context, hour: Int) =
        // In coda dopo il lavoro in corso: REPLACE lo cancellerebbe mentre gira.
        enqueue(context, hour, ExistingWorkPolicy.APPEND_OR_REPLACE)

    internal suspend fun notifyHour(container: AppContainer): Int =
        container.settings.getLong(SettingKeys.ALERTS_NOTIFY_HOUR)?.toInt()?.takeIf { it in 0..23 } ?: DEFAULT_NOTIFY_HOUR

    private fun enqueue(context: Context, hour: Int, policy: ExistingWorkPolicy) {
        val now = ZonedDateTime.now()
        var next = now.truncatedTo(ChronoUnit.DAYS).withHour(hour)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = OneTimeWorkRequestBuilder<DailyAlertsWorker>()
            .setInitialDelay(Duration.between(now, next))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(DAILY_WORK, policy, request)
    }

    internal const val TAG = "BackgroundWork"

    internal fun backupDue(lastBackupAtMillis: Long?, today: LocalDate): Boolean {
        if (today.dayOfMonth != 1) return false
        if (lastBackupAtMillis == null) return true
        return Instant.ofEpochMilli(lastBackupAtMillis).isBefore(Instant.now().minus(BACKUP_REMINDER_DAYS, ChronoUnit.DAYS))
    }
}

class DailyAlertsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val container = context.appContainer
        // Il giro successivo si programma comunque: un errore oggi non deve spegnere le notifiche per sempre.
        try {
            run(context, container)
        } catch (e: Exception) {
            Log.w(BackgroundWork.TAG, "Giro giornaliero non riuscito", e)
        }
        BackgroundWork.scheduleNextFromWorker(context, BackgroundWork.notifyHour(container))
        return Result.success()
    }

    private suspend fun run(context: Context, container: AppContainer) {
        val today = container.today()
        val posted = container.autoPost.run(today)
        WidgetUpdater.refreshNow(context)

        val device = container.prefs.current()
        if (!device.notificationsEnabled) return

        val alerts = container.overview.alerts(today)
        val defaultLead = container.overview.defaultLeadDays()
        val leads = container.overview.alertSources(today).scheduled.associate { it.id to it.leadDays }
        val deadlines = DailyDigest.deadlines(alerts) { a ->
            when (a.kind) {
                AlertKind.SUBSCRIPTION, AlertKind.PLANNED_PAYMENT -> leads[a.sourceId] ?: defaultLead
                else -> defaultLead
            }
        }

        val postedLines = posted.map { "Registrato in automatico · ${it.title} · ${ItalianFormat.money(it.amount)}" }
        if (deadlines.isNotEmpty() || posted.isNotEmpty()) {
            // Una sola scadenza: il titolo la nomina già, il corpo non la ripete.
            val lines = if (deadlines.size == 1 && posted.isEmpty()) listOf(DailyDigest.detail(deadlines.first()))
            else deadlines.map(DailyDigest::line) + postedLines
            val title = when {
                deadlines.isEmpty() -> if (posted.size == 1) "Addebito registrato" else "${posted.size} addebiti registrati"
                else -> DailyDigest.title(deadlines)
            }
            val target = if (deadlines.size == 1) {
                val a = deadlines.first()
                DeepLinks.main(context, DeepLinks.ALERTS, alert = DeepLinks.alertKey(a.kind, a.sourceId, a.dueDate))
            } else {
                DeepLinks.main(context, DeepLinks.ALERTS)
            }
            Notifications.show(
                context,
                id = Notifications.ID_DEADLINES,
                channel = Notifications.CHANNEL_DEADLINES,
                title = title,
                text = lines.first(),
                lines = lines,
                publicText = "Hai scadenze da guardare",
                target = target,
            )
        }

        DailyDigest.salary(alerts)?.let { salary ->
            val month = container.calendar.paydays().periodContaining(today).month
            Notifications.show(
                context,
                id = Notifications.ID_SALARY,
                channel = Notifications.CHANNEL_SALARY,
                title = if (salary.daysUntil == 0L) "Oggi è giorno di paga" else "Stipendio non ancora inserito",
                text = "Inseriscilo: la quota fissa va subito nel Fondo e vedi quanto ti resta per vivere.",
                lines = emptyList(),
                publicText = "Promemoria stipendio",
                target = DeepLinks.main(context, DeepLinks.SALARY, month = month),
            )
        }

        if (BackgroundWork.backupDue(device.lastBackupAtMillis, today)) {
            Notifications.show(
                context,
                id = Notifications.ID_BACKUP,
                channel = Notifications.CHANNEL_BACKUP,
                title = "È ora di un backup",
                text = "I dati sono solo su questo telefono: salva una copia cifrata dove preferisci.",
                lines = emptyList(),
                publicText = "Promemoria backup",
                target = DeepLinks.main(context, DeepLinks.BACKUP),
            )
        }
    }
}
