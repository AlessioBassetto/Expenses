package it.alessiobassetto.expenses.domain

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanWithPayments
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.SalaryEntry
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.alerts.Alert
import it.alessiobassetto.expenses.engine.alerts.AlertEngine
import it.alessiobassetto.expenses.engine.alerts.AlertSources
import it.alessiobassetto.expenses.engine.alerts.Coverage
import it.alessiobassetto.expenses.engine.alerts.InternalLoanSource
import it.alessiobassetto.expenses.engine.alerts.LoanSource
import it.alessiobassetto.expenses.engine.alerts.MonthForecast
import it.alessiobassetto.expenses.engine.alerts.SalarySource
import it.alessiobassetto.expenses.engine.alerts.ScheduledSource
import it.alessiobassetto.expenses.engine.budget.BudgetEngine
import it.alessiobassetto.expenses.engine.budget.BudgetStatus
import it.alessiobassetto.expenses.engine.budget.HomeSnapshot
import it.alessiobassetto.expenses.engine.calendar.Paydays
import it.alessiobassetto.expenses.engine.calendar.SalaryPeriod
import it.alessiobassetto.expenses.engine.debt.DebtPosition
import it.alessiobassetto.expenses.engine.debt.LoanAnalyzer
import it.alessiobassetto.expenses.engine.debt.LoanBalance
import it.alessiobassetto.expenses.engine.debt.LoanProgress
import it.alessiobassetto.expenses.engine.debt.LoanSummary
import it.alessiobassetto.expenses.engine.goal.GoalInput
import it.alessiobassetto.expenses.engine.goal.GoalPlan
import it.alessiobassetto.expenses.engine.goal.GoalPlanner
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.money.sumOfMoney
import it.alessiobassetto.expenses.engine.salary.AllocationPlan
import it.alessiobassetto.expenses.engine.salary.AllocationPlanner
import it.alessiobassetto.expenses.engine.salary.SalaryCascade
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** Finanziamento con il riepilogo calcolato dal motore. */
data class LoanView(val loan: ExternalLoanEntity, val summary: LoanSummary)

/** Piano extra recupero debiti proposto dopo lo stipendio. */
data class DebtPlanProposal(
    val cascade: SalaryCascade,
    /** Spesa variabile media dei periodi di stipendio completi già registrati. */
    val expectedVariableSpending: Money,
    /** Periodi usati per la media: con zero non c'è storico e il piano non propone extra. */
    val periodsAnalyzed: Int,
    val debts: DebtPosition,
    val plans: List<AllocationPlan>,
)

/**
 * Legge i dati e li passa al motore: avvisi, copertura, budget del periodo, stipendio a cascata,
 * piano debiti, obiettivo e istantanea per Dashboard e widget. Non scrive mai nulla.
 */
