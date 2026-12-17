package it.alessiobassetto.expenses.domain

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.data.repository.CategoryRepository
import it.alessiobassetto.expenses.data.repository.ExternalLoanRepository
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.MovementFilter
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.ScheduledPaymentRepository
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.PostingMode
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class AutoPostServiceTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var schedules: ScheduledPaymentRepository
    private lateinit var loans: ExternalLoanRepository
    private lateinit var categories: CategoryRepository
    private lateinit var autoPost: AutoPostService

    private val today = LocalDate.of(2026, 12, 17)

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        val settings = SettingsRepository(db)
        val salary = SalaryRepository(db, ledger, settings, clock)
        val overview = OverviewService(db, ledger, salary, settings, CalendarService(db, settings), clock)
        schedules = ScheduledPaymentRepository(db, clock)
        loans = ExternalLoanRepository(db, clock)
        categories = CategoryRepository(db)
        autoPost = AutoPostService(db, overview, PaymentOccurrenceRepository(db, ledger, clock), clock)
    }

    private suspend fun subscription(name: String, start: LocalDate, mode: PostingMode) = schedules.add(
        ScheduledPaymentEntity(
            kind = ScheduledKind.SUBSCRIPTION, name = name, amountCents = 999,
            categoryId = categories.byKey(CategoryKey.SUBSCRIPTIONS).id, startDate = start,
            periodUnit = PeriodUnit.MONTH, periodCount = 1, postingMode = mode,
        ),
    )

    private suspend fun expenses() = ledger.search(MovementFilter())

    @Test
    fun `registra le ricorrenze automatiche scadute una volta sola`() = runTest {
        clock.now = Instant.parse("2026-12-01T09:00:00Z")
        subscription("Musica", LocalDate.of(2026, 12, 10), PostingMode.AUTO_POST)
        subscription("Palestra", LocalDate.of(2026, 12, 10), PostingMode.REMIND)
        clock.now = Instant.parse("2026-12-17T10:00:00Z")

        val posted = autoPost.run(today)
        assertEquals(listOf("Musica"), posted.map { it.title })
        assertEquals(LocalDate.of(2026, 12, 10), posted.single().date)
        val movement = expenses().single()
        assertEquals(999, movement.amountCents)
        assertEquals(LocalDate.of(2026, 12, 10), movement.localDate)

        assertTrue(autoPost.run(today).isEmpty(), "Il secondo giro non deve registrare di nuovo")
        assertEquals(1, expenses().size)
    }

    @Test
    fun `non ricostruisce lo storico precedente alla creazione`() = runTest {
        subscription("Streaming", LocalDate.of(2026, 6, 15), PostingMode.AUTO_POST)
        assertTrue(autoPost.run(today).isEmpty())
        assertTrue(expenses().isEmpty())
    }

    @Test
    fun `rata di un finanziamento in addebito automatico`() = runTest {
        clock.now = Instant.parse("2026-12-01T09:00:00Z")
        loans.add(
            ExternalLoanEntity(
                name = "Auto", principalCents = 1_200_000, installmentCents = 25_000, totalInstallments = 60,
                firstDueDate = LocalDate.of(2026, 12, 5), dueDayOfMonth = 5,
                categoryId = categories.byKey(CategoryKey.DEBTS).id, autoPost = true,
            ),
        )
        clock.now = Instant.parse("2026-12-17T10:00:00Z")

        val posted = autoPost.run(today)
        assertEquals(listOf("Rata Auto"), posted.map { it.title })
        assertEquals(Money(25_000), posted.single().amount)
        assertTrue(autoPost.run(today).isEmpty())
    }
}
