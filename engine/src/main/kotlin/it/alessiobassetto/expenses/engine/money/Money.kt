package it.alessiobassetto.expenses.engine.money

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Importo in centesimi di euro. 1 = 0,01 €, 1250 = 12,50 €.
 *
 * Tutte le operazioni sono intere ed esatte; un overflow solleva ArithmeticException
 * invece di produrre silenziosamente un numero sbagliato. Le operazioni che dividono
 * arrotondano esplicitamente al centesimo.
 */
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {

    operator fun plus(other: Money): Money = Money(Math.addExact(cents, other.cents))
    operator fun minus(other: Money): Money = Money(Math.subtractExact(cents, other.cents))
    operator fun unaryMinus(): Money = Money(Math.negateExact(cents))
    operator fun times(factor: Int): Money = Money(Math.multiplyExact(cents, factor.toLong()))
    operator fun times(factor: Long): Money = Money(Math.multiplyExact(cents, factor))

    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    val isZero: Boolean get() = cents == 0L
    val isPositive: Boolean get() = cents > 0L
    val isNegative: Boolean get() = cents < 0L

    fun abs(): Money = if (cents < 0) -this else this

    /** this × numeratore / denominatore, arrotondato al centesimo. */
    fun scaled(
        numerator: Long,
        denominator: Long,
        rounding: RoundingMode = RoundingMode.HALF_UP,
    ): Money {
        require(denominator != 0L) { "Denominatore zero" }
        val result = BigDecimal.valueOf(cents)
            .multiply(BigDecimal.valueOf(numerator))
            .divide(BigDecimal.valueOf(denominator), 0, rounding)
        return Money(result.longValueExact())
    }

    /** this × fattore decimale, arrotondato al centesimo (es. 365,25 giorni). */
    fun scaled(factor: BigDecimal, rounding: RoundingMode = RoundingMode.HALF_UP): Money =
        Money(BigDecimal.valueOf(cents).multiply(factor).setScale(0, rounding).longValueExact())

    /** Percentuale espressa in punti base: 745 = 7,45 %. */
    fun percentBps(bps: Int, rounding: RoundingMode = RoundingMode.HALF_UP): Money =
        scaled(bps.toLong(), BPS_PER_UNIT, rounding)

    /**
     * Ripartisce l'importo in proporzione ai pesi, con il metodo dei resti più grandi:
     * la somma delle parti è sempre esattamente uguale all'importo, al centesimo.
     */
    fun allocate(weights: List<Long>): List<Money> {
        require(weights.isNotEmpty()) { "Servono pesi" }
        require(weights.all { it >= 0 }) { "Pesi negativi non ammessi" }
        val total = weights.sum()
        require(total > 0) { "La somma dei pesi deve essere positiva" }

        val sign = if (cents < 0) -1L else 1L
        val absolute = BigDecimal.valueOf(Math.abs(cents))
        val totalBd = BigDecimal.valueOf(total)

        val exact = weights.map { absolute.multiply(BigDecimal.valueOf(it)).divide(totalBd, 10, RoundingMode.DOWN) }
        val floors = exact.map { it.setScale(0, RoundingMode.DOWN).longValueExact() }
        var remainder = Math.abs(cents) - floors.sum()

        val result = floors.toLongArray()
        val byFraction = exact.indices.sortedWith(
            compareByDescending<Int> { exact[it].subtract(BigDecimal.valueOf(floors[it])) }.thenBy { it },
        )
        for (index in byFraction) {
            if (remainder == 0L) break
            if (weights[index] == 0L) continue
            result[index] += 1
            remainder--
        }
        return result.map { Money(it * sign) }
    }

    override fun toString(): String = ItalianFormat.money(this)

    companion object {
        val ZERO = Money(0)
        private const val BPS_PER_UNIT = 10_000L

        fun ofEuros(euros: Long, cents: Int = 0): Money {
            require(cents in 0..99) { "Centesimi fuori intervallo: $cents" }
            val sign = if (euros < 0) -1 else 1
            return Money(Math.addExact(Math.multiplyExact(euros, 100L), (sign * cents).toLong()))
        }
    }
}

fun Iterable<Money>.sum(): Money = fold(Money.ZERO) { acc, m -> acc + m }

inline fun <T> Iterable<T>.sumOfMoney(selector: (T) -> Money): Money =
    fold(Money.ZERO) { acc, item -> acc + selector(item) }