class OverviewService(
    private val db: AppDatabase,
    private val ledger: LedgerRepository,
    private val salary: SalaryRepository,
    private val settings: SettingsRepository,
    private val calendar: CalendarService,
    private val clock: Clock,
) {
    private val movements = db.movementDao()

    fun today(): LocalDate = LocalDate.now(clock)

    suspend fun defaultLeadDays(): Int =
        settings.getLong(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS)?.toInt() ?: DEFAULT_LEAD_DAYS

    // ---------- Centro Avvisi ----------

    suspend fun alertSources(today: LocalDate = today()): AlertSources = sources(today, calendar.paydays())

    suspend fun alerts(today: LocalDate = today()): List<Alert> =
        AlertEngine.alerts(today, defaultLeadDays(), alertSources(today))

    suspend fun coverage(today: LocalDate = today()): Coverage =
        AlertEngine.coverage(today, ledger.balance(Pot.AVAILABLE), alertSources(today))

    suspend fun forecast(today: LocalDate = today()): List<MonthForecast> = AlertEngine.forecast(today, alertSources(today))

    // ---------- Debiti ----------

    /** Finanziamenti attivi con capitale residuo, costo residuo e data di fine stimata. */
    suspend fun loans(): List<LoanView> = db.externalLoanDao().getActiveWithPayments().map { LoanView(it.loan, summarize(it)) }

    suspend fun loan(id: Long): LoanView? = db.externalLoanDao().getWithPayments(id)?.let { LoanView(it.loan, summarize(it)) }

    /** Esposizione debitoria: debito verso il Fondo e finanziamenti, separati e sommati. */
    suspend fun debtPosition(): DebtPosition {
        val loans = loans().filter { it.summary.residualPrincipal.isPositive }.map {
            LoanBalance(it.summary.residualPrincipal, it.summary.monthlyRate, Money(it.loan.installmentCents))
        }
        return DebtPosition(Money(db.internalLoanDao().totalOutstanding()), loans)
    }

    // ---------- Stipendio e piano ----------

    /**
     * Cascata dello stipendio del mese. Con [newEntries] è l'anteprima prima di salvare: le voci si
     * sommano a quelle già registrate. La quota fissa è quella accantonata o, se non ancora, quella prevista.
     */
    suspend fun salaryCascade(month: YearMonth, newEntries: List<SalaryEntry> = emptyList()): SalaryCascade {
        val paydays = calendar.paydays()
        val period = paydays.period(month)
        val recorded = salary.salaryEntries(month).map { Money(it.amountCents) to it.incomeType }
        val all = recorded + newEntries.map { it.amount to it.type }
        val fixed = salary.fixedSavingsMovement(month)?.let { Money(it.amountCents) } ?: salary.fixedSavingsFor(month)
        return SalaryCascade(
            nominal = all.filter { it.second == IncomeType.SALARY }.sumOfMoney { it.first },
            extras = all.filter { it.second != IncomeType.SALARY }.sumOfMoney { it.first },
            fixedSavings = fixed,
            commitments = periodCommitments(period, sources(today(), paydays)),
            period = period,
        )
    }

    suspend fun debtPlan(month: YearMonth, newEntries: List<SalaryEntry> = emptyList()): DebtPlanProposal {
        val cascade = salaryCascade(month, newEntries)
        val (expected, periods) = expectedVariableSpending(month, cascade)
        val debts = debtPosition()
        return DebtPlanProposal(cascade, expected, periods, debts, AllocationPlanner.plans(cascade.livingBudget, expected, debts))
    }

    // ---------- Obiettivo ----------

    suspend fun goalPlan(today: LocalDate = today()): GoalPlan? {
        val goal = db.savingsGoalDao().getActive() ?: return null
        val input = GoalInput(
            target = Money(goal.targetCents),
            targetDate = goal.targetDate,
            savingsBalance = ledger.balance(Pot.SAVINGS),
            internalDebt = Money(db.internalLoanDao().totalOutstanding()),
            fixedMonthly = salary.standardFixedSavings(),
            fixedTransferredThisMonth = salary.fixedSavingsMovement(YearMonth.from(today)) != null,
        )
        return GoalPlanner.plan(input, today, calendar.paydays())
    }

    // ---------- Budget e widget ----------

    suspend fun budget(today: LocalDate = today()): BudgetStatus {
        val paydays = calendar.paydays()
        return budget(today, paydays, sources(today, paydays))
    }

    /** Tutto ciò che mostrano Dashboard e widget, letto una volta sola. */
    suspend fun home(today: LocalDate = today()): HomeSnapshot {
        val paydays = calendar.paydays()
        val sources = sources(today, paydays)
        val month = YearMonth.from(today)
        val available = ledger.balance(Pot.AVAILABLE)
        return HomeSnapshot(
            today = today,
            budget = budget(today, paydays, sources),
            spentThisMonth = Money(movements.expensesBetween(month.atDay(1), month.atEndOfMonth())),
            upcoming = BudgetEngine.upcoming(AlertEngine.commitments(sources, today.plusDays(UPCOMING_DAYS))),
            savingsBalance = ledger.balance(Pot.SAVINGS),
            internalDebt = Money(db.internalLoanDao().totalOutstanding()),
            fixedSavingsThisMonth = salary.fixedSavingsMovement(month)?.let { Money(it.amountCents) } ?: Money.ZERO,
            externalDebt = debtPosition().externalResidual,
            mistakesThisMonth = Money(movements.expensesBetween(month.atDay(1), month.atEndOfMonth(), avoidableOnly = true)),
            alertCount = AlertEngine.alerts(today, defaultLeadDays(), sources).size,
            coverage = AlertEngine.coverage(today, available, sources),
        )
    }

    // ---------- Interni ----------

    private suspend fun sources(today: LocalDate, paydays: Paydays): AlertSources {
        val resolved = db.paymentOccurrenceDao().getAllWithAmounts()
        val bySchedule = resolved.filter { it.occurrence.scheduledPaymentId != null }
            .groupBy({ it.occurrence.scheduledPaymentId!! }, { it.resolved() })
        val byLoan = resolved.filter { it.occurrence.externalLoanId != null }
            .groupBy({ it.occurrence.externalLoanId!! }, { it.resolved() })

        val scheduled = db.scheduledPaymentDao().getActive().map { s ->
            ScheduledSource(
                id = s.id, kind = s.kind, name = s.name, amount = Money(s.amountCents), isEstimate = s.isEstimate,
                categoryId = s.categoryId, rule = s.rule(), leadDays = s.leadDays, resolved = bySchedule[s.id].orEmpty(),
            )
        }
        val loans = db.externalLoanDao().getActiveWithPayments().map { l ->
            LoanSource(
                id = l.loan.id, name = l.loan.name, installment = Money(l.loan.installmentCents),
                categoryId = l.loan.categoryId, rule = l.loan.installmentRule(),
                paidBeforeTracking = l.loan.paidBeforeTracking, resolved = byLoan[l.loan.id].orEmpty(),
            )
        }
        val internal = db.internalLoanDao().getAllWithRepayments()
            .filter { it.remaining.isPositive }
            .map { InternalLoanSource(it.loan.id, it.loan.reason, it.remaining, it.loan.targetDate) }
        // Lo stipendio che conta è quello del periodo in corso: il suo giorno di paga è già passato.
        val month = paydays.periodContaining(today).month
        val salarySource = SalarySource(month, paydays.payday(month), salary.isSalaryRecorded(month))
        return AlertSources(scheduled, loans, internal, listOf(salarySource))
    }

    private suspend fun budget(today: LocalDate, paydays: Paydays, sources: AlertSources): BudgetStatus {
        val period = paydays.periodContaining(today)
        val committed = AlertEngine.commitments(sources, period.endInclusive).sumOfMoney { it.amount }
        val living = if (salary.isSalaryRecorded(period.month)) livingBudget(period, sources) else null
        return BudgetEngine.status(today, period, ledger.balance(Pot.AVAILABLE), committed, living)
    }

    /** Disponibile per vivere del periodo, come calcolato al giorno di paga. */
    private suspend fun livingBudget(period: SalaryPeriod, sources: AlertSources): Money {
        val entries = salary.salaryEntries(period.month).sumOfMoney { Money(it.amountCents) }
        val fixed = salary.fixedSavingsMovement(period.month)?.let { Money(it.amountCents) } ?: Money.ZERO
        return entries - fixed - periodCommitments(period, sources)
    }

    /** Impegni del periodo: quelli già pagati nel periodo più quelli ancora aperti fino alla sua fine. */
    private suspend fun periodCommitments(period: SalaryPeriod, sources: AlertSources): Money {
        val paid = Money(movements.plannedExpensesBetween(period.start, period.endInclusive))
        val open = AlertEngine.commitments(sources, period.endInclusive).sumOfMoney { it.amount }
        return paid + open
    }

    /**
     * Spesa variabile media degli ultimi periodi di stipendio completi. Contano solo i periodi
     * iniziati dopo la prima spesa registrata: un periodo a metà farebbe sembrare tutto più leggero.
     * Senza storico la stima è l'intero disponibile per vivere: nessun extra proposto.
     */
    private suspend fun expectedVariableSpending(month: YearMonth, cascade: SalaryCascade): Pair<Money, Int> {
        val first = movements.firstExpenseDate() ?: return cascade.livingBudget.atLeastZero() to 0
        val paydays = calendar.paydays()
        val totals = (1..HISTORY_PERIODS).map { paydays.period(month.minusMonths(it.toLong())) }
            .filter { !it.start.isBefore(first) && it.endInclusive.isBefore(today()) }
            .map { Money(movements.variableExpensesBetween(it.start, it.endInclusive)) }
        if (totals.isEmpty()) return cascade.livingBudget.atLeastZero() to 0
        return totals.sumOfMoney { it }.scaled(1, totals.size.toLong()) to totals.size
    }

    private suspend fun summarize(l: ExternalLoanWithPayments): LoanSummary {
        val loan = l.loan
        val statement = loan.residualOverrideCents?.let(::Money)
        val statementDate = loan.residualOverrideDate
        val extra = if (statement != null && statementDate != null) {
            Money(db.externalLoanDao().extrasAfter(loan.id, statementDate))
        } else {
            Money(l.paidExtraCents)
        }
        return LoanAnalyzer.summarize(loan.terms(), LoanProgress(l.paidInstallments, extra, statement, statementDate))
    }

    private fun Money.atLeastZero(): Money = if (isNegative) Money.ZERO else this

    companion object {
        const val DEFAULT_LEAD_DAYS = 7
        const val UPCOMING_DAYS = 30L
        const val HISTORY_PERIODS = 3
    }
}
