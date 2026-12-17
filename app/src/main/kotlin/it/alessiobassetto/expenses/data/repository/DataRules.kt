package it.alessiobassetto.expenses.data.repository

import it.alessiobassetto.expenses.data.db.entity.AppSettingEntity
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.InternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.calendar.ItalianCalendar
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.AmountInput
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money

/**
 * Regole di coerenza delle tabelle diverse dal registro (per i movimenti vale MovementRules).
 * Room non genera vincoli CHECK: le stesse regole le usano i repository prima di scrivere
 * e il validatore dei backup prima di ripristinare.
 */
object DataRules {

    private val COLOR = Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")
    private const val MAX_BPS = 100_000 // 1000 %: oltre è sicuramente un errore di battitura
    private const val MAX_PERIOD_COUNT = 120
    const val MAX_LEAD_DAYS = 90

    fun category(c: CategoryEntity): List<String> = buildList {
        if (c.name.isBlank()) add("Il nome della categoria è vuoto")
        if (!COLOR.matches(c.colorHex)) add("Colore non valido: ${c.colorHex}")
    }

    fun scheduled(s: ScheduledPaymentEntity): List<String> = buildList {
        if (s.name.isBlank()) add("Il nome della scadenza è vuoto")
        if (s.amountCents <= 0) add("L'importo di \"${s.name}\" deve essere maggiore di zero")
        if ((s.periodUnit == null) != (s.periodCount == null)) {
            add("La periodicità di \"${s.name}\" richiede sia l'unità sia il numero (oppure nessuno dei due per una tantum)")
        }
        if (s.periodCount != null && s.periodCount !in 1..MAX_PERIOD_COUNT) {
            add("La periodicità di \"${s.name}\" deve essere tra 1 e $MAX_PERIOD_COUNT")
        }
        if (s.anchorDay !in 1..31) add("Giorno di addebito non valido per \"${s.name}\": ${s.anchorDay}")
        if (s.endDate != null && s.endDate < s.startDate) add("La fine di \"${s.name}\" precede la prima scadenza")
        if (s.leadDays != null && s.leadDays !in 0..MAX_LEAD_DAYS) {
            add("Preavviso non valido per \"${s.name}\": ${s.leadDays} giorni (massimo $MAX_LEAD_DAYS)")
        }
        if (s.kind == ScheduledKind.SUBSCRIPTION && s.isOneOff) add("L'abbonamento \"${s.name}\" deve avere una periodicità")
        if (s.kind != ScheduledKind.SUBSCRIPTION && s.markedToCancel) {
            add("Solo un abbonamento si può segnare \"da disdire\"")
        }
    }

    fun occurrence(o: PaymentOccurrenceEntity): List<String> = buildList {
        val label = "Ricorrenza del ${ItalianFormat.date(o.dueDate)}"
        if ((o.scheduledPaymentId == null) == (o.externalLoanId == null)) {
            add("$label: deve riferirsi a una scadenza oppure a un finanziamento")
        }
        when (o.status) {
            OccurrenceStatus.PAID -> if (o.movementId == null) add("$label: pagata ma senza movimento collegato")
            OccurrenceStatus.SKIPPED -> if (o.movementId != null) add("$label: saltata ma con un movimento collegato")
            OccurrenceStatus.POSTPONED -> {
                if (o.postponedTo == null) add("$label: posticipata senza nuova data")
                if (o.movementId != null) add("$label: posticipata ma con un movimento collegato")
            }
        }
        if (o.postponedTo != null && o.postponedTo <= o.dueDate) add("$label: la nuova data deve essere successiva")
    }

