package it.alessiobassetto.expenses.update

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.alessiobassetto.expenses.AppContainer
import it.alessiobassetto.expenses.notifications.Notifications
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import it.alessiobassetto.expenses.widget.appContainer
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Controllo automatico, solo se attivato nelle impostazioni. Il lavoro gira una volta al giorno ma
 * contatta GitHub al massimo una volta a settimana; il primo controllo parte appena lo attivi.
 * Se quel giorno manca la rete, riprova il giorno dopo.
 * Con l'opzione spenta il lavoro non esiste proprio.
 */
object UpdateSchedule {

    private const val WORK = "update-check"

    fun apply(context: Context, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS).build()
            workManager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            workManager.cancelUniqueWork(WORK)
        }
    }

    /** All'avvio: rimette in fila il lavoro se l'opzione è attiva, lo toglie se è spenta. */
    fun ensure(context: Context, container: AppContainer) {
        val app = context.applicationContext
        container.appScope.launch { apply(app, container.prefs.current().autoUpdateCheck) }
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val container = context.appContainer
        val device = container.prefs.current()
        if (!device.autoUpdateCheck) {
            UpdateSchedule.apply(context, enabled = false)
            return Result.success()
        }
        if (!UpdatePolicy.weeklyCheckDue(device.lastUpdateCheckAtMillis, System.currentTimeMillis())) return Result.success()

        val latest = try {
            container.updates.fetchLatest()
        } catch (e: Exception) {
            // Offline o GitHub non raggiungibile: nessun errore all'utente, domani si riprova.
            Log.i(TAG, "Controllo settimanale rimandato: ${UpdateManager.describe(e)}")
            return Result.success()
        }

        val installed = container.updates.installed
        if (UpdatePolicy.shouldNotify(latest.version, installed, device.lastNotifiedUpdate)) {
            if (device.notificationsEnabled) {
                Notifications.show(
                    context,
                    id = Notifications.ID_UPDATE,
                    channel = Notifications.CHANNEL_UPDATES,
                    title = "Aggiornamento disponibile: ${latest.version}",
                    text = "Hai la $installed. Apri per vedere le novità e installarla quando vuoi.",
                    lines = emptyList(),
                    publicText = "Aggiornamento disponibile",
                    target = DeepLinks.main(context, DeepLinks.UPDATES),
                )
            }
            container.prefs.setLastNotifiedUpdate(latest.version.toString())
        }
        return Result.success()
    }

    private companion object {
        const val TAG = "UpdateCheckWorker"
    }
}
