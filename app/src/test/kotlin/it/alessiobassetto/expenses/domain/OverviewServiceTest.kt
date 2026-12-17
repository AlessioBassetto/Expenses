package it.alessiobassetto.expenses.domain

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.data.repository.CategoryRepository
import it.alessiobassetto.expenses.data.repository.ExternalLoanRepository
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.data.repository.SalaryEntry
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SavingsGoalRepository
import it.alessiobassetto.expenses.data.repository.ScheduledPaymentRepository
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.alerts.CoverageStatus
import it.alessiobassetto.expenses.engine.alerts.Urgency
import it.alessiobassetto.expenses.engine.budget.Health
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Scenario completo al 17/12/2026: stipendio di novembre con quota fissa, abbonamento, scadenza,
 * rata scaduta, prestito dal Fondo e spese di dicembre. Il periodo di stipendio in corso va dal
 * 30/11 al 30/12 (14 giorni rimasti, oggi compreso).
 */
@RunWith(AndroidJUnit4::class)
class OverviewServiceTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var salary: SalaryRepository
    private lateinit var overview: OverviewService
    private lateinit var categories: CategoryRepository

    private val today = LocalDate.of(2026, 12, 17)
    private fun at(day: LocalDate): Instant = day.atTime(12, 0).atZone(clock.zone).toInstant()
    private suspend fun cat(key: CategoryKey) = categories.byKey(key).id

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        val settings = SettingsRepository(db)
        salary = SalaryRepository(db, ledger, settings, clock)
        categories = CategoryRepository(db)
        overview = OverviewService(db, ledger, salary, settings, CalendarService(db, settings), clock)
    }

    private suspend fun populate() {
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(YearMonth.of(2026, 11), listOf(SalaryEntry(Money(180_000), IncomeType.SALARY)), at(LocalDate.of(2026, 11, 30)))

        val schedules = ScheduledPaymentRepository(db, clock)
        val occurrences = PaymentOccurrenceRepository(db, ledger, clock)
        val streaming = schedules.add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.SUBSCRIPTION, name = "Streaming", amountCents = 1_299,
                categoryId = cat(CategoryKey.SUBSCRIPTIONS), startDate = LocalDate.of(2026, 11, 30),
                periodUnit = PeriodUnit.MONTH, periodCount = 1, markedToCancel = true,
            ),
        )
        occurrences.markPaid(OccurrenceSource.Scheduled(streaming), LocalDate.of(2026, 11, 30), occurredAt = at(LocalDate.of(2026, 11, 30)))
        schedules.add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.PLANNED, name = "Assicurazione auto", amountCents = 40_000,
                categoryId = cat(CategoryKey.TRANSPORT), startDate = LocalDate.of(2026, 12, 19),
            ),
        )
        ExternalLoanRepository(db, clock).add(
            ExternalLoanEntity(
                name = "Auto", principalCents = 1_200_000, installmentCents = 25_000, totalInstallments = 60,
                tanBps = 699, firstDueDate = LocalDate.of(2025, 1, 15), dueDayOfMonth = 15, paidBeforeTracking = 23,
                categoryId = cat(CategoryKey.DEBTS),
            ),
        )
        ledger.borrowFromSavings(Money(10_000), "Dentista", at(LocalDate.of(2026, 12, 3)), targetDate = LocalDate.of(2026, 12, 20))

        ledger.addExpense(Money(8_500), cat(CategoryKey.GROCERIES), "Supermercato", occurredAt = at(LocalDate.of(2026, 12, 2)))
        (1..17).forEach { ledger.addExpense(Money(350), cat(CategoryKey.OUT_FUN), "Bar", occurredAt = at(LocalDate.of(2026, 12, it))) }
        listOf(5, 12).forEach {
            ledger.addExpense(Money(990), cat(CategoryKey.OUT_FUN), "Delivery", isAvoidable = true, occurredAt = at(LocalDate.of(2026, 12, it)))
        }
        SavingsGoalRepository(db, clock).setActiveGoal(
            SavingsGoalEntity(name = "Cuscinetto", targetCents = 500_000, targetDate = LocalDate.of(2027, 12, 31), startDate = today),
        )
    }

    // Disponibile: 1.800 − 300 (quota) − 12,99 + 100 (dal Fondo) − 85 − 59,50 − 19,80 = 1.422,71 €.
    private val available = Money(142_271)

    @Test
    fun `avvisi del giorno con urgenza e preavviso dalle impostazioni`() = runTest {
        populate()
        val alerts = overview.alerts(today)
        assertEquals(
            listOf(
                "Rata Auto" to Urgency.RED,
                "Assicurazione auto" to Urgency.STRONG_AMBER,
                "Reintegro al Fondo: Dentista" to Urgency.STRONG_AMBER,
            ),
            alerts.map { it.title to it.urgency },
            "Stipendio di novembre già inserito, streaming del 30/12 oltre il preavviso",
        )

        SettingsRepository(db).putLong(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS, 14)
        assertTrue(overview.alerts(today).any { it.title == "Streaming" && it.urgency == Urgency.AMBER })
    }

    @Test
    fun `soldi prenotati, budget del periodo e istantanea per dashboard e widget`() = runTest {
        populate()
        val coverage = overview.coverage(today)
        assertEquals(available, coverage.available)
        assertEquals(Money(25_000 + 40_000), coverage.booked7)
        assertEquals(Money(25_000 + 40_000 + 1_299 + 25_000), coverage.booked30)
        assertEquals(CoverageStatus.OK, coverage.status)

        val budget = overview.budget(today)
        assertEquals(LocalDate.of(2026, 11, 30), budget.period.start)
        assertEquals(Money(25_000 + 40_000 + 1_299), budget.committed, "Rata scaduta, assicurazione, streaming del 30/12")
        assertEquals(Money(75_972), budget.realRemaining)
        assertEquals(14, budget.daysLeft)
        assertEquals(Money(5_426), budget.dailySpendable)
        assertEquals(Health.GREEN, budget.health)

        val home = overview.home(today)
        assertEquals(budget, home.budget, "Dashboard e widget usano lo stesso calcolo")
        assertEquals(Money(8_500 + 17 * 350 + 2 * 990), home.spentThisMonth)
        assertEquals(Money(1_980), home.mistakesThisMonth)
        assertEquals(Money(20_000), home.savingsBalance)
        assertEquals(Money(10_000), home.internalDebt)
        assertEquals(Money.ZERO, home.fixedSavingsThisMonth, "Lo stipendio di dicembre non c'è ancora")
        assertEquals(3, home.alertCount)
        assertEquals(listOf("Rata Auto", "Assicurazione auto", "Streaming"), home.upcoming.map { it.title })
        val loan = overview.loans().single()
        assertEquals(loan.summary.residualPrincipal, home.externalDebt)
        assertEquals(37, loan.summary.remainingInstallments)
        assertEquals(home.internalDebt + home.externalDebt, home.totalDebt)
    }

    @Test
    fun `cascata dello stipendio in anteprima e piano debiti senza storico`() = runTest {
        populate()
        val entries = listOf(SalaryEntry(Money(180_000), IncomeType.SALARY), SalaryEntry(Money(20_000), IncomeType.THIRTEENTH))
        val cascade = overview.salaryCascade(YearMonth.of(2026, 12), entries)
        assertEquals(LocalDate.of(2026, 12, 31), cascade.period.start)
        assertEquals(Money(180_000), cascade.nominal)
        assertEquals(Money(20_000), cascade.extras)
        assertEquals(Money(30_000), cascade.fixedSavings)
        // Ancora aperti fino al 28/01: rata di dicembre, assicurazione, streaming del 30/12, rata di gennaio.
        assertEquals(Money(25_000 + 40_000 + 1_299 + 25_000), cascade.commitments)
        assertEquals(Money(78_701), cascade.livingBudget)

        val plan = overview.debtPlan(YearMonth.of(2026, 12), entries)
        assertEquals(0, plan.periodsAnalyzed, "Nessun periodo completo registrato")
        assertTrue(plan.plans.all { it.extra.isZero })
        assertEquals(Money(10_000), plan.debts.internalDebt)
    }

    @Test
    fun `piano debiti con la spesa variabile media dei periodi completi`() = runTest {
        ledger.addExpense(Money(50_000), cat(CategoryKey.GROCERIES), occurredAt = at(LocalDate.of(2026, 9, 30)))
        ledger.addExpense(Money(60_000), cat(CategoryKey.GROCERIES), occurredAt = at(LocalDate.of(2026, 10, 30)))
        salary.recordSalary(YearMonth.of(2026, 12), listOf(SalaryEntry(Money(200_000), IncomeType.SALARY)), at(today))
        ledger.depositToSavings(Money(20_000), occurredAt = at(today))
        ledger.borrowFromSavings(Money(10_000), "Gomme", at(today))

        val plan = overview.debtPlan(YearMonth.of(2026, 12))
        assertEquals(2, plan.periodsAnalyzed, "Periodi di settembre e ottobre")
        assertEquals(Money(55_000), plan.expectedVariableSpending)
        assertTrue(plan.plans.all { it.extra.isPositive })
        assertEquals(Money(10_000), plan.plans.first().internalRepay, "Prima si reintegra il Fondo")
    }

    @Test
    fun `obiettivo con quota fissa e prestiti interni a parte`() = runTest {
        populate()
        val goal = assertNotNull(overview.goalPlan(today))
        assertEquals(Money(20_000), goal.saved)
        assertEquals(Money(10_000), goal.toRestore)
        assertEquals(13, goal.remainingQuotas, "Da dicembre 2026 a dicembre 2027")
        assertEquals(Money(410_000), goal.projectedWithFixed)
        assertEquals(Money(90_000), goal.shortfall)
        assertEquals(400, goal.progressBps)
    }
}
