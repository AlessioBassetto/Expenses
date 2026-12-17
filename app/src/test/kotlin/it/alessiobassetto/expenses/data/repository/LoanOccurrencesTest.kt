package it.alessiobassetto.expenses.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Rate dei finanziamenti e date delle ricorrenze, verificate sulla regola. */
@RunWith(AndroidJUnit4::class)
class LoanOccurrencesTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var loans: ExternalLoanRepository
    private lateinit var occurrences: PaymentOccurrenceRepository
    private lateinit var categories: CategoryRepository

    private val dec15 = LocalDate.of(2026, 12, 15)
    private val jan15 = LocalDate.of(2027, 1, 15)

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        loans = ExternalLoanRepository(db, clock)
        occurrences = PaymentOccurrenceRepository(db, ledger, clock)
        categories = CategoryRepository(db)
    }

    /** 60 rate dal 15/01/2025, le prime 23 pagate prima dell'app: la prossima è quella del 15/12/2026. */
    private suspend fun carLoan(paidBefore: Int = 23): Long = loans.add(
        ExternalLoanEntity(
            name = "Auto",
            principalCents = 1_200_000,
            installmentCents = 25_000,
            totalInstallments = 60,
            tanBps = 699,
            firstDueDate = LocalDate.of(2025, 1, 15),
            dueDayOfMonth = 15,
            paidBeforeTracking = paidBefore,
            categoryId = categories.byKey(CategoryKey.DEBTS).id,
        ),
    )

    private suspend fun occurrenceOf(loanId: Long, date: LocalDate) = occurrences.get(OccurrenceSource.Loan(loanId), date)

    @Test
    fun `ogni rata registrata chiude la prima rata ancora aperta`() = runTest {
        val loanId = carLoan()
        val first = ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        val second = ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        ledger.recordLoanPayment(loanId, Money(100_000), LoanPaymentType.EXTRA)

        assertEquals(first, occurrenceOf(loanId, dec15)?.movementId)
        assertEquals(second, occurrenceOf(loanId, jan15)?.movementId)
        assertEquals(2, db.paymentOccurrenceDao().getAll().size, "Il versamento extra non è una rata")
        assertEquals(25, loans.get(loanId)?.paidInstallments)

        // Cancellare il pagamento riapre la rata: il prossimo pagamento la richiude.
        ledger.delete(first)
        assertNull(occurrenceOf(loanId, dec15))
        val again = ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        assertEquals(again, occurrenceOf(loanId, dec15)?.movementId)
    }

    @Test
    fun `rata posticipata e poi pagata, date non valide rifiutate senza scrivere nulla`() = runTest {
        val loanId = carLoan()
        val source = OccurrenceSource.Loan(loanId)
        occurrences.postpone(source, jan15, LocalDate.of(2027, 1, 30))
        occurrences.markPaid(source, jan15)
        val paid = assertNotNull(occurrenceOf(loanId, jan15))
        assertEquals(OccurrenceStatus.PAID, paid.status)
        assertEquals(LocalDate.of(2027, 1, 30), paid.postponedTo, "Resta traccia del rinvio")
        val movementsBefore = db.movementDao().getAll().size

        assertFailsWith<ConflictException> {
            ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT, dueDate = jan15)
        }
        assertFailsWith<InvalidDataException> { occurrences.markPaid(source, LocalDate.of(2027, 1, 16)) }
        assertFailsWith<InvalidDataException> { occurrences.markPaid(source, LocalDate.of(2026, 11, 15)) }
        assertFailsWith<ConflictException> {
            ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT, dueDate = LocalDate.of(2026, 11, 15))
        }
        assertFailsWith<InvalidDataException> {
            ledger.recordLoanPayment(loanId, Money(5_000), LoanPaymentType.EXTRA, dueDate = dec15)
        }
        assertFailsWith<InvalidDataException> { occurrences.skip(source, LocalDate.of(2030, 1, 15)) }
        assertEquals(movementsBefore, db.movementDao().getAll().size)

        // Senza data, il prossimo pagamento chiude la rata più vecchia ancora aperta: il 15/12.
        ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        assertEquals(OccurrenceStatus.PAID, occurrenceOf(loanId, dec15)?.status)
    }

    @Test
    fun `finanziamento con tutte le rate pagate`() = runTest {
        val loanId = carLoan(paidBefore = 59)
        ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT)
        assertEquals(LocalDate.of(2029, 12, 15), db.paymentOccurrenceDao().getAll().single().dueDate, "L'ultima rata")
        assertFailsWith<ConflictException> { ledger.recordLoanPayment(loanId, Money(25_000), LoanPaymentType.INSTALLMENT) }
        ledger.recordLoanPayment(loanId, Money(1_000), LoanPaymentType.EXTRA)
    }

    @Test
    fun `il collegamento a un finanziamento non si può cambiare`() = runTest {
        val loanId = carLoan()
        val extra = assertNotNull(ledger.get(ledger.recordLoanPayment(loanId, Money(10_000), LoanPaymentType.EXTRA)))
        assertFailsWith<ConflictException> { ledger.update(extra.copy(loanPaymentType = LoanPaymentType.INSTALLMENT)) }
        assertFailsWith<ConflictException> { ledger.update(extra.copy(externalLoanId = null, loanPaymentType = null)) }
        ledger.update(extra.copy(amountCents = 12_000, note = "Extra di dicembre"))
        assertEquals(12_000L, ledger.get(extra.id)?.amountCents)
    }

    @Test
    fun `solo le date vere di una scadenza si possono chiudere`() = runTest {
        val streaming = ScheduledPaymentRepository(db, clock).add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.SUBSCRIPTION,
                name = "Streaming",
                amountCents = 1_299,
                categoryId = categories.byKey(CategoryKey.SUBSCRIPTIONS).id,
                startDate = LocalDate.of(2026, 10, 31),
                periodUnit = PeriodUnit.MONTH,
                periodCount = 1,
            ),
        )
        val source = OccurrenceSource.Scheduled(streaming)
        assertFailsWith<InvalidDataException> { occurrences.markPaid(source, LocalDate.of(2026, 11, 29)) }
        assertFailsWith<InvalidDataException> { occurrences.skip(source, LocalDate.of(2026, 12, 30)) }
        occurrences.skip(source, LocalDate.of(2026, 11, 30))
        assertTrue(db.movementDao().getAll().isEmpty())
        assertEquals(1, db.paymentOccurrenceDao().getAll().size)
    }

    @Test
    fun `giorno del patrono nel formato MM-GG`() = runTest {
        val settings = SettingsRepository(db)
        settings.put(SettingKeys.PATRON_DAY, "06-29")
        assertEquals("06-29", settings.get(SettingKeys.PATRON_DAY))
        listOf("6-29", "02-30", "29/06", "").forEach { value ->
            assertFailsWith<InvalidDataException>(value) { settings.put(SettingKeys.PATRON_DAY, value) }
        }
        assertEquals("06-29", settings.get(SettingKeys.PATRON_DAY))
    }
}
