package it.alessiobassetto.expenses.domain

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.repository.MovementFilter
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.money.sumOfMoney
import it.alessiobassetto.expenses.engine.reality.CancelCandidate
import it.alessiobassetto.expenses.engine.reality.CategoryRank
import it.alessiobassetto.expenses.engine.reality.LeverReport
import it.alessiobassetto.expenses.engine.reality.MicroReport
import it.alessiobassetto.expenses.engine.reality.MistakeFilter
import it.alessiobassetto.expenses.engine.reality.MistakeWall
import it.alessiobassetto.expenses.engine.reality.MonthlyVerdict
import it.alessiobassetto.expenses.engine.reality.RealityEngine
import it.alessiobassetto.expenses.engine.reality.ReasonRank
import it.alessiobassetto.expenses.engine.reality.SalaryDaysBurned
import it.alessiobassetto.expenses.engine.reality.Window
import java.time.LocalDate
import java.time.YearMonth

data class RealityReport(
    /** Intervallo di classifiche, micro-spese e leve (mai prima della prima spesa registrata). */
    val window: Window,
    /** Mese di calendario di giorni bruciati e verdetto. */
    val month: YearMonth,
    val ranking: List<CategoryRank>,
    val reasons: List<ReasonRank>,
    val micro: MicroReport,
    /** Null finché non c'è uno stipendio nominale da usare come metro. */
    val salaryDays: SalaryDaysBurned?,
    val verdict: MonthlyVerdict,
    val levers: LeverReport,
)

/** Dura Realtà sui dati veri. Non scrive mai nulla. */
class RealityService(
    private val db: AppDatabase,
    private val overview: OverviewService,
    private val salary: SalaryRepository,
    private val settings: SettingsRepository,
    private val calendar: CalendarService,
) {
    private val movements = db.movementDao()

    suspend fun microThreshold(): Money =
        settings.getLong(SettingKeys.MICRO_EXPENSE_THRESHOLD_CENTS)?.let(::Money) ?: RealityEngine.DEFAULT_MICRO_THRESHOLD

    suspend fun report(
        today: LocalDate = overview.today(),
        windowDays: Long = DEFAULT_WINDOW_DAYS,
        month: YearMonth = YearMonth.from(today),
    ): RealityReport {
        val window = analysisWindow(today, windowDays)
        val entries = movements.spendingBetween(window.from, window.to).map { it.entry() }
        val monthEntries = movements.spendingBetween(month.atDay(1), month.atEndOfMonth()).map { it.entry() }
        val toCancel = db.scheduledPaymentDao().getActive()
            .filter { it.kind == ScheduledKind.SUBSCRIPTION && it.markedToCancel }
            .map { CancelCandidate(it.id, it.name, it.yearlyCost() ?: Money(it.amountCents)) }
        val cancelIds = toCancel.map { it.scheduledPaymentId }.toSet()
        val plan = db.salaryMonthDao().get(month)
        val plannedDebt = plan?.planConfirmedAt?.let {
            Money((plan.plannedInternalRepayCents ?: 0) + (plan.plannedExternalExtraCents ?: 0))
        }

        return RealityReport(
            window = window,
            month = month,
            ranking = RealityEngine.categoryRanking(entries),
            reasons = RealityEngine.reasonRanking(entries),
            micro = RealityEngine.microExpenses(entries, window, microThreshold()),
            salaryDays = RealityEngine.salaryDaysBurned(
                nominalSalary = nominalSalary(month),
                workingDays = calendar.calendar().workingDays(month),
                avoidable = monthEntries.filter { it.isAvoidable && it.scheduledPaymentId !in cancelIds }.sumOfMoney { it.amount },
                uselessSubscriptions = monthEntries.filter { it.scheduledPaymentId in cancelIds }.sumOfMoney { it.amount },
            ),
            verdict = RealityEngine.verdict(
                month = month,
                savingsNetChange = Money(movements.netChange(Pot.SAVINGS.name, month.atDay(1), month.atEndOfMonth())),
                goal = overview.goalPlan(today),
                plannedDebtRepayment = plannedDebt,
                actualDebtRepayment = Money(movements.debtRepaymentsBetween(month.atDay(1), month.atEndOfMonth())),
            ),
            levers = RealityEngine.levers(entries, window, toCancel, overview.debtPosition(), plannedDebt ?: Money.ZERO),
        )
    }

    /** Muro degli Errori: tutte le spese evitabili, con i filtri scelti. */
    suspend fun mistakeWall(filter: MistakeFilter = MistakeFilter()): MistakeWall {
        val from = filter.from ?: MovementFilter.MIN_DATE
        val to = filter.to ?: MovementFilter.MAX_DATE
        val entries = movements.spendingBetween(from, to).filter { it.isAvoidable }.map { it.entry() }
        return RealityEngine.mistakeWall(entries, filter)
    }

    /** Gli ultimi [days] giorni, ma non prima della prima spesa: le medie non si diluiscono su giorni vuoti. */
    private suspend fun analysisWindow(today: LocalDate, days: Long): Window {
        val window = Window.lastDays(today, days)
        val first = movements.firstExpenseDate() ?: return window
        return if (first.isAfter(window.from) && !first.isAfter(today)) Window(first, today) else window
    }

    /** Stipendio nominale del mese; se non c'è ancora, quello del mese prima. */
    private suspend fun nominalSalary(month: YearMonth): Money {
        for (m in listOf(month, month.minusMonths(1))) {
            val nominal = salary.salaryEntries(m).filter { it.incomeType == IncomeType.SALARY }.sumOfMoney { Money(it.amountCents) }
            if (nominal.isPositive) return nominal
        }
        return Money.ZERO
    }

    companion object {
        const val DEFAULT_WINDOW_DAYS = 90L
    }
}
