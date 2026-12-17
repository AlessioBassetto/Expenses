package it.alessiobassetto.expenses.engine.money

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AmountInputTest {

    private fun type(vararg digits: Int): AmountInput =
        digits.fold(AmountInput()) { acc, d -> acc.appendDigit(d) }

    @Test
    fun `una cifra vale un centesimo`() {
        assertEquals(Money(1), type(1).money)
    }

    @Test
    fun `tre cinque zero fa tre euro e cinquanta`() {
        assertEquals(Money(350), type(3, 5, 0).money)
        assertEquals("3,50", ItalianFormat.moneyPlain(type(3, 5, 0).money))
    }

    @Test
    fun `gli zeri iniziali vengono ignorati`() {
        assertEquals(Money(5), type(0, 0, 5).money)
        assertTrue(type(0, 0).isEmpty)
    }

    @Test
    fun `doppio zero per gli importi tondi`() {
        assertEquals(Money(500), type(5).appendDoubleZero().money)
        assertTrue(AmountInput().appendDoubleZero().isEmpty)
    }

    @Test
    fun `cancella toglie l'ultima cifra`() {
        assertEquals(Money(35), type(3, 5, 0).backspace().money)
        assertTrue(type(1).backspace().isEmpty)
        assertTrue(AmountInput().backspace().isEmpty)
        assertTrue(type(1, 2, 3).clear().isEmpty)
    }

    @Test
    fun `oltre il massimo le cifre vengono ignorate`() {
        val max = type(9, 9, 9, 9, 9, 9, 9, 9, 9)
        assertEquals(AmountInput.MAX_CENTS, max.cents)
        assertEquals(max, max.appendDigit(9))
        assertEquals(max, max.appendDoubleZero())
        // "00" non viene applicato a metà: o entrambe le cifre o nessuna.
        val eight = type(9, 9, 9, 9, 9, 9, 9, 9)
        assertEquals(eight, eight.appendDoubleZero())
    }

    @Test
    fun `cifre non valide rifiutate`() {
        assertThrows<IllegalArgumentException> { AmountInput().appendDigit(10) }
        assertThrows<IllegalArgumentException> { AmountInput(-1) }
    }
}
