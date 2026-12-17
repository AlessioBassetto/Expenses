package it.alessiobassetto.expenses.engine.alerts

import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.money.sumOfMoney
import it.alessiobassetto.expenses.engine.schedule.Occurrences
import it.alessiobassetto.expenses.engine.schedule.RecurrenceRule
import it.alessiobassetto.expenses.engine.schedule.ResolvedOccurrence
import it.alessiobassetto.expenses.engine.text.Countdown
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

// ---------- Sorgenti ----------

/** Abbonamento o scadenza personalizzata attiva. */
data class ScheduledSource(
    val id: Long,
    val kind: ScheduledKind,
    val name: String,
    val amount: Money,
    val isEstimate: Boolean,
    val categoryId: Long,
    val rule: RecurrenceRule,
    /** Preavviso di questa scadenza; null = preavviso predefinito. */
    val leadDays: Int?,
    val resolved: List<ResolvedOccurrence>,
)

/** Finanziamento attivo: le rate sono ricorrenze mensili, le prime [paidBeforeTracking] già pagate. */
data class LoanSource(
    val id: Long,
    val name: String,
    val installment: Money,
    val categoryId: Long,
    val rule: RecurrenceRule,
    val paidBeforeTracking: Int,
    val resolved: List<ResolvedOccurrence>,
)

/** Prestito interno ancora aperto, con eventuale data entro cui reintegrarlo. */
data class InternalLoanSource(val id: Long, val reason: String, val remaining: Money, val targetDate: LocalDate?)

/** Stipendio di un mese: giorno di paga e se è già stato inserito. */
data class SalarySource(val month: YearMonth, val payday: LocalDate, val recorded: Boolean)

data class AlertSources(
    val scheduled: List<ScheduledSource> = emptyList(),
    val loans: List<LoanSource> = emptyList(),
    val internalLoans: List<InternalLoanSource> = emptyList(),
    val salaries: List<SalarySource> = emptyList(),
)

// ---------- Risultati ----------

enum class AlertKind { SUBSCRIPTION, PLANNED_PAYMENT, LOAN_INSTALLMENT, INTERNAL_LOAN_REPAYMENT, SALARY }

/** Urgenza, dalla più alta: rosso (scaduto o oggi), ambra intenso (entro 3 giorni), ambra (entro il preavviso). */
enum class Urgency { RED, STRONG_AMBER, AMBER }

data class Alert(
    val kind: AlertKind,
    /** Id della scadenza, del finanziamento o del prestito interno; per lo stipendio yyyymm. */
    val sourceId: Long,
    val title: String,
    /** Null per lo stipendio, che è un'entrata da inserire. */
    val amount: Money?,
    val isEstimate: Boolean,
    /** Data originale: identifica la ricorrenza per "Segna come pagato", "Posticipa", "Salta". */
    val dueDate: LocalDate,
    /** Data a cui la ricorrenza vale ora (diversa se posticipata). */
    val effectiveDate: LocalDate,
    val daysUntil: Long,
    val urgency: Urgency,
    val categoryId: Long? = null,
) {
    val isOverdue: Boolean get() = daysUntil < 0
    val isPostponed: Boolean get() = effectiveDate != dueDate
    val countdown: String get() = Countdown.label(daysUntil)
}

/** Un pagamento verso terzi ancora da fare: è "già prenotato" sul saldo. */
data class Commitment(
    val kind: AlertKind,
    val sourceId: Long,
    val title: String,
    val amount: Money,
    val isEstimate: Boolean,
    val dueDate: LocalDate,
    val effectiveDate: LocalDate,
    val categoryId: Long?,
)

enum class CoverageStatus { OK, SHORT_WITHIN_30_DAYS, SHORT_WITHIN_7_DAYS }

/**
 * "Soldi già prenotati" nei prossimi 7 e 30 giorni (scaduti compresi) e copertura con il saldo disponibile.
 * Lo scoperto è la parte delle uscite prenotate che il saldo non copre: con un saldo negativo e niente
 * di prenotato non manca nulla qui (il saldo negativo lo segnala già il budget).
 */
data class Coverage(val available: Money, val booked7: Money, val booked30: Money, val status: CoverageStatus) {
    val shortfall7: Money get() = uncovered(booked7, available)
    val shortfall30: Money get() = uncovered(booked30, available)

    companion object {
        fun uncovered(booked: Money, available: Money): Money {
            val usable = if (available.isPositive) available else Money.ZERO
            return if (booked > usable) booked - usable else Money.ZERO
        }
    }
}

/** Uscite programmate di un mese: quelle già pagate e quelle ancora da pagare. */
data class MonthForecast(val month: YearMonth, val paid: Money, val open: Money) {
    val total: Money get() = paid + open
}

/** Motore unificato degli avvisi: abbonamenti, scadenze, rate, reintegri del Fondo, stipendio. */
object AlertEngine {

    const val STRONG_AMBER_DAYS = 3

