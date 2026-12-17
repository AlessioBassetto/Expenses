package it.alessiobassetto.expenses.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.alessiobassetto.expenses.AppContainer
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Tiene i widget allineati: subito dopo ogni modifica ai dati o alle impostazioni del widget,
 * e a mezzanotte per i conti alla rovescia ("domani" che diventa "oggi").
 */
object WidgetUpdater {

    private const val MIDNIGHT_WORK = "widget-midnight"

    @OptIn(FlowPreview::class)
    fun start(context: Context, container: AppContainer) {
        val app = context.applicationContext
        // Il primo valore è lo stato iniziale, non una modifica.
        merge(container.dataChanges.drop(1), container.prefs.settings.drop(1))
            .debounce(500)
            .onEach { refreshNow(app) }
            .launchIn(container.appScope)
        scheduleMidnight(app, fromWorker = false)
    }

    suspend fun refreshNow(context: Context) {
        runCatching {
            CompactWidget().updateAll(context)
            ExtendedWidget().updateAll(context)
        }.onFailure { Log.w("WidgetUpdater", "Aggiornamento widget non riuscito", it) }
    }

    fun scheduleMidnight(context: Context, fromWorker: Boolean) {
        val now = ZonedDateTime.now()
        val next = LocalDate.now().plusDays(1).atStartOfDay(now.zone).plusMinutes(1)
        val request = OneTimeWorkRequestBuilder<MidnightWidgetWorker>()
            .setInitialDelay(Duration.between(now, next))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MIDNIGHT_WORK,
            // Dal worker stesso: in coda dopo di lui (REPLACE cancellerebbe il lavoro in corso).
            if (fromWorker) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }
}

/** Ridisegna i widget appena dopo mezzanotte e si riprogramma per la notte successiva. */
class MidnightWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.refreshNow(applicationContext)
        WidgetUpdater.scheduleMidnight(applicationContext, fromWorker = true)
        return Result.success()
    }
}
