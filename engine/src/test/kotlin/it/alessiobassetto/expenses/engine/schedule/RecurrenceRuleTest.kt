package it.alessiobassetto.expenses.engine.schedule

import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.money.Money
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecurrenceRuleTest {

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test
    fun `addebito il 31 nei mesi più corti, anche negli anni bisestili`() {
        val rule = RecurrenceRule(d(2026, 1, 31), PeriodUnit.MONTH)
        assertEquals(
            listOf(d(2026, 1, 31), d(2026, 2, 28), d(2026, 3, 31), d(2026, 4, 30), d(2026, 5, 31)),
            rule.datesBetween(d(2026, 1, 1), d(2026, 5, 31)),
        )
        assertEquals(listOf(d(2028, 2, 29)), rule.datesBetween(d(2028, 2, 1), d(2028, 2, 29)))
        assertTrue(rule.isOccurrence(d(2026, 11, 30)))
        assertFalse(rule.isOccurrence(d(2026, 11, 29)))
    }

    @Test
    fun `trimestrale, annuale dal 29 febbraio, bisettimanale`() {
        val quarterly = RecurrenceRule(d(2026, 1, 15), PeriodUnit.MONTH, periodCount = 3)
        assertEquals(
            listOf(d(2026, 1, 15), d(2026, 4, 15), d(2026, 7, 15), d(2026, 10, 15)),
            quarterly.datesBetween(d(2026, 1, 1), d(2026, 12, 31)),
        )
        val yearly = RecurrenceRule(d(2024, 2, 29), PeriodUnit.YEAR)
        assertEquals(
            listOf(d(2024, 2, 29), d(2025, 2, 28), d(2026, 2, 28), d(2027, 2, 28), d(2028, 2, 29)),
            yearly.datesBetween(d(2024, 1, 1), d(2028, 12, 31)),
        )
        val biweekly = RecurrenceRule(d(2026, 12, 1), PeriodUnit.WEEK, periodCount = 2)
        assertEquals(listOf(d(2026, 12, 15), d(2026, 12, 29)), biweekly.datesBetween(d(2026, 12, 2), d(2026, 12, 31)))
    }

    @Test
    fun `una tantum, data di fine e numero massimo di ricorrenze`() {
        val oneOff = RecurrenceRule(d(2027, 3, 31))
        assertEquals(listOf(d(2027, 3, 31)), oneOff.datesBetween(d(2027, 1, 1), d(2027, 12, 31)))
        assertTrue(oneOff.datesBetween(d(2027, 4, 1), d(2027, 12, 31)).isEmpty())
        assertEquals(0, oneOff.indexOf(d(2027, 3, 31)))

        val ending = RecurrenceRule(d(2026, 1, 10), PeriodUnit.MONTH, endDate = d(2026, 3, 10))
        assertEquals(3, ending.datesBetween(d(2026, 1, 1), d(2026, 12, 31)).size)

        val loan = RecurrenceRule(d(2026, 1, 15), PeriodUnit.MONTH, maxOccurrences = 3)
        assertEquals(listOf(d(2026, 1, 15), d(2026, 2, 15), d(2026, 3, 15)), loan.datesBetween(d(2026, 1, 1), d(2027, 1, 1)))
        assertNull(loan.indexOf(d(2026, 4, 15)))
        assertEquals(2, loan.indexOf(d(2026, 3, 15)))
    }

    @Test
    fun `prima scadenza diversa dal giorno abituale`() {
        // Primo addebito gestito il 15 marzo, poi sempre il 10.
        val rule = RecurrenceRule(d(2026, 3, 15), PeriodUnit.MONTH, anchorDay = 10)
        assertEquals(listOf(d(2026, 3, 15), d(2026, 4, 10), d(2026, 5, 10)), rule.datesBetween(d(2026, 3, 1), d(2026, 5, 31)))
    }

    @Test
    fun `regole iniziate molti anni fa`() {
        val monthly = RecurrenceRule(d(2000, 1, 31), PeriodUnit.MONTH)
        assertEquals(listOf(d(2026, 12, 31)), monthly.datesBetween(d(2026, 12, 1), d(2026, 12, 31)))
        assertEquals(323, monthly.indexOf(d(2026, 12, 31)))
        val daily = RecurrenceRule(d(2016, 1, 1), PeriodUnit.DAY, periodCount = 10)
        val dates = daily.datesBetween(d(2026, 12, 1), d(2026, 12, 31))
        assertTrue(dates.size == 3 && dates.all { it.monthValue == 12 && it.year == 2026 }, dates.toString())
    }

    @Test
    fun `ricorrenze aperte tolgono pagate e saltate e spostano le posticipate`() {
        val rule = RecurrenceRule(d(2026, 9, 30), PeriodUnit.MONTH, anchorDay = 30)
        val resolved = listOf(
            ResolvedOccurrence(d(2026, 9, 30), OccurrenceStatus.PAID, paidAmount = Money(1_299)),
            ResolvedOccurrence(d(2026, 10, 30), OccurrenceStatus.SKIPPED),
            ResolvedOccurrence(d(2026, 11, 30), OccurrenceStatus.POSTPONED, postponedTo = d(2027, 1, 5)),
        )
        assertEquals(
            listOf(OpenOccurrence(d(2026, 12, 30), d(2026, 12, 30))),
            Occurrences.open(rule, resolved, until = d(2026, 12, 31)),
        )
        val withPostponed = Occurrences.open(rule, resolved, until = d(2027, 1, 10))
        assertEquals(listOf(d(2026, 12, 30), d(2027, 1, 5)), withPostponed.map { it.effectiveDate })
        assertTrue(withPostponed[1].isPostponed)
    }

    @Test
    fun `prima rata ancora da pagare`() {
        val rule = RecurrenceRule(d(2025, 1, 15), PeriodUnit.MONTH, anchorDay = 15, maxOccurrences = 25)
        assertEquals(d(2026, 12, 15), Occurrences.firstOpenInstallment(rule, 23, emptyList()))
        val resolved = listOf(
            ResolvedOccurrence(d(2026, 12, 15), OccurrenceStatus.PAID),
            ResolvedOccurrence(d(2027, 1, 15), OccurrenceStatus.POSTPONED, postponedTo = d(2027, 1, 30)),
        )
        assertEquals(d(2027, 1, 15), Occurrences.firstOpenInstallment(rule, 23, resolved), "Posticipata = ancora da pagare")
        val allPaid = resolved + ResolvedOccurrence(d(2027, 1, 15), OccurrenceStatus.PAID)
        assertNull(Occurrences.firstOpenInstallment(rule, 23, allPaid.filter { it.status == OccurrenceStatus.PAID }))
    }

    @Test
    fun `costo annualizzato`() {
        assertEquals(Money(15_588), Annualized.cost(Money(1_299), PeriodUnit.MONTH, 1), "12,99 al mese")
        assertEquals(Money(12_000), Annualized.cost(Money(3_000), PeriodUnit.MONTH, 3), "30,00 a trimestre")
        assertEquals(Money(8_999), Annualized.cost(Money(8_999), PeriodUnit.YEAR, 1))
        assertEquals(Money(5_000), Annualized.cost(Money(10_000), PeriodUnit.YEAR, 2), "Ogni due anni")
        assertEquals(Money(52_143), Annualized.cost(Money(1_000), PeriodUnit.WEEK, 1), "10,00 a settimana")
        assertEquals(Money(127_750), Annualized.cost(Money(350), PeriodUnit.DAY, 1), "3,50 al giorno")
        assertNull(Annualized.cost(Money(20_000), null, 1))
        assertEquals(Money(1_299), Annualized.monthly(Money(15_588)))
    }
}
