package it.alessiobassetto.expenses.engine.money

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ItalianFormatTest {

    private val nbsp = ItalianFormat.NBSP

    @ParameterizedTest(name = "{0} centesimi → {1}")
    @CsvSource(
        "0, '0,00'",
        "1, '0,01'",
        "10, '0,10'",
        "99, '0,99'",
        "100, '1,00'",
        "1250, '12,50'",
        "123450, '1.234,50'",
        "100000000, '1.000.000,00'",
        "-1, '-0,01'",
        "-123450, '-1.234,50'",
    )
    fun `formattazione europea`(cents: Long, expected: String) {
        assertEquals(expected, ItalianFormat.moneyPlain(Money(cents)))
        assertEquals("$expected$nbsp€", ItalianFormat.money(Money(cents)))
    }

    @Test
    fun `segno più opzionale`() {
        assertEquals("+12,50$nbsp€", ItalianFormat.money(Money(1250), showPlus = true))
        assertEquals("0,00$nbsp€", ItalianFormat.money(Money.ZERO, showPlus = true))
    }

    @Test
    fun `valori estremi non vanno in errore`() {
        assertEquals("-92.233.720.368.547.758,08", ItalianFormat.moneyPlain(Money(Long.MIN_VALUE)))
        assertEquals("92.233.720.368.547.758,07", ItalianFormat.moneyPlain(Money(Long.MAX_VALUE)))
    }

    @ParameterizedTest(name = "''{0}'' → {1}")
    @CsvSource(
        "'0,01', 1",
        "'0,1', 10",
        "',50', 50",
        "'12', 1200",
        "'12,5', 1250",
        "'12,50', 1250",
        "'12.50', 1250",
        "'12.5', 1250",
        "'1.234', 123400",
        "'1.234,56', 123456",
        "'1234,56', 123456",
        "'1.000.000', 100000000",
        "'€ 12,50', 1250",
        "'12,50 €', 1250",
        "'-3,20', -320",
        "'+3,20', 320",
        "'  7  ', 700",
        "'12,', 1200",
    )
    fun `lettura importi validi`(text: String, expectedCents: Long) {
        assertEquals(Money(expectedCents), ItalianFormat.parseMoney(text))
    }

    @ParameterizedTest(name = "''{0}'' non è un importo")
    @ValueSource(
        strings = [
            "", " ", "€", "-", "abc", "12a", "0,001", "1,2,3", "1.2345", "12.34.5",
            "1.23,45", ".", ",", "12,3x", "99999999999999999999",
        ],
    )
    fun `lettura importi non validi`(text: String) {
        assertNull(ItalianFormat.parseMoney(text))
    }

    @Test
    fun `lettura con spazio non separabile`() {
        assertEquals(Money(1250), ItalianFormat.parseMoney("12,50${nbsp}€"))
    }

    @Test
    fun `formattazione e lettura sono simmetriche`() {
        listOf(0L, 1L, 99L, 1250L, 123456L, 99_999_999_99L, -45L).forEach { cents ->
            val text = ItalianFormat.money(Money(cents))
            assertEquals(Money(cents), ItalianFormat.parseMoney(text), "Per $text")
        }
    }

    @Test
    fun `percentuali e date`() {
        assertEquals("7,45$nbsp%", ItalianFormat.percentBps(745))
        assertEquals("0,05$nbsp%", ItalianFormat.percentBps(5))
        assertEquals("-1,00$nbsp%", ItalianFormat.percentBps(-100))
        assertEquals("17/12/2026", ItalianFormat.date(LocalDate.of(2026, 12, 17)))
        assertEquals("01/02/2027", ItalianFormat.date(LocalDate.of(2027, 2, 1)))
    }
}
