package it.alessiobassetto.expenses.engine.text

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Testi dei conti alla rovescia, uguali in app, notifiche e widget. */
object Countdown {

    fun days(today: LocalDate, date: LocalDate): Long = ChronoUnit.DAYS.between(today, date)

    fun label(today: LocalDate, date: LocalDate): String = label(days(today, date))

    fun label(daysUntil: Long): String = when {
        daysUntil == 0L -> "OGGI"
        daysUntil == 1L -> "domani"
        daysUntil > 1L -> "tra $daysUntil giorni"
        daysUntil == -1L -> "scaduto ieri"
        else -> "scaduto da ${-daysUntil} giorni"
    }
}
