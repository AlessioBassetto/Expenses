package it.alessiobassetto.expenses.engine.schedule

import it.alessiobassetto.expenses.engine.model.PeriodUnit
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Regola che genera le date di un pagamento: una tantum ([periodUnit] null) oppure ogni
 * [periodCount] giorni, settimane, mesi o anni.
 *
 * La prima ricorrenza è sempre [startDate]; per mesi e anni le successive cadono nel giorno
 * [anchorDay], spostato all'ultimo giorno nei mesi più corti (il 31 diventa 30, o 28 a febbraio).
 */
data class RecurrenceRule(
    val startDate: LocalDate,
    val periodUnit: PeriodUnit? = null,
    val periodCount: Int = 1,
    val anchorDay: Int = startDate.dayOfMonth,
    val endDate: LocalDate? = null,
    /** Numero massimo di ricorrenze (es. le rate di un finanziamento). */
    val maxOccurrences: Int? = null,
) {
    init {
        require(periodCount >= 1) { "Periodicità non valida: $periodCount" }
        require(anchorDay in 1..31) { "Giorno di addebito non valido: $anchorDay" }
        require(maxOccurrences == null || maxOccurrences >= 0) { "Numero di ricorrenze negativo" }
    }

    val isOneOff: Boolean get() = periodUnit == null

    /** Data della ricorrenza numero [index] (0 = la prima), senza considerare fine e limite. */
    fun occurrence(index: Int): LocalDate {
        require(index >= 0) { "Indice negativo" }
        if (index == 0) return startDate
        val steps = index.toLong() * periodCount
        return when (periodUnit) {
            null -> throw IllegalArgumentException("Una scadenza una tantum ha una sola ricorrenza")
            PeriodUnit.DAY -> startDate.plusDays(steps)
            PeriodUnit.WEEK -> startDate.plusWeeks(steps)
            PeriodUnit.MONTH -> YearMonth.from(startDate).plusMonths(steps).atClampedDay(anchorDay)
            PeriodUnit.YEAR -> YearMonth.from(startDate).plusYears(steps).atClampedDay(anchorDay)
        }
    }

    /** Date delle ricorrenze comprese tra [from] e [to], estremi inclusi, in ordine. */
    fun datesBetween(from: LocalDate, to: LocalDate): List<LocalDate> {
        val last = if (endDate != null && endDate < to) endDate else to
        if (last < startDate || last < from) return emptyList()
        val result = mutableListOf<LocalDate>()
        var index = lowerBoundIndex(from)
        while (maxOccurrences == null || index < maxOccurrences) {
            val date = occurrence(index)
            if (date > last) break
            if (date >= from) result += date
            if (isOneOff) break
            index++
        }
        return result
    }

    fun isOccurrence(date: LocalDate): Boolean = indexOf(date) != null

    /** Numero della ricorrenza che cade in [date], o null se in quel giorno non ce n'è. */
    fun indexOf(date: LocalDate): Int? {
        if (date < startDate || (endDate != null && date > endDate)) return null
        var index = lowerBoundIndex(date)
        while (maxOccurrences == null || index < maxOccurrences) {
            val candidate = occurrence(index)
            if (candidate == date) return index
            if (candidate > date || isOneOff) return null
            index++
        }
        return null
    }

    /** Un indice da cui partire senza saltare ricorrenze ≥ [from] (stima per difetto). */
    private fun lowerBoundIndex(from: LocalDate): Int {
        if (periodUnit == null || from <= startDate) return 0
        val elapsed = when (periodUnit) {
            PeriodUnit.DAY -> ChronoUnit.DAYS.between(startDate, from)
            PeriodUnit.WEEK -> ChronoUnit.WEEKS.between(startDate, from)
            PeriodUnit.MONTH -> ChronoUnit.MONTHS.between(YearMonth.from(startDate), YearMonth.from(from))
            PeriodUnit.YEAR -> ChronoUnit.YEARS.between(YearMonth.from(startDate), YearMonth.from(from))
        }
        return (elapsed / periodCount - 1).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun YearMonth.atClampedDay(day: Int): LocalDate = atDay(minOf(day, lengthOfMonth()))
}
