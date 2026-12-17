package it.alessiobassetto.expenses.engine.ledger

import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.Pot

/** La "forma" di un movimento: ciò che serve per decidere se è coerente. */
data class MovementShape(
    val kind: MovementKind,
    val amountCents: Long,
    val fromPot: Pot?,
    val toPot: Pot?,
    val hasCategory: Boolean = false,
    val isAvoidable: Boolean = false,
    val incomeType: IncomeType? = null,
    val hasSalaryMonth: Boolean = false,
    val hasExternalLoan: Boolean = false,
    val loanPaymentType: LoanPaymentType? = null,
    val hasInternalLoan: Boolean = false,
    val hasScheduledPayment: Boolean = false,
)

enum class MovementRuleViolation(val message: String) {
    AMOUNT_NOT_POSITIVE("L'importo deve essere maggiore di zero"),
    EXPENSE_MUST_LEAVE_AVAILABLE("Una spesa esce sempre dal saldo Disponibile"),
    EXPENSE_NEEDS_CATEGORY("Una spesa richiede una categoria"),
    INCOME_MUST_ENTER_AVAILABLE("Un'entrata va sempre nel saldo Disponibile"),
    INCOME_NEEDS_TYPE("Un'entrata richiede il tipo (stipendio, bonus...)"),
    SALARY_NEEDS_MONTH("Lo stipendio richiede il mese di competenza"),
    SALARY_MONTH_ONLY_FOR_SALARY("Il mese di competenza vale solo per le entrate e per la quota fissa di risparmio"),
    TRANSFER_NEEDS_TWO_DIFFERENT_POTS("Un trasferimento richiede origine e destinazione diverse"),
    ADJUSTMENT_NEEDS_ONE_POT("Una rettifica riguarda un solo salvadanaio"),
    CATEGORY_ONLY_FOR_EXPENSES("Solo le spese hanno una categoria"),
    INCOME_TYPE_ONLY_FOR_INCOME("Solo le entrate hanno un tipo di entrata"),
    AVOIDABLE_ONLY_FOR_EXPENSES("Solo una spesa può essere segnata come evitabile"),
    LOAN_PAYMENT_ONLY_FOR_EXPENSES("Il pagamento di un finanziamento è una spesa"),
    LOAN_PAYMENT_TYPE_MISMATCH("Rata o versamento extra vanno indicati insieme al finanziamento"),
    INTERNAL_LOAN_ONLY_FOR_TRANSFERS("Un prestito interno si muove solo con trasferimenti"),
    SCHEDULED_ONLY_FOR_EXPENSES("Solo una spesa può pagare un abbonamento o una scadenza"),
}

object MovementRules {

    fun validate(m: MovementShape): List<MovementRuleViolation> {
        val v = mutableListOf<MovementRuleViolation>()
        if (m.amountCents <= 0) v += MovementRuleViolation.AMOUNT_NOT_POSITIVE

        when (m.kind) {
            MovementKind.EXPENSE -> {
                if (m.fromPot != Pot.AVAILABLE || m.toPot != null) v += MovementRuleViolation.EXPENSE_MUST_LEAVE_AVAILABLE
                if (!m.hasCategory) v += MovementRuleViolation.EXPENSE_NEEDS_CATEGORY
            }
            MovementKind.INCOME -> {
                if (m.toPot != Pot.AVAILABLE || m.fromPot != null) v += MovementRuleViolation.INCOME_MUST_ENTER_AVAILABLE
                if (m.incomeType == null) v += MovementRuleViolation.INCOME_NEEDS_TYPE
                if (m.incomeType == IncomeType.SALARY && !m.hasSalaryMonth) v += MovementRuleViolation.SALARY_NEEDS_MONTH
            }
            MovementKind.TRANSFER -> {
                if (m.fromPot == null || m.toPot == null || m.fromPot == m.toPot) {
                    v += MovementRuleViolation.TRANSFER_NEEDS_TWO_DIFFERENT_POTS
                }
            }
            MovementKind.ADJUSTMENT -> {
                if ((m.fromPot == null) == (m.toPot == null)) v += MovementRuleViolation.ADJUSTMENT_NEEDS_ONE_POT
            }
        }

        val isExpense = m.kind == MovementKind.EXPENSE
        if (!isExpense && m.hasCategory) v += MovementRuleViolation.CATEGORY_ONLY_FOR_EXPENSES
        if (!isExpense && m.isAvoidable) v += MovementRuleViolation.AVOIDABLE_ONLY_FOR_EXPENSES
        if (!isExpense && m.hasScheduledPayment) v += MovementRuleViolation.SCHEDULED_ONLY_FOR_EXPENSES
        if (m.kind != MovementKind.INCOME && m.incomeType != null) v += MovementRuleViolation.INCOME_TYPE_ONLY_FOR_INCOME
        if (m.hasSalaryMonth && m.kind != MovementKind.INCOME && !isFixedSavings(m)) {
            v += MovementRuleViolation.SALARY_MONTH_ONLY_FOR_SALARY
        }

        if (m.hasExternalLoan || m.loanPaymentType != null) {
            if (!isExpense) v += MovementRuleViolation.LOAN_PAYMENT_ONLY_FOR_EXPENSES
            if (m.hasExternalLoan != (m.loanPaymentType != null)) v += MovementRuleViolation.LOAN_PAYMENT_TYPE_MISMATCH
        }
        if (m.hasInternalLoan && m.kind != MovementKind.TRANSFER) v += MovementRuleViolation.INTERNAL_LOAN_ONLY_FOR_TRANSFERS

        return v
    }

    /**
     * Quota fissa di risparmio: trasferimento Disponibile → Fondo marcato con il mese di stipendio.
     * Non è un prestito interno né un suo reintegro.
     */
    fun isFixedSavings(m: MovementShape): Boolean =
        m.kind == MovementKind.TRANSFER && m.fromPot == Pot.AVAILABLE && m.toPot == Pot.SAVINGS &&
            m.hasSalaryMonth && !m.hasInternalLoan
}

class InvalidMovementException(val violations: List<MovementRuleViolation>) :
    IllegalArgumentException(violations.joinToString("; ") { it.message })
