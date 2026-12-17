package it.alessiobassetto.expenses.engine.alerts

import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.RecurrenceRule
import it.alessiobassetto.expenses.engine.schedule.ResolvedOccurrence
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertEngineTest {

    private val today = LocalDate.of(2026, 12, 17)
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)

    private fun planned(id: Long, name: String, cents: Long, date: LocalDate, leadDays: Int? = null, resolved: List<ResolvedOccurrence> = emptyList()) =
        ScheduledSource(id, ScheduledKind.PLANNED, name, Money(cents), false, 8, RecurrenceRule(date), leadDays, resolved)

    private fun monthly(id: Long, name: String, cents: Long, start: LocalDate, leadDays: Int? = null, resolved: List<ResolvedOccurrence> = emptyList()) =
        ScheduledSource(id, ScheduledKind.SUBSCRIPTION, name, Money(cents), false, 5, RecurrenceRule(start, PeriodUnit.MONTH), leadDays, resolved)

    private val carLoan = LoanSource(
        id = 1, name = "Auto", installment = Money(25_000), categoryId = 7,
        rule = RecurrenceRule(d(1, 15, 2025), PeriodUnit.MONTH, anchorDay = 15, maxOccurrences = 60),
        paidBeforeTracking = 23, resolved = emptyList(),
    )

    private val sources = AlertSources(
        scheduled = listOf(
            // Pagato a novembre, prossimo addebito il 31/12: fuori dal preavviso di 7 giorni.
            monthly(10, "Streaming", 1_299, d(10, 31), resolved = listOf(
                ResolvedOccurrence(d(10, 31), OccurrenceStatus.PAID, paidAmount = Money(1_299)),
                ResolvedOccurrence(d(11, 30), OccurrenceStatus.PAID, paidAmount = Money(1_299)),
            )),
            monthly(11, "Palestra", 3_000, d(12, 10)),
            planned(12, "Assicurazione auto", 40_000, d(12, 19)),
            planned(13, "Regalo", 5_000, d(12, 17)),
            planned(14, "Tagliando", 18_000, d(12, 23)),
            planned(15, "Bollo", 20_000, d(12, 28)),
            planned(16, "Affitto", 60_000, d(12, 1), resolved = listOf(ResolvedOccurrence(d(12, 1), OccurrenceStatus.POSTPONED, postponedTo = d(12, 20)))),
        ),
        loans = listOf(carLoan),
        internalLoans = listOf(
            InternalLoanSource(20, "Dentista", Money(5_000), d(12, 20)),
            InternalLoanSource(21, "Multa", Money(3_000), d(2, 1, 2027)),
            InternalLoanSource(22, "", Money(4_000), null),
        ),
        salaries = listOf(
            SalarySource(YearMonth.of(2026, 11), d(11, 30), recorded = false),
            SalarySource(YearMonth.of(2026, 12), d(12, 31), recorded = false),
        ),
    )

    @Test
    fun `avvisi scaduti, di oggi ed entro il preavviso, nell'ordine giusto`() {
        val alerts = AlertEngine.alerts(today, defaultLeadDays = 7, sources = sources)
        assertEquals(
            listOf(
                "Inserisci lo stipendio di novembre 2026" to Urgency.RED,
                "Palestra" to Urgency.RED,
                "Rata Auto" to Urgency.RED,
                "Regalo" to Urgency.RED,
                "Assicurazione auto" to Urgency.STRONG_AMBER,
                "Affitto" to Urgency.STRONG_AMBER,
                "Reintegro al Fondo: Dentista" to Urgency.STRONG_AMBER,
                "Tagliando" to Urgency.AMBER,
            ),
            alerts.map { it.title to it.urgency },
        )
        val byTitle = alerts.associateBy { it.title }
        assertEquals("scaduto da 7 giorni", byTitle.getValue("Palestra").countdown)
        assertEquals("OGGI", byTitle.getValue("Regalo").countdown)
        assertEquals("tra 2 giorni", byTitle.getValue("Assicurazione auto").countdown)
        val rent = byTitle.getValue("Affitto")
        assertTrue(rent.isPostponed)
        assertEquals(d(12, 1), rent.dueDate, "La chiave resta la data originale")
        assertEquals(d(12, 15), byTitle.getValue("Rata Auto").dueDate, "Rata numero 24: le prime 23 erano già pagate")
        assertEquals(202611L, byTitle.getValue("Inserisci lo stipendio di novembre 2026").sourceId)
    }

    @Test
    fun `preavviso personalizzato sulla singola scadenza`() {
        val withLongLead = sources.copy(scheduled = listOf(monthly(10, "Streaming", 1_299, d(10, 31), leadDays = 14,
            resolved = listOf(ResolvedOccurrence(d(10, 31), OccurrenceStatus.PAID), ResolvedOccurrence(d(11, 30), OccurrenceStatus.PAID)))))
        val streaming = AlertEngine.alerts(today, 7, withLongLead).single { it.title == "Streaming" }
        assertEquals(14, streaming.daysUntil)
        assertEquals(Urgency.AMBER, streaming.urgency)

        val noLead = sources.copy(scheduled = listOf(planned(30, "Visita", 8_000, d(12, 18), leadDays = 0)), loans = emptyList(), internalLoans = emptyList(), salaries = emptyList())
        assertTrue(AlertEngine.alerts(today, 7, noLead).isEmpty(), "Con preavviso 0 l'avviso compare solo il giorno stesso")
    }

    @Test
    fun `soldi già prenotati e copertura del saldo`() {
        // Entro 7 giorni (fino al 24/12): palestra scaduta 30 + rata scaduta 250 + regalo 50 + assicurazione 400 + affitto 600 + tagliando 180.
        val booked7 = Money(3_000 + 25_000 + 5_000 + 40_000 + 60_000 + 18_000)
        // Entro 30 giorni (fino al 16/01): in più streaming 31/12, bollo 28/12, palestra 10/01, rata 15/01.
        val booked30 = booked7 + Money(1_299 + 20_000 + 3_000 + 25_000)

        val ok = AlertEngine.coverage(today, Money(500_000), sources)
        assertEquals(booked7, ok.booked7)
        assertEquals(booked30, ok.booked30)
        assertEquals(CoverageStatus.OK, ok.status)

        val short30 = AlertEngine.coverage(today, booked7 + Money(1), sources)
        assertEquals(CoverageStatus.SHORT_WITHIN_30_DAYS, short30.status)
        assertEquals(booked30 - booked7 - Money(1), short30.shortfall30)

        val short7 = AlertEngine.coverage(today, Money(10_000), sources)
        assertEquals(CoverageStatus.SHORT_WITHIN_7_DAYS, short7.status)
        assertEquals(booked7 - Money(10_000), short7.shortfall7)
        assertTrue(AlertEngine.commitments(sources, today.plusDays(30)).none { it.kind == AlertKind.INTERNAL_LOAN_REPAYMENT })

        // Saldo negativo: manca tutto il prenotato, non di più (il rosso del saldo lo mostra il budget).
        val overdraft = AlertEngine.coverage(today, Money(-1_250), sources)
        assertEquals(CoverageStatus.SHORT_WITHIN_7_DAYS, overdraft.status)
        assertEquals(booked7, overdraft.shortfall7)
    }

    @Test
    fun `saldo negativo senza niente di prenotato non è uno scoperto`() {
        val empty = AlertEngine.coverage(today, Money(-1_250), AlertSources())
        assertEquals(CoverageStatus.OK, empty.status)
        assertEquals(Money.ZERO, empty.shortfall7)
        assertEquals(Money.ZERO, empty.shortfall30)
    }

    @Test
    fun `previsione del mese corrente e del successivo`() {
        val forecast = AlertEngine.forecast(today, sources)
        val december = forecast[0]
        // Pagato a dicembre: nulla (lo streaming di novembre era il 30/11).
        assertEquals(Money.ZERO, december.paid)
        // Da pagare entro il 31/12: palestra, rata, regalo, assicurazione, affitto, tagliando, bollo, streaming.
        assertEquals(Money(3_000 + 25_000 + 5_000 + 40_000 + 60_000 + 18_000 + 20_000 + 1_299), december.open)
        // Gennaio: palestra 10/01, rata 15/01, streaming 31/01.
        assertEquals(Money(3_000 + 25_000 + 1_299), forecast[1].open)
    }

    @Test
    fun `finanziamento con tutte le rate pagate non genera avvisi`() {
        val paidOff = carLoan.copy(paidBeforeTracking = 60)
        assertTrue(AlertEngine.alerts(today, 30, AlertSources(loans = listOf(paidOff))).isEmpty())
    }
}
