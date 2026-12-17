package it.alessiobassetto.expenses.engine.calendar

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Periodo di stipendio: dal giorno di paga al giorno prima del successivo.
 * Lo stipendio arriva a fine mese e deve bastare fino al prossimo, quindi i valori
 * di budget si calcolano su questo periodo e non sul mese di calendario.
 */
data class SalaryPeriod(val month: YearMonth, val start: LocalDate, val endInclusive: LocalDate) {
    init {
        require(!endInclusive.isBefore(start)) { "Periodo di stipendio vuoto: $start – $endInclusive" }
    }

    val days: Int get() = (ChronoUnit.DAYS.between(start, endInclusive) + 1).toInt()

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)

    /** Giorni che restano da [today] alla fine del periodo, oggi compreso (0 se il periodo è finito). */
    fun daysLeft(today: LocalDate): Int =
        (ChronoUnit.DAYS.between(today, endInclusive) + 1).coerceIn(0, days.toLong()).toInt()
}

/** Giorni di paga: ultimo giorno lavorativo del mese, salvo correzione manuale del singolo mese. */
class Paydays(
    private val calendar: ItalianCalendar,
    private val overrides: Map<YearMonth, LocalDate> = emptyMap(),
) {
    fun payday(month: YearMonth): LocalDate = overrides[month] ?: calendar.lastWorkingDay(month)

    fun period(month: YearMonth): SalaryPeriod =
        SalaryPeriod(month, payday(month), payday(month.plusMonths(1)).minusDays(1))

    /** Il periodo di stipendio in cui cade [date]. */
    fun periodContaining(date: LocalDate): SalaryPeriod {
        val month = YearMonth.from(date)
        return if (date.isBefore(payday(month))) period(month.minusMonths(1)) else period(month)
    }
}