    /**
     * Avvisi da mostrare oggi: tutto ciò che è scaduto e non confermato, più ciò che scade entro
     * il preavviso (della singola scadenza o [defaultLeadDays]). In ordine di urgenza e data.
     */
    fun alerts(today: LocalDate, defaultLeadDays: Int, sources: AlertSources): List<Alert> {
        val result = mutableListOf<Alert>()

        sources.scheduled.forEach { s ->
            val until = today.plusDays((s.leadDays ?: defaultLeadDays).toLong())
            Occurrences.open(s.rule, s.resolved, until).forEach { o ->
                result += alert(
                    today, kindOf(s.kind), s.id, s.name, s.amount, s.isEstimate, o.dueDate, o.effectiveDate, s.categoryId,
                )
            }
        }
        sources.loans.forEach { l ->
            val until = today.plusDays(defaultLeadDays.toLong())
            loanOpen(l, until).forEach { o ->
                result += alert(
                    today, AlertKind.LOAN_INSTALLMENT, l.id, "Rata ${l.name}", l.installment, false,
                    o.dueDate, o.effectiveDate, l.categoryId,
                )
            }
        }
        sources.internalLoans.forEach { loan ->
            val target = loan.targetDate ?: return@forEach
            if (!loan.remaining.isPositive || target > today.plusDays(defaultLeadDays.toLong())) return@forEach
            val title = if (loan.reason.isBlank()) "Reintegro al Fondo" else "Reintegro al Fondo: ${loan.reason}"
            result += alert(today, AlertKind.INTERNAL_LOAN_REPAYMENT, loan.id, title, loan.remaining, false, target, target, null)
        }
        sources.salaries.filter { !it.recorded && it.payday <= today }.forEach { s ->
            val sourceId = s.month.year * 100L + s.month.monthValue
            result += alert(today, AlertKind.SALARY, sourceId, "Inserisci lo stipendio di ${monthName(s.month)}", null, false, s.payday, s.payday, null)
        }

        return result.sortedWith(compareBy({ it.urgency }, { it.effectiveDate }, { it.kind }, { it.title }))
    }

    fun urgency(daysUntil: Long): Urgency = when {
        daysUntil <= 0 -> Urgency.RED
        daysUntil <= STRONG_AMBER_DAYS -> Urgency.STRONG_AMBER
        else -> Urgency.AMBER
    }

    /** Pagamenti verso terzi ancora da fare con data effettiva fino a [until], scaduti compresi. I reintegri al Fondo no: sono soldi tuoi. */
    fun commitments(sources: AlertSources, until: LocalDate): List<Commitment> {
        val scheduled = sources.scheduled.flatMap { s ->
            Occurrences.open(s.rule, s.resolved, until).map { o ->
                Commitment(kindOf(s.kind), s.id, s.name, s.amount, s.isEstimate, o.dueDate, o.effectiveDate, s.categoryId)
            }
        }
        val loans = sources.loans.flatMap { l ->
            loanOpen(l, until).map { o ->
                Commitment(AlertKind.LOAN_INSTALLMENT, l.id, "Rata ${l.name}", l.installment, false, o.dueDate, o.effectiveDate, l.categoryId)
            }
        }
        return (scheduled + loans).sortedWith(compareBy({ it.effectiveDate }, { it.title }))
    }

    fun coverage(today: LocalDate, available: Money, sources: AlertSources): Coverage {
        val within30 = commitments(sources, today.plusDays(30))
        val booked7 = within30.filter { it.effectiveDate <= today.plusDays(7) }.sumOfMoney { it.amount }
        val booked30 = within30.sumOfMoney { it.amount }
        val status = when {
            Coverage.uncovered(booked7, available).isPositive -> CoverageStatus.SHORT_WITHIN_7_DAYS
            Coverage.uncovered(booked30, available).isPositive -> CoverageStatus.SHORT_WITHIN_30_DAYS
            else -> CoverageStatus.OK
        }
        return Coverage(available, booked7, booked30, status)
    }

    /**
     * Previsione delle uscite programmate per il mese di [today] e il successivo. Nel mese corrente
     * contano anche le ricorrenze già pagate e quelle scadute non ancora pagate.
     */
    fun forecast(today: LocalDate, sources: AlertSources): List<MonthForecast> {
        val current = YearMonth.from(today)
        val next = current.plusMonths(1)
        val open = commitments(sources, next.atEndOfMonth())
        val paidThisMonth = (sources.scheduled.flatMap { it.resolved } + sources.loans.flatMap { it.resolved })
            .filter { it.status == OccurrenceStatus.PAID && YearMonth.from(it.dueDate) == current }
            .sumOfMoney { it.paidAmount ?: Money.ZERO }
        return listOf(
            MonthForecast(current, paidThisMonth, open.filter { it.effectiveDate <= current.atEndOfMonth() }.sumOfMoney { it.amount }),
            MonthForecast(next, Money.ZERO, open.filter { YearMonth.from(it.effectiveDate) == next }.sumOfMoney { it.amount }),
        )
    }

    fun monthName(month: YearMonth): String =
        "${month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.ITALIAN)} ${month.year}"

    private fun loanOpen(loan: LoanSource, until: LocalDate) =
        if (loan.paidBeforeTracking >= (loan.rule.maxOccurrences ?: Int.MAX_VALUE)) {
            emptyList()
        } else {
            Occurrences.open(loan.rule, loan.resolved, until, openFrom = loan.rule.occurrence(loan.paidBeforeTracking))
        }

    private fun kindOf(kind: ScheduledKind) = when (kind) {
        ScheduledKind.SUBSCRIPTION -> AlertKind.SUBSCRIPTION
        ScheduledKind.PLANNED -> AlertKind.PLANNED_PAYMENT
    }

    private fun alert(
        today: LocalDate,
        kind: AlertKind,
        sourceId: Long,
        title: String,
        amount: Money?,
        isEstimate: Boolean,
        dueDate: LocalDate,
        effectiveDate: LocalDate,
        categoryId: Long?,
    ): Alert {
        val days = Countdown.days(today, effectiveDate)
        return Alert(kind, sourceId, title, amount, isEstimate, dueDate, effectiveDate, days, urgency(days), categoryId)
    }
}
