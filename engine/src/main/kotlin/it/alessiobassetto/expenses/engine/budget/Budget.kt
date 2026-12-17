package it.alessiobassetto.expenses.engine.budget

import it.alessiobassetto.expenses.engine.alerts.Commitment
import it.alessiobassetto.expenses.engine.alerts.Coverage
import it.alessiobassetto.expenses.engine.calendar.SalaryPeriod
import it.alessiobassetto.expenses.engine.money.Money
import java.math.RoundingMode
import java.time.LocalDate

/** Colore semantico del disponibile: verde in linea, ambra sotto il ritmo, rosso sotto zero. */
enum class Health { GREEN, AMBER, RED }

data class BudgetStatus(
    val period: SalaryPeriod,
    val available: Money,
    /** Pagamenti ancora da fare fino al prossimo stipendio, scaduti compresi. */
    val committed: Money,
    /** Disponibile reale rimanente: saldo Disponibile − impegni del periodo. */
    val realRemaining: Money,
    val daysLeft: Int,
    /** Quanto puoi spendere al giorno fino al prossimo stipendio. */
    val dailySpendable: Money,
    val health: Health,
)

/**
 * Tutto ciò che mostrano la Dashboard e i widget, calcolato una volta sola:
 * app e widget non possono mostrare numeri diversi.
 */
data class HomeSnapshot(
    val today: LocalDate,
    val budget: BudgetStatus,
    val spentThisMonth: Money,
    /** Prossime scadenze, prima le scadute. */
    val upcoming: List<Commitment>,
    val savingsBalance: Money,
    val internalDebt: Money,
    /** Quota fissa accantonata questo mese (zero se non ancora). */
    val fixedSavingsThisMonth: Money,
    val externalDebt: Money,
    val mistakesThisMonth: Money,
    val alertCount: Int,
    val coverage: Coverage,
) {
    val totalDebt: Money get() = internalDebt + externalDebt
}

object BudgetEngine {

    /**
     * Stato del budget nel periodo di stipendio. [livingBudget] è il disponibile per vivere calcolato
     * al giorno di paga: serve per capire se stai spendendo più in fretta del previsto.
     */
    fun status(
        today: LocalDate,
        period: SalaryPeriod,
        available: Money,
        committed: Money,
        livingBudget: Money?,
    ): BudgetStatus {
        val remaining = available - committed
        val daysLeft = period.daysLeft(today)
        val daily = if (daysLeft > 0) remaining.scaled(1, daysLeft.toLong(), RoundingMode.DOWN) else remaining
        val health = when {
            remaining.isNegative -> Health.RED
            livingBudget != null && livingBudget.isPositive -> {
                val expected = livingBudget.scaled(daysLeft.toLong(), period.days.toLong(), RoundingMode.DOWN)
                if (remaining >= expected) Health.GREEN else Health.AMBER
            }
            remaining.isPositive -> Health.GREEN
            else -> Health.AMBER
        }
        return BudgetStatus(period, available, committed, remaining, daysLeft, daily, health)
    }

    /** Le prossime [limit] scadenze: prima quelle scadute, poi per data. */
    fun upcoming(commitments: List<Commitment>, limit: Int = 3): List<Commitment> =
        commitments.sortedWith(compareBy({ it.effectiveDate }, { it.title })).take(limit)
}
