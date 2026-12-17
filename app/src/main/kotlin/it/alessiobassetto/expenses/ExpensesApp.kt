package it.alessiobassetto.expenses

import android.app.Application

class ExpensesApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
