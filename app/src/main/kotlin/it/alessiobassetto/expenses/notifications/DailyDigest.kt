package it.alessiobassetto.expenses.notifications

import it.alessiobassetto.expenses.engine.alerts.Alert
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.text.Countdown

/**
 * Quali avvisi meritano la notifica di oggi. Si notifica nei giorni chiave, non ogni giorno:
 * il giorno del preavviso, 3 giorni prima, il giorno prima, il giorno stesso e il giorno dopo
 * (se non è ancora segnato come pagato). Il resto si vede nel Centro Avvisi.
 */
object DailyDigest {

    private val SALARY_DAYS = setOf(0L, -1L, -3L, -7L)

    fun deadlines(alerts: List<Alert>, leadDays: (Alert) -> Int): List<Alert> =
        alerts.filter { it.kind != AlertKind.SALARY }.filter { a ->
            val d = a.daysUntil
            d == leadDays(a).toLong() || d == 3L || d == 1L || d == 0L || d == -1L
        }

    /** Lo stipendio da inserire: il giorno di paga e qualche promemoria dopo, se non è ancora registrato. */
    fun salary(alerts: List<Alert>): Alert? = alerts.firstOrNull { it.kind == AlertKind.SALARY && it.daysUntil in SALARY_DAYS }

    fun line(a: Alert): String {
        val amount = a.amount?.let { (if (a.isEstimate) " · ~" else " · ") + ItalianFormat.money(it) }.orEmpty()
        return "${Countdown.label(a.daysUntil)} · ${a.title}$amount"
    }

    /** Corpo per una sola scadenza: il titolo dice già cosa e quando, qui importo e data. */
    fun detail(a: Alert): String {
        val amount = a.amount?.let { (if (a.isEstimate) "~" else "") + ItalianFormat.money(it) + " · " }.orEmpty()
        return amount + "scadenza " + ItalianFormat.date(a.effectiveDate)
    }

    fun title(selected: List<Alert>): String {
        val today = selected.count { it.daysUntil == 0L }
        val overdue = selected.count { it.daysUntil < 0 }
        return when {
            selected.size == 1 -> selected.first().let { "${it.title}: ${Countdown.label(it.daysUntil)}" }
            today > 0 && overdue == 0 && today == selected.size -> "$today scadenze oggi"
            else -> "${selected.size} scadenze da guardare"
        }
    }
}
