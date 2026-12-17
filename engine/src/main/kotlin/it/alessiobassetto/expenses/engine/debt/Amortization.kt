package it.alessiobassetto.expenses.engine.debt

import it.alessiobassetto.expenses.engine.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Esito del rimborso di un debito mese per mese. */
data class Payoff(
    val months: Int,
    val interest: Money,
    /** Tutto ciò che si paga da qui alla fine (rate, ultima rata ridotta, versamenti extra). */
    val totalPaid: Money,
    /** Capitale rimborsato in anticipo con i versamenti extra. */
    val prepaid: Money,
)

/**
 * Ammortamento alla francese (rata costante), il più comune per prestiti e finanziamenti.
 * I tassi sono mensili e decimali (0,005 = 0,5 % al mese = TAN 6 %).
 */
object Amortization {

    internal val MC = MathContext(34, RoundingMode.HALF_EVEN)
    const val MAX_MONTHS = 1_200

    /** Tasso mensile dal TAN in punti base: 600 (6 %) → 0,005. */
    fun monthlyRate(tanBps: Int): BigDecimal = BigDecimal(tanBps).divide(BigDecimal(120_000), MC)

    /** TAN in punti base dal tasso mensile, arrotondato. */
    fun tanBps(monthlyRate: BigDecimal): Int = monthlyRate.multiply(BigDecimal(120_000)).setScale(0, RoundingMode.HALF_UP).toInt()

    fun installment(principal: Money, monthlyRate: BigDecimal, months: Int): Money {
        require(months > 0) { "Numero di rate non valido" }
        return Money(exactInstallment(BigDecimal.valueOf(principal.cents), monthlyRate, months).setScale(0, RoundingMode.HALF_UP).longValueExact())
    }

    /**
     * Tasso mensile implicito di un finanziamento di cui si conoscono solo importo, rata e numero
     * di rate (quando il TAN non è indicato). Zero se la rata non comporta interessi.
     */
    fun implicitMonthlyRate(principal: Money, installment: Money, months: Int): BigDecimal {
        require(months > 0 && principal.isPositive && installment.isPositive) { "Dati del finanziamento non validi" }
        if (installment.cents.toBigInteger() * months.toBigInteger() <= principal.cents.toBigInteger()) return BigDecimal.ZERO
        val p = BigDecimal.valueOf(principal.cents)
        val target = BigDecimal.valueOf(installment.cents)
        var low = BigDecimal.ZERO
        var high = BigDecimal.ONE // 100 % al mese: oltre non è un finanziamento reale
        repeat(200) {
            val mid = low.add(high).divide(BigDecimal(2), MC)
            if (exactInstallment(p, mid, months) > target) high = mid else low = mid
        }
        return low.add(high).divide(BigDecimal(2), MC)
    }

    /** Capitale residuo dopo [paid] rate. */
    fun residual(principal: Money, monthlyRate: BigDecimal, installment: Money, paid: Int): Money {
        if (paid <= 0) return principal
        val p = BigDecimal.valueOf(principal.cents)
        val a = BigDecimal.valueOf(installment.cents)
        val value = if (monthlyRate.signum() == 0) {
            p.subtract(a.multiply(BigDecimal(paid)))
        } else {
            val growth = BigDecimal.ONE.add(monthlyRate).pow(paid, MC)
            p.multiply(growth).subtract(a.multiply(growth.subtract(BigDecimal.ONE)).divide(monthlyRate, MC))
        }
        return Money(value.max(BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP).longValueExact())
    }

    /**
     * Rimborso mese per mese al centesimo, con un versamento extra subito ([oneOff]) e/o ogni mese
     * ([monthlyExtra]) che riducono il capitale lasciando invariata la rata.
     * Null se la rata non copre nemmeno gli interessi: il debito non si estingue mai.
     */
    fun simulate(
        residual: Money,
        monthlyRate: BigDecimal,
        installment: Money,
        monthlyExtra: Money = Money.ZERO,
        oneOff: Money = Money.ZERO,
    ): Payoff? {
        val first = minOf(oneOff, residual).coerceAtLeastZero()
        var remaining = residual - first
        var prepaid = first
        var totalPaid = first
        var interestTotal = Money.ZERO
        var months = 0
        while (remaining.isPositive) {
            if (months >= MAX_MONTHS) return null
            val interest = interestOn(remaining, monthlyRate)
            if (installment + monthlyExtra <= interest) return null
            val due = remaining + interest
            val payment = minOf(installment, due)
            remaining = due - payment
            val extra = minOf(monthlyExtra, remaining)
            remaining -= extra
            prepaid += extra
            totalPaid += payment + extra
            interestTotal += interest
            months++
        }
        return Payoff(months, interestTotal, totalPaid, prepaid)
    }

    /** Interessi di un mese sul capitale residuo, al centesimo. */
    fun interestOn(residual: Money, monthlyRate: BigDecimal): Money =
        Money(BigDecimal.valueOf(residual.cents).multiply(monthlyRate).setScale(0, RoundingMode.HALF_UP).longValueExact())

    private fun exactInstallment(principal: BigDecimal, monthlyRate: BigDecimal, months: Int): BigDecimal {
        if (monthlyRate.signum() == 0) return principal.divide(BigDecimal(months), MC)
        val growth = BigDecimal.ONE.add(monthlyRate).pow(months, MC)
        return principal.multiply(monthlyRate).multiply(growth).divide(growth.subtract(BigDecimal.ONE), MC)
    }

    private fun Money.coerceAtLeastZero(): Money = if (isNegative) Money.ZERO else this
}
