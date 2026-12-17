package it.alessiobassetto.expenses.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.Pot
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

@RunWith(AndroidJUnit4::class)
class ScheduleRepositoriesTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var schedules: ScheduledPaymentRepository
    private lateinit var occurrences: PaymentOccurrenceRepository
    private lateinit var categories: CategoryRepository

    private val nov30 = LocalDate.of(2026, 11, 30)
    private val dec31 = LocalDate.of(2026, 12, 31)

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        schedules = ScheduledPaymentRepository(db, clock)
        occurrences = PaymentOccurrenceRepository(db, ledger, clock)
        categories = CategoryRepository(db)
    }

    private suspend fun category(key: CategoryKey) = categories.byKey(key).id

    /** Abbonamento mensile addebitato il 31 (il 30 nei mesi più corti). */
    private suspend fun streaming(): Long = schedules.add(
        ScheduledPaymentEntity(
            kind = ScheduledKind.SUBSCRIPTION,
            name = "Streaming",
            amountCents = 1_299,
            categoryId = category(CategoryKey.SUBSCRIPTIONS),
            startDate = LocalDate.of(2026, 10, 31),
            periodUnit = PeriodUnit.MONTH,
            periodCount = 1,
            paymentMethod = PaymentMethod.CARD,
        ),
    )

    // ---------- Regole delle scadenze ----------

    @Test
    fun `scadenza una tantum valida, abbonamento senza periodicità rifiutato`() = runTest {
        val bollo = ScheduledPaymentEntity(
            kind = ScheduledKind.PLANNED,
            name = "Bollo auto",
            amountCents = 20_000,
            isEstimate = true,
            categoryId = category(CategoryKey.TRANSPORT),
            startDate = LocalDate.of(2027, 3, 31),
            leadDays = 14,
        )
        val id = schedules.add(bollo)
        val saved = assertNotNull(schedules.get(id))
        assertTrue(saved.isOneOff)
        assertEquals(31, saved.anchorDay)

        val problems = assertFailsWith<InvalidDataException> {
            schedules.add(bollo.copy(kind = ScheduledKind.SUBSCRIPTION, markedToCancel = true))
        }.problems
        assertTrue(problems.any { "deve avere una periodicità" in it }, problems.toString())

        val notSubscription = assertFailsWith<InvalidDataException> { schedules.add(bollo.copy(markedToCancel = true)) }
        assertTrue(notSubscription.problems.any { "da disdire" in it })
        assertFailsWith<InvalidDataException> { schedules.add(bollo.copy(periodUnit = PeriodUnit.YEAR)) }
        assertFailsWith<InvalidDataException> { schedules.add(bollo.copy(leadDays = 91)) }
        assertFailsWith<InvalidDataException> { schedules.add(bollo.copy(endDate = LocalDate.of(2027, 1, 1))) }
    }

    // ---------- Segna come pagato ----------

    @Test
    fun `segna come pagato crea la spesa collegata e chiude la ricorrenza`() = runTest {
        val id = streaming()
        val movementId = occurrences.markPaid(OccurrenceSource.Scheduled(id), nov30)

        val movement = assertNotNull(ledger.get(movementId))
        assertEquals(1_299L, movement.amountCents)
        assertEquals(category(CategoryKey.SUBSCRIPTIONS), movement.categoryId)
        assertEquals("Streaming", movement.note)
        assertEquals(PaymentMethod.CARD, movement.paymentMethod)
        assertEquals(id, movement.scheduledPaymentId)
        assertEquals(Money(-1_299), ledger.balance(Pot.AVAILABLE))

        val occurrence = assertNotNull(occurrences.get(OccurrenceSource.Scheduled(id), nov30))
        assertEquals(OccurrenceStatus.PAID, occurrence.status)
        assertEquals(movementId, occurrence.movementId)
    }

    @Test
    fun `importo effettivo diverso dal previsto`() = runTest {
        val id = streaming()
        val movementId = occurrences.markPaid(OccurrenceSource.Scheduled(id), nov30, amount = Money(1_499), note = "Aumento di prezzo")
        val movement = assertNotNull(ledger.get(movementId))
        assertEquals(1_499L, movement.amountCents)
        assertEquals("Aumento di prezzo", movement.note)
    }

    @Test
    fun `la stessa ricorrenza non si paga due volte`() = runTest {
        val id = streaming()
        occurrences.markPaid(OccurrenceSource.Scheduled(id), nov30)
        assertFailsWith<ConflictException> { occurrences.markPaid(OccurrenceSource.Scheduled(id), nov30) }
        assertFailsWith<ConflictException> { occurrences.skip(OccurrenceSource.Scheduled(id), nov30) }
        assertEquals(1, db.movementDao().getAll().size)
    }

    @Test
    fun `data fuori dal periodo della scadenza rifiutata senza scrivere nulla`() = runTest {
        val id = streaming()
        assertFailsWith<InvalidDataException> {
            occurrences.markPaid(OccurrenceSource.Scheduled(id), LocalDate.of(2026, 9, 30))
        }
        assertTrue(db.movementDao().getAll().isEmpty())
        assertTrue(db.paymentOccurrenceDao().getAll().isEmpty())
        assertFailsWith<NotFoundException> { occurrences.markPaid(OccurrenceSource.Scheduled(999), nov30) }
    }

    // ---------- Salta, posticipa, riapri ----------

    @Test
    fun `saltare, riaprire, posticipare e poi pagare`() = runTest {
        val source = OccurrenceSource.Scheduled(streaming())

        occurrences.skip(source, dec31)
        assertEquals(OccurrenceStatus.SKIPPED, occurrences.get(source, dec31)?.status)
        assertTrue(db.movementDao().getAll().isEmpty())

        assertTrue(occurrences.reopen(source, dec31))
        assertNull(occurrences.get(source, dec31))

        assertFailsWith<InvalidDataException> { occurrences.postpone(source, dec31, LocalDate.of(2026, 12, 20)) }
        occurrences.postpone(source, dec31, LocalDate.of(2027, 1, 5))
        val postponed = assertNotNull(occurrences.get(source, dec31))
        assertEquals(OccurrenceStatus.POSTPONED, postponed.status)
        assertEquals(LocalDate.of(2027, 1, 5), postponed.postponedTo)

        // Pagata dopo il rinvio: resta traccia della data a cui era stata spostata.
        val movementId = occurrences.markPaid(source, dec31)
        val paid = assertNotNull(occurrences.get(source, dec31))
        assertEquals(OccurrenceStatus.PAID, paid.status)
        assertEquals(movementId, paid.movementId)
        assertEquals(LocalDate.of(2027, 1, 5), paid.postponedTo)
        assertEquals(1, db.paymentOccurrenceDao().getAll().size)

        assertFailsWith<ConflictException> { occurrences.reopen(source, dec31) }
    }

    @Test
    fun `cancellare il movimento riapre la ricorrenza`() = runTest {
        val source = OccurrenceSource.Scheduled(streaming())
        val movementId = occurrences.markPaid(source, nov30)
        assertTrue(ledger.delete(movementId))
        assertNull(occurrences.get(source, nov30))
        // E si può pagare di nuovo.
        occurrences.markPaid(source, nov30)
    }

    @Test
    fun `il collegamento di un movimento che paga una scadenza non si cambia`() = runTest {
        val source = OccurrenceSource.Scheduled(streaming())
        val movement = assertNotNull(ledger.get(occurrences.markPaid(source, nov30)))

        assertFailsWith<ConflictException> { ledger.update(movement.copy(scheduledPaymentId = null)) }
        ledger.update(movement.copy(amountCents = 1_399, note = "Prezzo nuovo"))
        assertEquals(1_399L, ledger.get(movement.id)?.amountCents)
    }

    @Test
    fun `cancellare la scadenza tiene i movimenti e toglie le ricorrenze`() = runTest {
        val id = streaming()
        val movementId = occurrences.markPaid(OccurrenceSource.Scheduled(id), nov30)
        occurrences.skip(OccurrenceSource.Scheduled(id), dec31)

        schedules.delete(id)

        val movement = assertNotNull(ledger.get(movementId))
        assertNull(movement.scheduledPaymentId)
        assertTrue(db.paymentOccurrenceDao().getAll().isEmpty())
    }

    // ---------- Rate dei finanziamenti ----------

    @Test
    fun `rata di un finanziamento segnata come pagata dal Centro Avvisi`() = runTest {
        val loans = ExternalLoanRepository(db, clock)
        val loanId = loans.add(
            ExternalLoanEntity(
                name = "Auto",
                principalCents = 1_200_000,
                installmentCents = 25_000,
                totalInstallments = 60,
                firstDueDate = LocalDate.of(2025, 1, 15),
                dueDayOfMonth = 15,
                paidBeforeTracking = 23,
                categoryId = category(CategoryKey.DEBTS),
            ),
        )
        val source = OccurrenceSource.Loan(loanId)
        val movement = assertNotNull(ledger.get(occurrences.markPaid(source, LocalDate.of(2026, 12, 15))))

        assertEquals(25_000L, movement.amountCents)
        assertEquals(LoanPaymentType.INSTALLMENT, movement.loanPaymentType)
        assertEquals("Rata Auto", movement.note)
        assertEquals(24, loans.get(loanId)?.paidInstallments)
        assertEquals(OccurrenceStatus.PAID, occurrences.get(source, LocalDate.of(2026, 12, 15))?.status)

        assertFailsWith<InvalidDataException> { occurrences.skip(source, LocalDate.of(2024, 12, 15)) }
    }
}
