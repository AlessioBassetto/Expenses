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
import it.alessiobassetto.expenses.domain.CalendarService
import it.alessiobassetto.expenses.domain.OverviewService
import it.alessiobassetto.expenses.domain.RealityService
import java.io.File
import java.time.Clock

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

    val backup by lazy {
        BackupManager(
            db = database,
            clock = clock,
            appVersion = BuildConfig.VERSION_NAME,
            safetyDir = File(appContext.filesDir, "safety-backups"),
        )
    }
}
