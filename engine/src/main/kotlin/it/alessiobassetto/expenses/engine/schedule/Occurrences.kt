package it.alessiobassetto.expenses.engine.schedule

import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.money.Money
import java.math.RoundingMode
import java.time.LocalDate

/** Una ricorrenza già chiusa: pagata, saltata o posticipata. */
data class ResolvedOccurrence(
    val dueDate: LocalDate,
    val status: OccurrenceStatus,
    val postponedTo: LocalDate? = null,
    /** Importo effettivamente pagato (dal movimento collegato), se pagata. */
    val paidAmount: Money? = null,
)

/** Una ricorrenza ancora da pagare. [effectiveDate] è la data posticipata, se c'è. */
data class OpenOccurrence(val dueDate: LocalDate, val effectiveDate: LocalDate) {
    val isPostponed: Boolean get() = effectiveDate != dueDate
}

object Occurrences {

    /**
     * Ricorrenze ancora da pagare con data effettiva fino a [until] compreso, scadute incluse:
     * le date della regola da [openFrom] in poi, tolte quelle pagate o saltate. Quelle posticipate
     * valgono alla nuova data. In ordine di data effettiva.
     */
    fun open(
        rule: RecurrenceRule,
        resolved: Collection<ResolvedOccurrence>,
        until: LocalDate,
        openFrom: LocalDate = rule.startDate,
    ): List<OpenOccurrence> {
        val byDate = resolved.associateBy { it.dueDate }
        // La data posticipata è sempre successiva all'originale: basta guardare le originali fino a [until].
        return rule.datesBetween(openFrom, until).mapNotNull { date ->
            val r = byDate[date]
            when (r?.status) {
                null -> OpenOccurrence(date, date)
                OccurrenceStatus.POSTPONED -> r.postponedTo?.takeIf { it <= until }?.let { OpenOccurrence(date, it) }
                OccurrenceStatus.PAID, OccurrenceStatus.SKIPPED -> null
            }
        }.sortedWith(compareBy({ it.effectiveDate }, { it.dueDate }))
    }

    /**
     * Prima rata ancora da pagare di un finanziamento (in ordine di scadenza originale), saltando
     * le prime [paidBeforeTracking] pagate prima di usare l'app. Null se sono tutte pagate.
     */
    fun firstOpenInstallment(
        rule: RecurrenceRule,
        paidBeforeTracking: Int,
        resolved: Collection<ResolvedOccurrence>,
    ): LocalDate? {
        val closed = resolved.filter { it.status != OccurrenceStatus.POSTPONED }.map { it.dueDate }.toSet()
        val total = rule.maxOccurrences ?: Int.MAX_VALUE
        var index = paidBeforeTracking
        while (index < total) {
            val date = rule.occurrence(index)
            if (date !in closed) return date
            index++
            if (index - paidBeforeTracking > MAX_SCAN) return null
        }
        return null
    }

    private const val MAX_SCAN = 10_000
}

/** Costo annualizzato di un pagamento ricorrente. */
object Annualized {

    /** Quanto costa in un anno: es. 12,99 € al mese = 155,88 € l'anno. Null per una tantum. */
    fun cost(amount: Money, periodUnit: PeriodUnit?, periodCount: Int): Money? = when (periodUnit) {
        null -> null
        PeriodUnit.MONTH -> amount.scaled(12, periodCount.toLong())
        PeriodUnit.YEAR -> amount.scaled(1, periodCount.toLong())
        PeriodUnit.WEEK -> amount.scaled(365, 7L * periodCount)
        PeriodUnit.DAY -> amount.scaled(365, periodCount.toLong())
    }

    /** Quota mensile equivalente del costo annuo. */
    fun monthly(annual: Money): Money = annual.scaled(1, 12, RoundingMode.HALF_UP)
}
