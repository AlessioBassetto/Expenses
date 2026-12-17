package it.alessiobassetto.expenses

import android.content.Context
import it.alessiobassetto.expenses.data.backup.BackupManager
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.repository.CategoryRepository
import it.alessiobassetto.expenses.data.repository.ExternalLoanRepository
import it.alessiobassetto.expenses.data.repository.InternalLoanRepository
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SavingsGoalRepository
import it.alessiobassetto.expenses.data.repository.ScheduledPaymentRepository
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.domain.AutoPostService
import it.alessiobassetto.expenses.domain.CalendarService
import it.alessiobassetto.expenses.domain.OverviewService
import it.alessiobassetto.expenses.domain.RealityService
import it.alessiobassetto.expenses.data.prefs.DevicePrefs
import it.alessiobassetto.expenses.security.AppLock
import it.alessiobassetto.expenses.ui.common.MessageCenter
import it.alessiobassetto.expenses.update.AppVersion
import it.alessiobassetto.expenses.update.GitHubHttp
import it.alessiobassetto.expenses.update.GitHubReleases
import it.alessiobassetto.expenses.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Clock
import java.time.LocalDate

/**
 * Dipendenze dell'app, create una volta sola (DI manuale: per un'app di queste
 * dimensioni un framework come Hilt aggiungerebbe solo tempo di build).
 */
class AppContainer(
    context: Context,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    val categories by lazy { CategoryRepository(database) }
    val ledger by lazy { LedgerRepository(database, clock) }
    val externalLoans by lazy { ExternalLoanRepository(database, clock) }
    val internalLoans by lazy { InternalLoanRepository(database, clock) }
    val scheduledPayments by lazy { ScheduledPaymentRepository(database, clock) }
    val occurrences by lazy { PaymentOccurrenceRepository(database, ledger, clock) }
    val salary by lazy { SalaryRepository(database, ledger, settings, clock) }
    val savingsGoals by lazy { SavingsGoalRepository(database, clock) }
    val settings by lazy { SettingsRepository(database) }
    val calendar by lazy { CalendarService(database, settings) }
    val overview by lazy { OverviewService(database, ledger, salary, settings, calendar, clock) }
    val reality by lazy { RealityService(database, overview, salary, settings, calendar) }
    val autoPost by lazy { AutoPostService(database, overview, occurrences, clock) }

    val backup by lazy {
        BackupManager(
            db = database,
            clock = clock,
            appVersion = BuildConfig.VERSION_NAME,
            safetyDir = File(appContext.filesDir, "safety-backups"),
        )
    }

    /** Ambito delle scritture lanciate dalla UI: sopravvive al cambio di schermata. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val prefs by lazy { DevicePrefs(appContext) }
    val messages = MessageCenter()
    val appLock by lazy { AppLock(prefs, appScope) }

    /** Aggiornamenti da GitHub Releases: l'unico punto dell'app che usa la rete, e solo su richiesta. */
    val updates by lazy {
        UpdateManager(
            context = appContext,
            prefs = prefs,
            scope = appScope,
            releases = GitHubReleases(BuildConfig.UPDATE_REPO, GitHubHttp(userAgent = "Expenses-Android/${BuildConfig.VERSION_NAME}")),
            installed = AppVersion.parse(BuildConfig.VERSION_NAME) ?: AppVersion(0, 0, 0),
        )
    }

    /**
     * Emette subito e poi a ogni scrittura su qualsiasi tabella: schermate e widget
     * ricalcolano i loro numeri dal motore, senza che i repository debbano ricordarsene.
     */
    val dataChanges: Flow<Unit> by lazy {
        database.invalidationTracker.createFlow(*TABLES, emitInitialState = true).map { }
    }

    fun today(): LocalDate = LocalDate.now(clock)

    companion object {
        val TABLES = arrayOf(
            "categories", "movements", "scheduled_payments", "payment_occurrences", "external_loans",
            "internal_loans", "salary_months", "savings_goals", "app_settings",
        )
    }
}
