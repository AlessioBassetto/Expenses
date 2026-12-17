package it.alessiobassetto.expenses.engine.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.MonthDay
import java.time.YearMonth

/**
 * Calendario lavorativo italiano: lunedì–venerdì, escluse le festività nazionali
 * (fisse, Pasqua e Pasquetta) e, se impostato, il santo patrono del comune.
 */
class ItalianCalendar(val patronDay: MonthDay? = null) {

    /** Nome della festività, o null se il giorno non è festivo. */
    fun holidayName(date: LocalDate): String? {
        val monthDay = MonthDay.from(date)
        FIXED_HOLIDAYS[monthDay]?.let { name ->
            if (monthDay != SAINT_FRANCIS || date.year >= SAINT_FRANCIS_FROM_YEAR) return name
        }
        val easter = easterSunday(date.year)
        if (date == easter) return "Pasqua"
        if (date == easter.plusDays(1)) return "Lunedì dell'Angelo"
        if (patronDay != null && monthDay == patronDay) return "Santo patrono"
        return null
    }

    fun isHoliday(date: LocalDate): Boolean = holidayName(date) != null

    fun isWorkingDay(date: LocalDate): Boolean = date.dayOfWeek !in WEEKEND && !isHoliday(date)

    /** Ultimo giorno lavorativo del mese: il giorno di paga standard. */
    fun lastWorkingDay(month: YearMonth): LocalDate {
        var day = month.atEndOfMonth()
        while (!isWorkingDay(day)) day = day.minusDays(1)
        return day
    }

    /** Giorni lavorativi del mese: base per i "giorni di stipendio bruciati". */
    fun workingDays(month: YearMonth): Int = (1..month.lengthOfMonth()).count { isWorkingDay(month.atDay(it)) }

    companion object {
        private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        /** San Francesco d'Assisi, di nuovo festa nazionale dal 2026 (legge 151/2025). */
        val SAINT_FRANCIS: MonthDay = MonthDay.of(10, 4)
        const val SAINT_FRANCIS_FROM_YEAR = 2026

        private val FIXED_HOLIDAYS: Map<MonthDay, String> = mapOf(
            MonthDay.of(1, 1) to "Capodanno",
            MonthDay.of(1, 6) to "Epifania",
            MonthDay.of(4, 25) to "Festa della Liberazione",
            MonthDay.of(5, 1) to "Festa del Lavoro",
            MonthDay.of(6, 2) to "Festa della Repubblica",
            MonthDay.of(8, 15) to "Ferragosto",
            SAINT_FRANCIS to "San Francesco d'Assisi",
            MonthDay.of(11, 1) to "Ognissanti",
            MonthDay.of(12, 8) to "Immacolata Concezione",
            MonthDay.of(12, 25) to "Natale",
            MonthDay.of(12, 26) to "Santo Stefano",
        )

        /** Domenica di Pasqua nel calendario gregoriano (algoritmo di Meeus/Jones/Butcher). */
        fun easterSunday(year: Int): LocalDate {
            val a = year % 19
            val b = year / 100
            val c = year % 100
            val d = b / 4
            val e = b % 4
            val f = (b + 8) / 25
            val g = (b - f + 1) / 3
            val h = (19 * a + b - d - g + 15) % 30
            val i = c / 4
            val k = c % 4
            val l = (32 + 2 * e + 2 * i - h - k) % 7
            val m = (a + 11 * h + 22 * l) / 451
            val month = (h + l - 7 * m + 114) / 31
            val day = (h + l - 7 * m + 114) % 31 + 1
            return LocalDate.of(year, month, day)
        }

        /** Patrono nel formato salvato nelle impostazioni ("MM-GG", es. "06-29"); null se assente o non valido. */
        fun parsePatronDay(value: String?): MonthDay? {
            val match = value?.trim()?.let { PATRON_FORMAT.matchEntire(it) } ?: return null
            val (month, day) = match.destructured
            return runCatching { MonthDay.of(month.toInt(), day.toInt()) }.getOrNull()
        }

        private val PATRON_FORMAT = Regex("(\\d{2})-(\\d{2})")
    }
}
