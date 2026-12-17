package it.alessiobassetto.expenses.engine.salary

import it.alessiobassetto.expenses.engine.budget.BudgetEngine
import it.alessiobassetto.expenses.engine.budget.Health
import it.alessiobassetto.expenses.engine.calendar.ItalianCalendar
import it.alessiobassetto.expenses.engine.calendar.Paydays
import it.alessiobassetto.expenses.engine.debt.DebtPosition
import it.alessiobassetto.expenses.engine.debt.LoanBalance
import it.alessiobassetto.expenses.engine.goal.GoalInput
import it.alessiobassetto.expenses.engine.goal.GoalPlanner
import it.alessiobassetto.expenses.engine.model.AllocationScenario
import it.alessiobassetto.expenses.engine.money.Money
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SalaryGoalBudgetTest {

    private val paydays = Paydays(ItalianCalendar())
    private val december = paydays.period(YearMonth.of(2026, 12)) // 31/12 – 28/01 (il 29/01 è il giorno di paga di gennaio): 29 giorni

    // ---------- Cascata dello stipendio ----------

    @Test
    fun `cascata con quota fissa e impegni`() {
        val cascade = SalaryCascade(
            nominal = Money(180_000), extras = Money(20_000), fixedSavings = Money(30_000),
            commitments = Money(85_000), period = december,
        )
        assertEquals(Money(200_000), cascade.gross)
        assertEquals(Money(170_000), cascade.netAfterSavings)
        assertEquals(Money(85_000), cascade.livingBudget)
        assertEquals(29, december.days)
        assertEquals(Money(2_931), cascade.perDay, "850 € / 29 giorni, per difetto")
        assertEquals(Money(20_517), cascade.perWeek)
        assertEquals(Sustainability.Sustainable, cascade.sustainability)
    }

    @Test
    fun `stipendio insufficiente a coprire quota fissa e impegni`() {
        val cascade = SalaryCascade(Money(120_000), Money.ZERO, Money(30_000), Money(100_000), december)
        val warning = assertIs<Sustainability.Unsustainable>(cascade.sustainability)
        assertEquals(Money(10_000), warning.shortfall)
        assertEquals(Money(20_000), warning.maxSustainableSavings, "La quota che ci sta davvero")
        assertTrue(cascade.livingBudget.isNegative)

        val evenWithoutSavings = SalaryCascade(Money(90_000), Money.ZERO, Money(30_000), Money(100_000), december)
        assertEquals(Money.ZERO, assertIs<Sustainability.Unsustainable>(evenWithoutSavings.sustainability).maxSustainableSavings)
    }

    // ---------- Piano extra recupero debiti ----------

    @Test
    fun `tre scenari, prima il Fondo poi i finanziamenti`() {
        val debts = DebtPosition(
            internalDebt = Money(40_000),
            loans = listOf(LoanBalance(Money(300_000), BigDecimal("0.005"), Money(19_333))),
        )
        // Margine: 850 € per vivere − 450 € di spesa variabile prevista = 400 €.
        val plans = AllocationPlanner.plans(Money(85_000), Money(45_000), debts).associateBy { it.scenario }

        val aggressive = plans.getValue(AllocationScenario.AGGRESSIVE)
        assertEquals(Money(36_000), aggressive.extra)
        assertEquals(Money(36_000), aggressive.internalRepay)
        assertEquals(Money.ZERO, aggressive.externalExtra)

        val balanced = plans.getValue(AllocationScenario.BALANCED)
        assertEquals(Money(24_000), balanced.extra)
        assertEquals(Money(16_000), balanced.internalRepay)
        assertEquals(Money(8_000), balanced.extraSavings)

        val minimum = plans.getValue(AllocationScenario.MINIMUM)
        assertEquals(Money(12_000), minimum.extra)
        assertTrue(aggressive.monthsToDebtFree!! < minimum.monthsToDebtFree!!)
        plans.values.forEach { assertEquals(it.extra, it.internalRepay + it.externalExtra + it.extraSavings) }
    }

    @Test
    fun `senza debiti tutto in risparmio, senza margine nessun extra`() {
        val free = AllocationPlanner.plans(Money(85_000), Money(45_000), DebtPosition(Money.ZERO, emptyList()))
        assertTrue(free.all { it.extraSavings == it.extra && it.monthsToDebtFree == 0 })

        val tight = AllocationPlanner.plans(Money(40_000), Money(45_000), DebtPosition(Money(40_000), emptyList()))
        assertTrue(tight.all { it.extra.isZero })
        assertTrue(tight.all { it.monthsToDebtFree == null }, "Senza extra il Fondo non si reintegra mai")
    }

    // ---------- Obiettivo di risparmio ----------

    private fun goal(saved: Long, internal: Long = 0, fixed: Long = 30_000, date: LocalDate? = LocalDate.of(2027, 12, 31), transferred: Boolean = false) =
        GoalInput(Money(1_000_000), date, Money(saved), Money(internal), Money(fixed), transferred)

    @Test
    fun `la sola quota fissa non basta, quanto serve in più`() {
        val today = LocalDate.of(2026, 12, 17)
        val plan = GoalPlanner.plan(goal(saved = 200_000, internal = 50_000), today, paydays)
        // Quote da dicembre 2026 a dicembre 2027: 13 × 300 € = 3.900 €; 2.000 + 3.900 = 5.900 € < 10.000 €.
        assertEquals(13, plan.remainingQuotas)
        assertEquals(Money(590_000), plan.projectedWithFixed)
        assertEquals(false, plan.fixedIsEnough)
        assertEquals(Money(410_000), plan.shortfall)
        assertEquals(Money(31_539), plan.extraPerMonth, "4.100 € / 13, per eccesso")
        assertEquals(Money(7_455), plan.extraPerWeek, "4.100 € / 55 settimane (379 giorni)")
        assertEquals(Money(1_082), plan.extraPerDay, "4.100 € / 379 giorni, per eccesso")
        assertEquals(2_000, plan.progressBps, "Avanzamento reale 20 %")
        assertEquals(2_500, plan.progressIfRestoredBps, "25 % reintegrando il Fondo")
        assertEquals(Money(50_000), plan.toRestore)
        assertEquals(27, plan.monthsWithFixed)
    }

    @Test
    fun `la quota fissa basta, quota del mese già versata, obiettivo senza scadenza`() {
        val today = LocalDate.of(2026, 12, 17)
        val enough = GoalPlanner.plan(goal(saved = 700_000, transferred = true), today, paydays)
        assertEquals(12, enough.remainingQuotas, "Dicembre è già nel Fondo")
        assertEquals(true, enough.fixedIsEnough)
        assertEquals(Money.ZERO, enough.extraPerMonth)

        val open = GoalPlanner.plan(goal(saved = 700_000, date = null), today, paydays)
        assertNull(open.remainingQuotas)
        assertEquals(10, open.monthsWithFixed)
        // Quote da dicembre 2026: la decima arriva a settembre 2027 (30/09, giovedì).
        assertEquals(LocalDate.of(2027, 9, 30), open.estimatedDateWithFixed)

        val noQuota = GoalPlanner.plan(goal(saved = 700_000, fixed = 0, date = null), today, paydays)
        assertNull(noQuota.monthsWithFixed)
    }

    @Test
    fun `obiettivo raggiunto o scaduto`() {
        val today = LocalDate.of(2026, 12, 17)
        val reached = GoalPlanner.plan(goal(saved = 1_050_000), today, paydays)
        assertTrue(reached.reached)
        assertEquals(10_000, reached.progressBps)
        assertEquals(0, reached.monthsWithFixed)

        val late = GoalPlanner.plan(goal(saved = 900_000, date = LocalDate.of(2026, 12, 1)), today, paydays)
        assertTrue(late.isPastDue)
        assertEquals(Money(100_000), late.extraPerDay, "Scaduto: manca tutto subito")
    }

    // ---------- Budget del periodo ----------

    @Test
    fun `disponibile reale, spendibile al giorno e colore`() {
        val period = paydays.periodContaining(LocalDate.of(2026, 12, 17)) // 30/11 – 30/12: 31 giorni
        val today = LocalDate.of(2026, 12, 17) // restano 14 giorni
        val green = BudgetEngine.status(today, period, available = Money(80_000), committed = Money(20_000), livingBudget = Money(100_000))
        assertEquals(Money(60_000), green.realRemaining)
        assertEquals(14, green.daysLeft)
        assertEquals(Money(4_285), green.dailySpendable)
        // Al ritmo previsto ne servirebbero 1.000 × 14/31 = 451,61 €: sei sopra, verde.
        assertEquals(Health.GREEN, green.health)

        val amber = BudgetEngine.status(today, period, Money(60_000), Money(20_000), Money(100_000))
        assertEquals(Health.AMBER, amber.health)
        val red = BudgetEngine.status(today, period, Money(10_000), Money(20_000), Money(100_000))
        assertEquals(Health.RED, red.health)
        assertEquals(Money(-714), red.dailySpendable)
        assertFalse(BudgetEngine.status(today, period, Money(1), Money.ZERO, null).health == Health.RED)
    }
}
