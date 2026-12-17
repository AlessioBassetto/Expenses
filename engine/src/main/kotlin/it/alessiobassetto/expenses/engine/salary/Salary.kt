package it.alessiobassetto.expenses.engine.salary

import it.alessiobassetto.expenses.engine.calendar.SalaryPeriod
import it.alessiobassetto.expenses.engine.debt.DebtPayoff
import it.alessiobassetto.expenses.engine.debt.DebtPosition
import it.alessiobassetto.expenses.engine.model.AllocationScenario
import it.alessiobassetto.expenses.engine.money.Money
import java.math.RoundingMode

sealed interface Sustainability {
    data object Sustainable : Sustainability

    /** Quota fissa + impegni superano lo stipendio di [shortfall]; la quota massima che ci sta è [maxSustainableSavings]. */
    data class Unsustainable(val shortfall: Money, val maxSustainableSavings: Money) : Sustainability
}

/**
 * Riepilogo a cascata dello stipendio:
 * stipendio + extra − quota fissa = netto dopo il risparmio − impegni del periodo = disponibile per vivere.
 */
data class SalaryCascade(
    val nominal: Money,
    val extras: Money,
    val fixedSavings: Money,
    /** Abbonamenti, rate e scadenze da pagare fino al prossimo stipendio (scaduti compresi). */
    val commitments: Money,
    val period: SalaryPeriod,
) {
    val gross: Money get() = nominal + extras
    val netAfterSavings: Money get() = gross - fixedSavings
    val livingBudget: Money get() = netAfterSavings - commitments
    val perDay: Money get() = livingBudget.scaled(1, period.days.toLong(), RoundingMode.DOWN)
    val perWeek: Money get() = livingBudget.scaled(7, period.days.toLong(), RoundingMode.DOWN)

    val sustainability: Sustainability
        get() {
            val needed = fixedSavings + commitments
            if (needed <= gross) return Sustainability.Sustainable
            val max = gross - commitments
            return Sustainability.Unsustainable(needed - gross, if (max.isNegative) Money.ZERO else max)
        }
}

/** Uno dei tre scenari del piano extra recupero debiti. */
data class AllocationPlan(
    val scenario: AllocationScenario,
    /** Quanto destinare in più questo mese, in totale. */
    val extra: Money,
    val internalRepay: Money,
    val externalExtra: Money,
    val extraSavings: Money,
    /** Stipendi necessari per azzerare tutti i debiti ripetendo il piano ogni mese (null = mai). */
    val monthsToDebtFree: Int?,
)

/**
 * Piano extra recupero debiti. Il margine è ciò che resta del disponibile per vivere dopo la spesa
 * variabile prevista (media dei mesi scorsi). Ogni scenario ne usa una parte:
 * - Aggressivo: 90 % del margine, tutto sui debiti;
 * - Equilibrato: 60 % del margine, due terzi sui debiti e un terzo risparmio aggiuntivo;
 * - Minimo sostenibile: 30 % del margine, tutto sui debiti.
 * Sui debiti si reintegra prima il Fondo, poi si versa extra sui finanziamenti; senza debiti va tutto in risparmio.
 */
object AllocationPlanner {

    private data class Rule(val marginShareBps: Int, val debtWeight: Long, val savingsWeight: Long)

    private val RULES = mapOf(
        AllocationScenario.AGGRESSIVE to Rule(9_000, 1, 0),
        AllocationScenario.BALANCED to Rule(6_000, 2, 1),
        AllocationScenario.MINIMUM to Rule(3_000, 1, 0),
    )

    fun margin(livingBudget: Money, expectedVariableSpending: Money): Money =
        (livingBudget - expectedVariableSpending).let { if (it.isNegative) Money.ZERO else it }

    fun plans(livingBudget: Money, expectedVariableSpending: Money, debts: DebtPosition): List<AllocationPlan> {
        val margin = margin(livingBudget, expectedVariableSpending)
        return AllocationScenario.entries.map { scenario ->
            val rule = RULES.getValue(scenario)
            val extra = margin.percentBps(rule.marginShareBps, RoundingMode.DOWN)
            val (forDebts, forSavings) = if (extra.isZero) {
                Money.ZERO to Money.ZERO
            } else {
                extra.allocate(listOf(rule.debtWeight, rule.savingsWeight)).let { it[0] to it[1] }
            }
            val internal = minOf(forDebts, debts.internalDebt)
            val external = minOf(forDebts - internal, debts.externalResidual)
            val savings = forSavings + (forDebts - internal - external)
            AllocationPlan(
                scenario = scenario,
                extra = extra,
                internalRepay = internal,
                externalExtra = external,
                extraSavings = savings,
                monthsToDebtFree = DebtPayoff.monthsToDebtFree(debts, internal + external),
            )
        }
    }
}
