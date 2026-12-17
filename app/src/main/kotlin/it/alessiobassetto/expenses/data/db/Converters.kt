package it.alessiobassetto.expenses.data.db

import androidx.room.TypeConverter
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Conversioni verso le colonne SQLite. Gli enum non servono: Room li salva già per nome (TEXT).
 * - LocalDate → giorni dall'epoca (INTEGER): filtri per data e mese veloci e senza fusi orari.
 * - Instant → millisecondi dall'epoca (INTEGER).
 * - YearMonth → yyyymm (INTEGER), es. 202612.
 */
class Converters {
    @TypeConverter
    fun localDateToEpochDay(value: LocalDate?): Long? = value?.toEpochDay()

    @TypeConverter
    fun epochDayToLocalDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)

    @TypeConverter
    fun instantToEpochMilli(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun epochMilliToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun yearMonthToInt(value: YearMonth?): Int? = value?.let { it.year * 100 + it.monthValue }

    @TypeConverter
    fun intToYearMonth(value: Int?): YearMonth? = value?.let { YearMonth.of(it / 100, it % 100) }
}
