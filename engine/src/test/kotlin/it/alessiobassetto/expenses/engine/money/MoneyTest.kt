package it.alessiobassetto.expenses.engine.money

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MoneyTest {

    @Test
    fun `un centesimo resta un centesimo`() {
        val m = Money(1)
        assertEquals(1L, m.cents)
        assertTrue(m.isPositive)
        assertEquals(Money(3), m + m + m)
    }

    @Test
    fun `somme di centesimi sono esatte dove il double sbaglia`() {
        // 0.1 + 0.2 in double = 0.30000000000000004
        assertEquals(Money(30), Money(10) + Money(20))
        val tenThousandCents = List(10_000) { Money(1) }.sum()
        assertEquals(Money(10_000), tenThousandCents)
    }

    @Test
    fun `ofEuros costruisce importi positivi e negativi`() {
        assertEquals(Money(1250), Money.ofEuros(12, 50))
        assertEquals(Money(-550), Money.ofEuros(-5, 50))
        assertThrows<IllegalArgumentException> { Money.ofEuros(1, 100) }
    }

    @Test
    fun `overflow solleva eccezione invece di sbagliare in silenzio`() {
        assertThrows<ArithmeticException> { Money(Long.MAX_VALUE) + Money(1) }
        assertThrows<ArithmeticException> { Money(Long.MAX_VALUE) * 2 }
    }

    @Test
    fun `scaled arrotonda al centesimo con HALF_UP`() {
        // 3,50 € al giorno per 365 giorni = 1.277,50 €
        assertEquals(Money(127_750), Money(350).scaled(365, 1))
        // 10,00 € / 3 = 3,33 €; 20,00 € / 3 = 6,67 €
        assertEquals(Money(333), Money(1000).scaled(1, 3))
        assertEquals(Money(667), Money(2000).scaled(1, 3))
        // 0,01 € × 365,25 = 3,6525 → 3,65 €
        assertEquals(Money(365), Money(1).scaled(BigDecimal("365.25")))
        assertThrows<IllegalArgumentException> { Money(1).scaled(1, 0) }
    }

    @Test
    fun `percentuali in punti base`() {
        // 7,45 % di 1.000,00 € = 74,50 €
        assertEquals(Money(7450), Money(100_000).percentBps(745))
        // 1 % di 0,49 € = 0,0049 → 0,00 €; di 0,50 € = 0,005 → 0,01 €
        assertEquals(Money(0), Money(49).percentBps(100))
        assertEquals(Money(1), Money(50).percentBps(100))
    }

    @Test
    fun `allocate rispetta sempre il totale al centesimo`() {
        val parts = Money(100).allocate(listOf(1, 1, 1))
        assertEquals(listOf(Money(34), Money(33), Money(33)), parts)
        assertEquals(Money(100), parts.sum())

        val one = Money(1).allocate(listOf(50, 30, 20))
        assertEquals(Money(1), one.sum())
        assertEquals(Money(1), one[0])

        val uneven = Money(123_457).allocate(listOf(50, 30, 20))
        assertEquals(Money(123_457), uneven.sum())

        val negative = Money(-100).allocate(listOf(1, 1, 1))
        assertEquals(Money(-100), negative.sum())
    }

    @Test
    fun `allocate non assegna nulla ai pesi zero`() {
        val parts = Money(101).allocate(listOf(0, 1, 1))
        assertEquals(Money(0), parts[0])
        assertEquals(Money(101), parts.sum())
    }

    @Test
    fun `allocate rifiuta pesi non validi`() {
        assertThrows<IllegalArgumentException> { Money(100).allocate(emptyList()) }
        assertThrows<IllegalArgumentException> { Money(100).allocate(listOf(0, 0)) }
        assertThrows<IllegalArgumentException> { Money(100).allocate(listOf(-1, 2)) }
    }

    @Test
    fun `confronto e valore assoluto`() {
        assertTrue(Money(1) > Money.ZERO)
        assertTrue(Money(-1) < Money.ZERO)
        assertEquals(Money(250), Money(-250).abs())
    }
}

private fun Money.allocate(weights: List<Int>): List<Money> = allocate(weights.map { it.toLong() })
