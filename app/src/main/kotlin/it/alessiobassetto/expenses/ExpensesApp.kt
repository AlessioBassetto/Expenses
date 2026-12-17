package it.alessiobassetto.expenses

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import it.alessiobassetto.expenses.notifications.BackgroundWork
import it.alessiobassetto.expenses.notifications.Notifications
import it.alessiobassetto.expenses.update.UpdateSchedule
import it.alessiobassetto.expenses.widget.WidgetUpdater

class ExpensesApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(container.appLock)
        Notifications.createChannels(this)
        WidgetUpdater.start(this, container)
        BackgroundWork.ensureScheduled(this, container)
        UpdateSchedule.ensure(this, container)
    }
}
