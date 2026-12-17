package it.alessiobassetto.expenses.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.engine.ledger.InvalidMovementException
import it.alessiobassetto.expenses.engine.ledger.MovementRuleViolation
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.InternalLoanStatus
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class LedgerRepositoryTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var categories: CategoryRepository
    private lateinit var internalLoans: InternalLoanRepository

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        categories = CategoryRepository(db)
        internalLoans = InternalLoanRepository(db, clock)
    }

    private suspend fun category(key: CategoryKey) = categories.byKey(key).id
    private suspend fun allMovements() = db.movementDao().getAll()

    // ---------- Spese, entrate, saldi ----------

    @Test
    fun `una spesa da un centesimo scala il Disponibile di un centesimo`() = runTest {
        ledger.addExpense(Money(1), category(CategoryKey.GROCERIES))
        assertEquals(Money(-1), ledger.balance(Pot.AVAILABLE))
        assertEquals(Money.ZERO, ledger.balance(Pot.SAVINGS))
        assertEquals(1L, allMovements().single().amountCents)
    }

    @Test
    fun `saldi da entrate, spese e accantonamenti`() = runTest {
        ledger.addIncome(Money(150_000), IncomeType.SALARY)
        ledger.addExpense(Money(1250), category(CategoryKey.OUT_FUN), isAvoidable = true, paymentMethod = PaymentMethod.CARD)
        ledger.depositToSavings(Money(20_000))
        assertEquals(Money(128_750), ledger.balance(Pot.AVAILABLE))
        assertEquals(Money(20_000), ledger.balance(Pot.SAVINGS))
        assertEquals(Money(128_750), ledger.observeBalance(Pot.AVAILABLE).first())
    }

    @Test
    fun `importo zero rifiutato e nulla viene scritto`() = runTest {
        val error = assertFailsWith<InvalidMovementException> {
            ledger.addExpense(Money.ZERO, category(CategoryKey.MISC))
        }
        assertEquals(listOf(MovementRuleViolation.AMOUNT_NOT_POSITIVE), error.violations)
        assertTrue(allMovements().isEmpty())
    }

    @Test
    fun `spesa su categoria inesistente bloccata dal vincolo del database`() = runTest {
        assertFailsWith<SQLiteConstraintException> { ledger.addExpense(Money(100), categoryId = 9_999) }
        assertTrue(allMovements().isEmpty())
    }

    @Test
    fun `la data locale segue il fuso italiano e lo stipendio prende il mese della data`() = runTest {
        // 23:30 UTC del 31/12 = 00:30 del 01/01 in Italia.
        ledger.addIncome(Money(180_000), IncomeType.SALARY, occurredAt = Instant.parse("2026-12-31T23:30:00Z"))
        val salary = allMovements().single()
        assertEquals(LocalDate.of(2027, 1, 1), salary.localDate)
        assertEquals(YearMonth.of(2027, 1), salary.salaryYearMonth)
    }

    @Test
    fun `lo stipendio può avere un mese di competenza esplicito`() = runTest {
        ledger.addIncome(Money(180_000), IncomeType.SALARY, salaryMonth = YearMonth.of(2026, 11))
        ledger.addIncome(Money(30_000), IncomeType.THIRTEENTH)
        assertEquals(1, SalaryRepository(db, ledger, SettingsRepository(db), clock).salaryEntries(YearMonth.of(2026, 11)).size)
        assertNull(allMovements().first { it.incomeType == IncomeType.THIRTEENTH }.salaryYearMonth)
    }

    // ---------- Fondo e prestiti interni ----------

    @Test
    fun `paga con il Fondo crea prestito, prelievo e spesa insieme`() = runTest {
        ledger.depositToSavings(Money(50_000))
        val payment = ledger.payWithSavingsFund(
            amount = Money(12_000),
            categoryId = category(CategoryKey.MISC),
            note = "Gomme auto",
        )

        assertEquals(Money(38_000), ledger.balance(Pot.SAVINGS))
        // -500 (accantonamento) +120 (prelievo) -120 (spesa)
        assertEquals(Money(-50_000), ledger.balance(Pot.AVAILABLE))

        val loan = assertNotNull(internalLoans.get(payment.loanId))
        assertEquals(Money(12_000), loan.principal)
        assertEquals(InternalLoanStatus.OPEN, loan.status)
        assertEquals("Gomme auto", loan.loan.reason)
        assertEquals(Money(12_000), internalLoans.totalOutstanding())

        val transfer = assertNotNull(ledger.get(payment.transferId))
        assertEquals(payment.loanId, transfer.internalLoanId)
        assertEquals(MovementKind.EXPENSE, assertNotNull(ledger.get(payment.expenseId)).kind)
    }

    @Test
    fun `paga con il Fondo senza fondi sufficienti non scrive nulla`() = runTest {
        ledger.depositToSavings(Money(5_000))
        val before = allMovements()
        val error = assertFailsWith<InsufficientSavingsException> {
            ledger.payWithSavingsFund(Money(12_000), category(CategoryKey.MISC))
        }
        assertEquals(Money(5_000), error.available)
        assertEquals(before, allMovements())
        assertTrue(db.internalLoanDao().getAll().isEmpty())
    }

    @Test
    fun `prelievo definitivo oltre il saldo del Fondo rifiutato`() = runTest {
        ledger.depositToSavings(Money(1_000))
        assertFailsWith<InsufficientSavingsException> { ledger.withdrawFromSavings(Money(1_001)) }
        ledger.withdrawFromSavings(Money(1_000))
        assertEquals(Money.ZERO, ledger.balance(Pot.SAVINGS))
    }

    @Test
    fun `reintegro parziale, totale ed eccessivo`() = runTest {
        ledger.depositToSavings(Money(100_000))
        val draw = ledger.borrowFromSavings(Money(10_000), "Dentista")

        ledger.repayInternalLoan(draw.loanId, Money(3_000))
        var loan = assertNotNull(internalLoans.get(draw.loanId))
        assertEquals(InternalLoanStatus.PARTIALLY_REPAID, loan.status)
        assertEquals(Money(7_000), loan.remaining)
        assertNull(loan.loan.closedOn)

        ledger.repayInternalLoan(draw.loanId, Money(7_000))
        loan = assertNotNull(internalLoans.get(draw.loanId))
        assertEquals(InternalLoanStatus.SETTLED, loan.status)
        assertEquals(LocalDate.of(2026, 12, 17), loan.loan.closedOn)
        assertEquals(Money.ZERO, internalLoans.totalOutstanding())
        assertEquals(Money(100_000), ledger.balance(Pot.SAVINGS))

        assertFailsWith<RepaymentExceedsDebtException> { ledger.repayInternalLoan(draw.loanId, Money(1)) }
    }

    @Test
    fun `cancellare un reintegro riapre il prestito`() = runTest {
        ledger.depositToSavings(Money(10_000))
        val draw = ledger.borrowFromSavings(Money(5_000), "Imprevisto")
        val repayment = ledger.repayInternalLoan(draw.loanId, Money(5_000))
        assertEquals(InternalLoanStatus.SETTLED, internalLoans.get(draw.loanId)?.status)

        assertTrue(ledger.delete(repayment))
        val loan = assertNotNull(internalLoans.get(draw.loanId))
        assertEquals(InternalLoanStatus.OPEN, loan.status)
        assertNull(loan.loan.closedOn)
    }

    @Test
    fun `il prelievo di un prestito si cancella solo senza reintegri`() = runTest {
        ledger.depositToSavings(Money(10_000))
        val draw = ledger.borrowFromSavings(Money(5_000), "Imprevisto")
        val repayment = ledger.repayInternalLoan(draw.loanId, Money(1_000))

        assertFailsWith<ConflictException> { ledger.delete(draw.transferId) }

        ledger.delete(repayment)
        assertTrue(ledger.delete(draw.transferId))
        assertNull(internalLoans.get(draw.loanId))
        assertEquals(Money(10_000), ledger.balance(Pot.SAVINGS))
    }

    @Test
    fun `modificare il prelievo aggiorna il capitale, ma non sotto il già reintegrato`() = runTest {
        ledger.depositToSavings(Money(10_000))
        val draw = ledger.borrowFromSavings(Money(5_000), "Imprevisto")
        ledger.repayInternalLoan(draw.loanId, Money(2_000))

        val transfer = assertNotNull(ledger.get(draw.transferId))
        ledger.update(transfer.copy(amountCents = 6_000))
        assertEquals(Money(6_000), internalLoans.get(draw.loanId)?.principal)
        assertEquals(Money(4_000), internalLoans.get(draw.loanId)?.remaining)

        assertFailsWith<RepaymentExceedsDebtException> {
            ledger.update(assertNotNull(ledger.get(draw.transferId)).copy(amountCents = 1_000))
        }
        assertEquals(Money(6_000), internalLoans.get(draw.loanId)?.principal)
    }

    @Test
    fun `un prelievo non può diventare un reintegro`() = runTest {
        ledger.depositToSavings(Money(10_000))
        val draw = ledger.borrowFromSavings(Money(5_000), "Imprevisto")
        val transfer = assertNotNull(ledger.get(draw.transferId))
        assertFailsWith<ConflictException> {
            ledger.update(transfer.copy(fromPot = Pot.AVAILABLE, toPot = Pot.SAVINGS))
        }
    }

    // ---------- Allinea saldo ----------

    @Test
    fun `allinea saldo registra solo la differenza`() = runTest {
        ledger.addExpense(Money(1_250), category(CategoryKey.OUT_FUN))
        val up = assertNotNull(ledger.alignBalance(Pot.AVAILABLE, Money(100_000)))
        assertEquals(Money(100_000), ledger.balance(Pot.AVAILABLE))
        assertEquals(Pot.AVAILABLE, ledger.get(up)?.toPot)
        assertEquals(101_250L, ledger.get(up)?.amountCents)

        assertNull(ledger.alignBalance(Pot.AVAILABLE, Money(100_000)))

        val down = assertNotNull(ledger.alignBalance(Pot.AVAILABLE, Money(90_000)))
        assertEquals(Pot.AVAILABLE, ledger.get(down)?.fromPot)
        assertEquals(10_000L, ledger.get(down)?.amountCents)
        assertEquals(Money(90_000), ledger.balance(Pot.AVAILABLE))
    }

    // ---------- Ricerca ----------

    @Test
    fun `filtri per mese, categoria, evitabili e testo nelle note`() = runTest {
        val outFun = category(CategoryKey.OUT_FUN)
        val groceries = category(CategoryKey.GROCERIES)
        val november = Instant.parse("2026-11-10T12:00:00Z")
        ledger.addExpense(Money(350), outFun, note = "Caffè al bar", isAvoidable = true)
        ledger.addExpense(Money(4_500), groceries, note = "Spesa con sconto 50%")
        ledger.addExpense(Money(9_000), groceries, note = "500 euro? no, 90")
        ledger.addExpense(Money(800), outFun, note = "Aperitivo", isAvoidable = true, occurredAt = november)
        ledger.addIncome(Money(150_000), IncomeType.SALARY)

        val december = MovementFilter.month(YearMonth.of(2026, 12))
        assertEquals(4, ledger.search(december).size)
        assertEquals(1, ledger.search(MovementFilter.month(YearMonth.of(2026, 11))).size)
        assertEquals(2, ledger.search(MovementFilter(avoidableOnly = true)).size)
        assertEquals(1, ledger.search(december.copy(avoidableOnly = true)).size)
        assertEquals(2, ledger.search(MovementFilter(categoryId = groceries)).size)
        assertEquals(listOf(MovementKind.INCOME), ledger.search(MovementFilter(kind = MovementKind.INCOME)).map { it.kind })

        // Ricerca senza distinzione di maiuscole e accenti.
        listOf("caffè", "CAFFÈ", "caffe", "Caffe al").forEach { query ->
            assertEquals(listOf("Caffè al bar"), ledger.search(MovementFilter(noteQuery = query)).map { it.note }, query)
        }
        // "50%" deve cercare il testo letterale, non "50 seguito da qualsiasi cosa".
        assertEquals(listOf("Spesa con sconto 50%"), ledger.search(MovementFilter(noteQuery = "50%")).map { it.note })
        assertEquals(5, ledger.search(MovementFilter(noteQuery = "   ")).size)
        assertEquals(1, ledger.observe(MovementFilter(noteQuery = "aperitivo")).first().size)
    }

    // ---------- Finanziamenti esterni ----------

    @Test
    fun `rate pagate prima e dopo l'app, extra e protezione dalla cancellazione`() = runTest {
        val loans = ExternalLoanRepository(db, clock)
        val loanId = loans.add(
            ExternalLoanEntity(
                name = "Auto",
                principalCents = 1_200_000,
                installmentCents = 25_000,
                totalInstallments = 60,
                tanBps = 699,
                firstDueDate = LocalDate.of(2025, 1, 15),
                dueDayOfMonth = 15,
                paidBeforeTracking = 23,
                categoryId = category(CategoryKey.DEBTS),
            ),
        )
        ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        ledger.recordLoanPayment(loanId, Money(100_000), LoanPaymentType.EXTRA)

        val loan = assertNotNull(loans.get(loanId))
        assertEquals(25, loan.paidInstallments)
        assertEquals(35, loan.remainingInstallments)
        assertEquals(50_000L, loan.paidInstallmentCents)
        assertEquals(100_000L, loan.paidExtraCents)
        assertTrue(allMovements().all { it.categoryId == category(CategoryKey.DEBTS) })

        assertFailsWith<ConflictException> { loans.delete(loanId) }
        assertFailsWith<InvalidDataException> { loans.add(loan.loan.copy(totalInstallments = 0)) }
    }

    // ---------- Il Fondo non va mai sotto zero ----------

    @Test
    fun `cancellare o ridurre un accantonamento già speso è bloccato`() = runTest {
        val deposit = ledger.depositToSavings(Money(10_000))
        ledger.withdrawFromSavings(Money(8_000))

        assertFailsWith<SavingsWouldGoNegativeException> { ledger.delete(deposit) }
        val original = assertNotNull(ledger.get(deposit))
        assertFailsWith<SavingsWouldGoNegativeException> { ledger.update(original.copy(amountCents = 7_999)) }

        // Nulla è cambiato; ridurlo fino a quanto resta prelevato è invece possibile.
        assertEquals(original, ledger.get(deposit))
        ledger.update(original.copy(amountCents = 8_000))
        assertEquals(Money.ZERO, ledger.balance(Pot.SAVINGS))
    }
}
