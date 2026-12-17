package it.alessiobassetto.expenses.engine.goal

import it.alessiobassetto.expenses.engine.calendar.Paydays
import it.alessiobassetto.expenses.engine.money.Money
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class GoalInput(
    val target: Money,
    val targetDate: LocalDate?,
    /** Saldo reale del Fondo: i soldi prestati a te stesso non ci sono e non contano. */
    val savingsBalance: Money,
    /** Prestiti interni da reintegrare: mostrati a parte, mai come risparmio. */
    val internalDebt: Money,
    val fixedMonthly: Money,
    /** La quota fissa di questo mese è già nel Fondo? */
    val fixedTransferredThisMonth: Boolean,
)

data class GoalPlan(
    val target: Money,
    val saved: Money,
    val toRestore: Money,
    val remaining: Money,
    /** Avanzamento reale, in punti base (10.000 = 100 %). */
    val progressBps: Int,
    /** Avanzamento che avresti reintegrando i prestiti interni. */
    val progressIfRestoredBps: Int,
    val reached: Boolean,
    /** Quote fisse che arriveranno entro la scadenza. */
    val remainingQuotas: Int?,
    /** Dove arrivi alla scadenza con la sola quota fissa. */
    val projectedWithFixed: Money?,
    val fixedIsEnough: Boolean?,
    /** Quanto manca oltre la quota fissa (zero se basta). */
    val shortfall: Money,
    val extraPerMonth: Money,
    val extraPerWeek: Money,
    val extraPerDay: Money,
    /** Stipendi per arrivarci con la sola quota fissa; null se la quota è zero. */
    val monthsWithFixed: Int?,
    val estimatedDateWithFixed: LocalDate?,
    val isPastDue: Boolean,
)

/**
 * Obiettivo di risparmio. La quota fissa entra già nel calcolo (niente doppi conteggi):
 * il piano dice se basta da sola o quanto serve in più al mese, alla settimana e al giorno.
 */
object GoalPlanner {

    private const val FULL = 10_000L

    fun plan(input: GoalInput, today: LocalDate, paydays: Paydays): GoalPlan {
        require(input.target.isPositive) { "L'obiettivo deve essere maggiore di zero" }
        val saved = if (input.savingsBalance.isNegative) Money.ZERO else input.savingsBalance
        val remaining = (input.target - saved).let { if (it.isNegative) Money.ZERO else it }
        val reached = remaining.isZero

        var quotas: Int? = null
        var projected: Money? = null
        var shortfall = Money.ZERO
        var perMonth = Money.ZERO
        var perWeek = Money.ZERO
        var perDay = Money.ZERO
        var pastDue = false
        if (input.targetDate != null) {
            pastDue = input.targetDate < today && !reached
            val q = if (input.targetDate < today) 0 else quotaPaydays(input, today, paydays, until = input.targetDate).size
            quotas = q
            projected = saved + input.fixedMonthly * q
            shortfall = (input.target - projected).let { if (it.isNegative) Money.ZERO else it }
            if (shortfall.isPositive) {
                val days = ChronoUnit.DAYS.between(today, input.targetDate)
                perMonth = if (q > 0) shortfall.scaled(1, q.toLong(), RoundingMode.UP) else shortfall
                perWeek = if (days > 0) shortfall.scaled(1, (days + 6) / 7, RoundingMode.UP) else shortfall
                perDay = if (days > 0) shortfall.scaled(1, days, RoundingMode.UP) else shortfall
            }
        }

        val monthsWithFixed: Int?
        val dateWithFixed: LocalDate?
        when {
            reached -> {
                monthsWithFixed = 0
                dateWithFixed = today
            }
            !input.fixedMonthly.isPositive -> {
                monthsWithFixed = null
                dateWithFixed = null
            }
            else -> {
                val needed = remaining.cents.let { (it + input.fixedMonthly.cents - 1) / input.fixedMonthly.cents }.toInt()
                monthsWithFixed = needed
                dateWithFixed = quotaPaydays(input, today, paydays, count = needed).lastOrNull()
            }
        }

        return GoalPlan(
            target = input.target,
            saved = saved,
            toRestore = input.internalDebt,
            remaining = remaining,
            progressBps = bps(saved, input.target),
            progressIfRestoredBps = bps(saved + input.internalDebt, input.target),
            reached = reached,
            remainingQuotas = quotas,
            projectedWithFixed = projected,
            fixedIsEnough = projected?.let { it >= input.target },
            shortfall = shortfall,
            extraPerMonth = perMonth,
            extraPerWeek = perWeek,
            extraPerDay = perDay,
            monthsWithFixed = monthsWithFixed,
            estimatedDateWithFixed = dateWithFixed,
            isPastDue = pastDue,
        )
    }

    /**
     * Giorni di paga delle prossime quote fisse: quella di questo mese se non è ancora nel Fondo,
     * poi una per mese. Si ferma a [until] o dopo [count] quote.
     */
    private fun quotaPaydays(
        input: GoalInput,
        today: LocalDate,
        paydays: Paydays,
        until: LocalDate? = null,
        count: Int? = null,
    ): List<LocalDate> {
        val result = mutableListOf<LocalDate>()
        var month = YearMonth.from(today).let { if (input.fixedTransferredThisMonth) it.plusMonths(1) else it }
        while (count == null || result.size < count) {
            val payday = paydays.payday(month)
            if (until != null && payday > until) break
            result += payday
            month = month.plusMonths(1)
            if (result.size > MAX_QUOTAS) break
        }
        return result
    }

    private const val MAX_QUOTAS = 1_200

    private fun bps(part: Money, whole: Money): Int =
        (part.cents.coerceAtLeast(0).toBigInteger() * FULL.toBigInteger() / whole.cents.toBigInteger())
            .toLong().coerceAtMost(FULL).toInt()
}
