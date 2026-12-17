package it.alessiobassetto.expenses.engine.model

/*
 * Enum del dominio. Nel database e nei backup sono salvati per NOME:
 * si possono riordinare liberamente, ma NON rinominare senza una migrazione.
 */

/** Salvadanaio: il saldo disponibile o il Fondo Risparmio. */
enum class Pot { AVAILABLE, SAVINGS }

enum class MovementKind {
    /** Uscita dal Disponibile, con categoria. */
    EXPENSE,

    /** Entrata nel Disponibile (stipendio, extra, rimborsi). */
    INCOME,

    /** Spostamento tra Disponibile e Fondo: accantonamento, prelievo, prestito interno, reintegro. */
    TRANSFER,

    /** Rettifica di un saldo (saldo iniziale, "Allinea saldo"). */
    ADJUSTMENT,
}

enum class PaymentMethod { CASH, CARD, ACCOUNT }

enum class IncomeType { SALARY, OVERTIME, THIRTEENTH, FOURTEENTH, BONUS, REFUND, OTHER }

enum class LoanPaymentType { INSTALLMENT, EXTRA }

enum class ScheduledKind {
    /** Abbonamento: costo annualizzato e "da disdire". */
    SUBSCRIPTION,

    /** Scadenza personalizzata: assicurazione, bollo, affitto, bollette, regalo, spesa una tantum... */
    PLANNED,
}

enum class PeriodUnit { DAY, WEEK, MONTH, YEAR }

enum class ScheduleStatus { ACTIVE, PAUSED, ENDED }

enum class PostingMode {
    /** Avviso alla scadenza e conferma rapida. */
    REMIND,

    /** Alla scadenza registra il movimento in automatico. */
    AUTO_POST,
}

/** Come si è chiusa una singola ricorrenza di una scadenza o di una rata. */
enum class OccurrenceStatus {
    /** Pagata: collegata al movimento che l'ha pagata. */
    PAID,

    /** Saltata questo giro, senza movimento. */
    SKIPPED,

    /** Spostata a un'altra data; resta da pagare. */
    POSTPONED,
}

enum class LoanStatus { ACTIVE, CLOSED }

enum class AllocationScenario { AGGRESSIVE, BALANCED, MINIMUM }

enum class InternalLoanStatus { OPEN, PARTIALLY_REPAID, SETTLED }

/**
 * Le 8 macro-categorie predefinite. La chiave resta stabile anche se la categoria
 * viene rinominata, così la logica (es. "Fuori casa & Svago" in Dura Realtà) la ritrova.
 */
enum class CategoryKey(
    val defaultName: String,
    val isEssential: Boolean,
    val iconKey: String,
    val colorHex: String,
) {
    HOME("Casa & Utenze", true, "home", "#4FC3F7"),
    GROCERIES("Spesa & Alimentari", true, "cart", "#81C784"),
    OUT_FUN("Fuori casa & Svago", false, "fun", "#FFB74D"),
    TRANSPORT("Trasporti & Auto", true, "car", "#90A4AE"),
    SUBSCRIPTIONS("Abbonamenti & Servizi", false, "repeat", "#BA68C8"),
    HEALTH("Salute & Persona", true, "health", "#F06292"),
    DEBTS("Rate & Debiti", true, "debt", "#E57373"),
    MISC("Imprevisti & Varie", false, "misc", "#A1887F"),
}
