package it.alessiobassetto.expenses.notifications

import it.alessiobassetto.expenses.engine.alerts.Alert
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.alerts.Urgency
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DailyDigestTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun alert(days: Long, kind: AlertKind = AlertKind.SUBSCRIPTION, title: String = "Voce $days", estimate: Boolean = false) = Alert(
        kind = kind, sourceId = days + 100, title = title, amount = if (kind == AlertKind.SALARY) null else Money(1_299),
        isEstimate = estimate, dueDate = today.plusDays(days), effectiveDate = today.plusDays(days), daysUntil = days,
        urgency = if (days <= 0) Urgency.RED else if (days <= 3) Urgency.STRONG_AMBER else Urgency.AMBER,
    )

    @Test
    fun `notifica solo nei giorni chiave`() {
        val alerts = (-5L..14L).map { alert(it) }
        val chosen = DailyDigest.deadlines(alerts) { 7 }.map { it.daysUntil }
        assertEquals(listOf(-1L, 0L, 1L, 3L, 7L), chosen)
    }

    @Test
    fun `il preavviso della singola scadenza decide il primo giorno`() {
        val alerts = listOf(alert(14, title = "Bollo"), alert(14, kind = AlertKind.PLANNED_PAYMENT, title = "Regalo"))
        val chosen = DailyDigest.deadlines(alerts) { if (it.title == "Bollo") 14 else 7 }
        assertEquals(listOf("Bollo"), chosen.map { it.title })
    }

    @Test
    fun `lo stipendio ha il suo promemoria e non entra nelle scadenze`() {
        val salary = alert(0, kind = AlertKind.SALARY, title = "Stipendio")
        assertTrue(DailyDigest.deadlines(listOf(salary)) { 7 }.isEmpty())
        assertEquals(salary, DailyDigest.salary(listOf(salary)))
        assertNull(DailyDigest.salary(listOf(alert(-2, kind = AlertKind.SALARY))))
    }

    @Test
    fun `testi in italiano con importo stimato`() {
        assertEquals("OGGI · Luce · ~12,99 €", DailyDigest.line(alert(0, title = "Luce", estimate = true)))
        assertEquals("Luce: domani", DailyDigest.title(listOf(alert(1, title = "Luce"))))
        assertEquals("2 scadenze oggi", DailyDigest.title(listOf(alert(0), alert(0))))
        assertEquals("2 scadenze da guardare", DailyDigest.title(listOf(alert(0), alert(-1))))
        val one = alert(1, title = "Luce", estimate = true)
        assertEquals("~" + ItalianFormat.money(Money(1_299)) + " · scadenza " + ItalianFormat.date(today.plusDays(1)), DailyDigest.detail(one))
    }

    @Test
    fun `promemoria backup il primo del mese se l'ultimo è vecchio`() {
        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val first = LocalDate.of(2027, 1, 1)
        assertTrue(BackgroundWork.backupDue(null, first))
        assertTrue(BackgroundWork.backupDue(now - 40 * day, first))
        assertFalse(BackgroundWork.backupDue(now - 5 * day, first))
        assertFalse(BackgroundWork.backupDue(null, first.plusDays(1)))
    }
}
