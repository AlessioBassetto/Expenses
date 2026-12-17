package it.alessiobassetto.expenses.engine.calendar

import it.alessiobassetto.expenses.engine.text.Countdown
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.MonthDay
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItalianCalendarTest {

    private val calendar = ItalianCalendar()

    @Test
    fun `date di Pasqua note, compresi gli estremi possibili`() {
        mapOf(
            1818 to LocalDate.of(1818, 3, 22), // la più presto possibile
            1997 to LocalDate.of(1997, 3, 30),
            2008 to LocalDate.of(2008, 3, 23),
            2019 to LocalDate.of(2019, 4, 21),
            2024 to LocalDate.of(2024, 3, 31),
            2025 to LocalDate.of(2025, 4, 20),
            2026 to LocalDate.of(2026, 4, 5),
            2027 to LocalDate.of(2027, 3, 28),
            2038 to LocalDate.of(2038, 4, 25), // la più tardi possibile
        ).forEach { (year, easter) -> assertEquals(easter, ItalianCalendar.easterSunday(year), "Pasqua $year") }
    }

    @Test
    fun `Pasqua cade sempre di domenica tra il 22 marzo e il 25 aprile`() {
        for (year in 1900..2200) {
            val easter = ItalianCalendar.easterSunday(year)
            assertEquals(java.time.DayOfWeek.SUNDAY, easter.dayOfWeek, "Pasqua $year")
            assertTrue(easter >= LocalDate.of(year, 3, 22) && easter <= LocalDate.of(year, 4, 25), "Pasqua $year: $easter")
        }
    }

    @Test
    fun `festività nazionali, Pasquetta e San Francesco dal 2026`() {
        assertEquals("Natale", calendar.holidayName(LocalDate.of(2026, 12, 25)))
        assertEquals("Lunedì dell'Angelo", calendar.holidayName(LocalDate.of(2026, 4, 6)))
        assertEquals("Festa della Liberazione", calendar.holidayName(LocalDate.of(2027, 4, 25)))
        assertTrue(calendar.isHoliday(LocalDate.of(2026, 10, 4)))
        assertFalse(calendar.isHoliday(LocalDate.of(2025, 10, 4)), "San Francesco è festa nazionale solo dal 2026")
        assertNull(calendar.holidayName(LocalDate.of(2026, 12, 24)))
        assertFalse(calendar.isWorkingDay(LocalDate.of(2026, 12, 26)))
        assertFalse(calendar.isWorkingDay(LocalDate.of(2026, 12, 19)), "Sabato")
        assertTrue(calendar.isWorkingDay(LocalDate.of(2026, 12, 23)))
    }

    @Test
    fun `ultimo giorno lavorativo con fine mese feriale, weekend e Pasquetta`() {
        assertEquals(LocalDate.of(2026, 12, 31), calendar.lastWorkingDay(YearMonth.of(2026, 12)), "Giovedì")
        assertEquals(LocalDate.of(2027, 1, 29), calendar.lastWorkingDay(YearMonth.of(2027, 1)), "Il 31 è domenica")
        assertEquals(LocalDate.of(2026, 2, 27), calendar.lastWorkingDay(YearMonth.of(2026, 2)), "Il 28 è sabato")
        assertEquals(LocalDate.of(2026, 10, 30), calendar.lastWorkingDay(YearMonth.of(2026, 10)), "Il 31 è sabato")
        // Pasqua il 30 marzo: il 31 è Pasquetta, il 29 sabato, quindi si paga venerdì 28.
        assertEquals(LocalDate.of(1997, 3, 28), calendar.lastWorkingDay(YearMonth.of(1997, 3)))
    }

    @Test
    fun `il santo patrono può spostare il giorno di paga`() {
        val rome = ItalianCalendar(MonthDay.of(6, 29))
        // 30 giugno 2029 è sabato, venerdì 29 è San Pietro e Paolo: a Roma si paga giovedì 28.
        assertEquals(LocalDate.of(2029, 6, 29), calendar.lastWorkingDay(YearMonth.of(2029, 6)))
        assertEquals(LocalDate.of(2029, 6, 28), rome.lastWorkingDay(YearMonth.of(2029, 6)))

        val cagliari = ItalianCalendar(MonthDay.of(10, 30))
        assertEquals(LocalDate.of(2026, 10, 29), cagliari.lastWorkingDay(YearMonth.of(2026, 10)))
    }

    @Test
    fun `giorni lavorativi del mese`() {
        // Dicembre 2026: 23 giorni feriali, meno 8 (Immacolata, martedì) e 25 (Natale, venerdì).
        assertEquals(21, calendar.workingDays(YearMonth.of(2026, 12)))
        // Aprile 2026: 22 feriali, meno Pasquetta (6). Il 25 aprile è sabato.
        assertEquals(21, calendar.workingDays(YearMonth.of(2026, 4)))
    }

    @Test
    fun `patrono letto dalle impostazioni`() {
        assertEquals(MonthDay.of(6, 29), ItalianCalendar.parsePatronDay("06-29"))
        assertNull(ItalianCalendar.parsePatronDay("29/06"))
        assertNull(ItalianCalendar.parsePatronDay("02-30"))
        assertNull(ItalianCalendar.parsePatronDay(null))
    }

    @Test
    fun `periodo di stipendio e correzione manuale del giorno di paga`() {
        val paydays = Paydays(calendar, mapOf(YearMonth.of(2027, 1) to LocalDate.of(2027, 1, 27)))
        assertEquals(LocalDate.of(2027, 1, 27), paydays.payday(YearMonth.of(2027, 1)))

        val december = paydays.period(YearMonth.of(2026, 12))
        assertEquals(LocalDate.of(2026, 12, 31), december.start)
        assertEquals(LocalDate.of(2027, 1, 26), december.endInclusive)
        assertEquals(27, december.days)

        // Il 17 dicembre si vive ancora con lo stipendio di novembre (pagato il 30/11).
        val current = paydays.periodContaining(LocalDate.of(2026, 12, 17))
        assertEquals(YearMonth.of(2026, 11), current.month)
        assertEquals(LocalDate.of(2026, 11, 30), current.start)
        assertEquals(LocalDate.of(2026, 12, 30), current.endInclusive)
        assertEquals(14, current.daysLeft(LocalDate.of(2026, 12, 17)))
        assertEquals(YearMonth.of(2026, 12), paydays.periodContaining(LocalDate.of(2026, 12, 31)).month)
    }

    @Test
    fun `conti alla rovescia in italiano`() {
        val today = LocalDate.of(2026, 12, 17)
        assertEquals("OGGI", Countdown.label(today, today))
        assertEquals("domani", Countdown.label(today, today.plusDays(1)))
        assertEquals("tra 2 giorni", Countdown.label(today, today.plusDays(2)))
        assertEquals("scaduto ieri", Countdown.label(today, today.minusDays(1)))
        assertEquals("scaduto da 5 giorni", Countdown.label(today, today.minusDays(5)))
    }
}
