package it.alessiobassetto.expenses.engine.ledger

import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.InternalLoanStatus
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import it.alessiobassetto.expenses.engine.ledger.MovementRuleViolation as V

class MovementRulesTest {

    private val expense = MovementShape(MovementKind.EXPENSE, 1, Pot.AVAILABLE, null, hasCategory = true)
    private val salary = MovementShape(
        MovementKind.INCOME, 150_000, null, Pot.AVAILABLE,
        incomeType = IncomeType.SALARY, hasSalaryMonth = true,
    )
    private val deposit = MovementShape(MovementKind.TRANSFER, 10_000, Pot.AVAILABLE, Pot.SAVINGS)

    @Test
    fun `una spesa da un centesimo è valida`() {
        assertTrue(MovementRules.validate(expense).isEmpty())
        assertTrue(MovementRules.validate(expense.copy(isAvoidable = true)).isEmpty())
    }

    @Test
    fun `importo zero o negativo rifiutato`() {
        assertEquals(listOf(V.AMOUNT_NOT_POSITIVE), MovementRules.validate(expense.copy(amountCents = 0)))
        assertEquals(listOf(V.AMOUNT_NOT_POSITIVE), MovementRules.validate(expense.copy(amountCents = -5)))
    }

    @Test
    fun `una spesa esce dal Disponibile e ha una categoria`() {
        assertTrue(V.EXPENSE_MUST_LEAVE_AVAILABLE in MovementRules.validate(expense.copy(fromPot = Pot.SAVINGS)))
        assertTrue(V.EXPENSE_MUST_LEAVE_AVAILABLE in MovementRules.validate(expense.copy(toPot = Pot.SAVINGS)))
        assertTrue(V.EXPENSE_NEEDS_CATEGORY in MovementRules.validate(expense.copy(hasCategory = false)))
    }

    @Test
    fun `entrate e stipendio`() {
        assertTrue(MovementRules.validate(salary).isEmpty())
        assertTrue(V.SALARY_NEEDS_MONTH in MovementRules.validate(salary.copy(hasSalaryMonth = false)))
        assertTrue(V.INCOME_NEEDS_TYPE in MovementRules.validate(salary.copy(incomeType = null, hasSalaryMonth = false)))
        val bonus = salary.copy(incomeType = IncomeType.BONUS, hasSalaryMonth = false)
        assertTrue(MovementRules.validate(bonus).isEmpty())
        assertTrue(V.INCOME_MUST_ENTER_AVAILABLE in MovementRules.validate(salary.copy(toPot = Pot.SAVINGS)))
    }

    @Test
    fun `trasferimenti tra salvadanai diversi`() {
        assertTrue(MovementRules.validate(deposit).isEmpty())
        assertTrue(MovementRules.validate(deposit.copy(fromPot = Pot.SAVINGS, toPot = Pot.AVAILABLE, hasInternalLoan = true)).isEmpty())
        assertTrue(V.TRANSFER_NEEDS_TWO_DIFFERENT_POTS in MovementRules.validate(deposit.copy(toPot = Pot.AVAILABLE)))
        assertTrue(V.TRANSFER_NEEDS_TWO_DIFFERENT_POTS in MovementRules.validate(deposit.copy(toPot = null)))
    }

    @Test
    fun `rettifiche su un solo salvadanaio`() {
        val up = MovementShape(MovementKind.ADJUSTMENT, 100, null, Pot.AVAILABLE)
        val down = MovementShape(MovementKind.ADJUSTMENT, 100, Pot.SAVINGS, null)
        assertTrue(MovementRules.validate(up).isEmpty())
        assertTrue(MovementRules.validate(down).isEmpty())
        assertTrue(V.ADJUSTMENT_NEEDS_ONE_POT in MovementRules.validate(up.copy(fromPot = Pot.SAVINGS)))
        assertTrue(V.ADJUSTMENT_NEEDS_ONE_POT in MovementRules.validate(up.copy(toPot = null)))
    }

    @Test
    fun `campi riservati a un solo tipo di movimento`() {
        assertTrue(V.CATEGORY_ONLY_FOR_EXPENSES in MovementRules.validate(deposit.copy(hasCategory = true)))
        assertTrue(V.AVOIDABLE_ONLY_FOR_EXPENSES in MovementRules.validate(salary.copy(isAvoidable = true)))
        assertTrue(V.INCOME_TYPE_ONLY_FOR_INCOME in MovementRules.validate(expense.copy(incomeType = IncomeType.BONUS)))
        assertTrue(V.SALARY_MONTH_ONLY_FOR_SALARY in MovementRules.validate(expense.copy(hasSalaryMonth = true)))
        assertTrue(V.INTERNAL_LOAN_ONLY_FOR_TRANSFERS in MovementRules.validate(expense.copy(hasInternalLoan = true)))
        assertTrue(V.SCHEDULED_ONLY_FOR_EXPENSES in MovementRules.validate(salary.copy(hasScheduledPayment = true)))
        assertTrue(MovementRules.validate(expense.copy(hasScheduledPayment = true)).isEmpty())
    }

    @Test
    fun `quota fissa di risparmio`() {
        val quota = deposit.copy(hasSalaryMonth = true)
        assertTrue(MovementRules.validate(quota).isEmpty())
        assertTrue(MovementRules.isFixedSavings(quota))
        assertTrue(!MovementRules.isFixedSavings(deposit), "Un accantonamento libero non è la quota fissa")
        // Il mese di competenza su un prelievo dal Fondo o su un reintegro non ha senso.
        val withdrawal = MovementShape(MovementKind.TRANSFER, 10_000, Pot.SAVINGS, Pot.AVAILABLE, hasSalaryMonth = true)
        assertTrue(V.SALARY_MONTH_ONLY_FOR_SALARY in MovementRules.validate(withdrawal))
        assertTrue(V.SALARY_MONTH_ONLY_FOR_SALARY in MovementRules.validate(quota.copy(hasInternalLoan = true)))
    }

    @Test
    fun `pagamenti di finanziamenti`() {
        val installment = expense.copy(hasExternalLoan = true, loanPaymentType = LoanPaymentType.INSTALLMENT)
        assertTrue(MovementRules.validate(installment).isEmpty())
        assertTrue(V.LOAN_PAYMENT_TYPE_MISMATCH in MovementRules.validate(expense.copy(hasExternalLoan = true)))
        assertTrue(V.LOAN_PAYMENT_TYPE_MISMATCH in MovementRules.validate(expense.copy(loanPaymentType = LoanPaymentType.EXTRA)))
        assertTrue(V.LOAN_PAYMENT_ONLY_FOR_EXPENSES in MovementRules.validate(deposit.copy(hasExternalLoan = true, loanPaymentType = LoanPaymentType.EXTRA)))
    }

    @Test
    fun `stato dei prestiti interni`() {
        val principal = Money(50_000)
        assertEquals(InternalLoanStatus.OPEN, InternalLoans.status(principal, Money.ZERO))
        assertEquals(InternalLoanStatus.PARTIALLY_REPAID, InternalLoans.status(principal, Money(1)))
        assertEquals(InternalLoanStatus.PARTIALLY_REPAID, InternalLoans.status(principal, Money(49_999)))
        assertEquals(InternalLoanStatus.SETTLED, InternalLoans.status(principal, Money(50_000)))
        assertEquals(Money(49_999), InternalLoans.remaining(principal, Money(1)))
        assertEquals(Money.ZERO, InternalLoans.remaining(principal, Money(60_000)))
    }
}