    fun externalLoan(l: ExternalLoanEntity): List<String> = buildList {
        if (l.name.isBlank()) add("Il nome del finanziamento è vuoto")
        if (l.principalCents <= 0) add("L'importo finanziato di \"${l.name}\" deve essere maggiore di zero")
        if (l.installmentCents <= 0) add("La rata di \"${l.name}\" deve essere maggiore di zero")
        if (l.totalInstallments < 1) add("Il numero di rate di \"${l.name}\" deve essere almeno 1")
        if (l.dueDayOfMonth !in 1..31) add("Giorno di scadenza non valido per \"${l.name}\": ${l.dueDayOfMonth}")
        if (l.paidBeforeTracking !in 0..l.totalInstallments) {
            add("Le rate già pagate di \"${l.name}\" devono essere tra 0 e ${l.totalInstallments}")
        }
        if (l.tanBps != null && l.tanBps !in 0..MAX_BPS) add("TAN non valido per \"${l.name}\"")
        if (l.taegBps != null && l.taegBps !in 0..MAX_BPS) add("TAEG non valido per \"${l.name}\"")
        if (l.earlyRepaymentFeeBps !in 0..10_000) add("Penale di estinzione non valida per \"${l.name}\"")
        if ((l.residualOverrideCents == null) != (l.residualOverrideDate == null)) {
            add("Per \"${l.name}\" il debito residuo da estratto conto richiede sia importo sia data")
        }
        if (l.residualOverrideCents != null && l.residualOverrideCents < 0) {
            add("Il debito residuo di \"${l.name}\" non può essere negativo")
        }
    }

    fun internalLoan(l: InternalLoanEntity): List<String> = buildList {
        if (l.principalCents <= 0) add("Il prestito interno #${l.id} deve avere un importo maggiore di zero")
        if (l.closedOn != null && l.closedOn < l.openedOn) add("Il prestito interno #${l.id} risulta chiuso prima di essere aperto")
    }

    fun savingsGoal(g: SavingsGoalEntity): List<String> = buildList {
        if (g.name.isBlank()) add("Il nome dell'obiettivo è vuoto")
        if (g.targetCents <= 0) add("L'obiettivo \"${g.name}\" deve essere maggiore di zero")
        if (g.nonEssentialMonthlyCapCents != null && g.nonEssentialMonthlyCapCents < 0) {
            add("Il tetto spese non essenziali di \"${g.name}\" non può essere negativo")
        }
        if (g.targetDate != null && g.targetDate <= g.startDate) {
            add("La scadenza dell'obiettivo \"${g.name}\" deve essere successiva alla data di inizio")
        }
    }

    fun salaryMonth(s: SalaryMonthEntity): List<String> = buildList {
        listOf(
            s.plannedInternalRepayCents,
            s.plannedExternalExtraCents,
            s.plannedSavingsCents,
        ).forEach { if (it != null && it < 0) add("Il piano di ${s.yearMonth} contiene importi negativi") }
        if (s.fixedSavingsOverrideCents != null && s.fixedSavingsOverrideCents < 0) {
            add("La quota fissa di risparmio di ${s.yearMonth} non può essere negativa")
        }
        if (s.paydayOverride != null && java.time.YearMonth.from(s.paydayOverride) != s.yearMonth) {
            add("Il giorno di paga corretto per ${s.yearMonth} cade in un altro mese")
        }
    }.distinct()

    /** Nome obbligatorio; le impostazioni numeriche note devono avere un valore sensato. */
    fun setting(s: AppSettingEntity): List<String> = buildList {
        if (s.key.isBlank()) add("Impostazione senza nome")
        val range: LongRange? = when (s.key) {
            SettingKeys.FIXED_SAVINGS_MONTHLY_CENTS -> 0L..AmountInput.MAX_CENTS
            SettingKeys.MICRO_EXPENSE_THRESHOLD_CENTS -> 1L..AmountInput.MAX_CENTS
            SettingKeys.ALERTS_DEFAULT_LEAD_DAYS -> 0L..MAX_LEAD_DAYS.toLong()
            SettingKeys.ALERTS_NOTIFY_HOUR -> 0L..23L
            else -> null
        }
        if (range != null && s.value.toLongOrNull()?.let { it in range } != true) {
            add("Valore non valido per l'impostazione ${s.key}: \"${s.value}\"")
        }
        if (s.key == SettingKeys.PATRON_DAY && ItalianCalendar.parsePatronDay(s.value) == null) {
            add("Giorno del patrono non valido: usa MM-GG, per esempio 06-29")
        }
    }

    fun positiveAmount(amount: Money): List<String> =
        if (amount.isPositive) emptyList() else listOf("L'importo deve essere maggiore di zero")
}

/** Dati che violano le regole: nulla è stato scritto. */
class InvalidDataException(val problems: List<String>) : IllegalArgumentException(problems.joinToString("; "))

internal fun requireValid(problems: List<String>) {
    if (problems.isNotEmpty()) throw InvalidDataException(problems)
}
