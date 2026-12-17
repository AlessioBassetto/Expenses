package it.alessiobassetto.expenses.domain

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.engine.model.PostingMode
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.Occurrences
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Un addebito registrato da solo perché la scadenza era in modalità automatica. */
data class AutoPosted(val title: String, val amount: Money, val date: LocalDate)

/**
 * Registra le ricorrenze in "Addebito automatico" arrivate a scadenza (anche quelle saltate mentre il
 * telefono era spento). Non tocca le date precedenti alla creazione della scadenza: un abbonamento
 * inserito oggi con inizio un anno fa non genera dodici movimenti.
 */
class AutoPostService(
    private val db: AppDatabase,
    private val overview: OverviewService,
    private val occurrences: PaymentOccurrenceRepository,
    private val clock: Clock,
) {

    suspend fun run(today: LocalDate = LocalDate.now(clock)): List<AutoPosted> {
        val sources = overview.alertSources(today)
        val posted = mutableListOf<AutoPosted>()

        val scheduled = db.scheduledPaymentDao().getActive()
            .filter { it.postingMode == PostingMode.AUTO_POST }
            .associateBy { it.id }
        sources.scheduled.filter { it.id in scheduled }.forEach { source ->
            val item = scheduled.getValue(source.id)
            val from = maxOf(source.rule.startDate, localDate(item.createdAt))
            Occurrences.open(source.rule, source.resolved, today, openFrom = from).forEach { occ ->
                val ok = runCatching {
                    occurrences.markPaid(OccurrenceSource.Scheduled(source.id), occ.dueDate, occurredAt = instant(occ.effectiveDate, today))
                }.isSuccess
                if (ok) posted += AutoPosted(source.name, source.amount, occ.effectiveDate)
            }
        }

        val loans = db.externalLoanDao().getActiveWithPayments().map { it.loan }.filter { it.autoPost }.associateBy { it.id }
        sources.loans.filter { it.id in loans }.forEach { source ->
            val loan = loans.getValue(source.id)
            val total = source.rule.maxOccurrences
            if (total != null && source.paidBeforeTracking >= total) return@forEach
            val from = maxOf(source.rule.occurrence(source.paidBeforeTracking), localDate(loan.createdAt))
            Occurrences.open(source.rule, source.resolved, today, openFrom = from).forEach { occ ->
                val ok = runCatching {
                    occurrences.markPaid(OccurrenceSource.Loan(source.id), occ.dueDate, occurredAt = instant(occ.effectiveDate, today))
                }.isSuccess
                if (ok) posted += AutoPosted("Rata ${source.name}", source.installment, occ.effectiveDate)
            }
        }
        return posted
    }

    private fun localDate(instant: Instant): LocalDate = instant.atZone(clock.zone).toLocalDate()

    private fun instant(date: LocalDate, today: LocalDate): Instant =
        if (date == today) Instant.now(clock) else date.atTime(LocalTime.NOON).atZone(clock.zone).toInstant()
}
