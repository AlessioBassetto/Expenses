package it.alessiobassetto.expenses.domain

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.data.repository.CategoryRepository
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.data.repository.SalaryEntry
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SavingsGoalRepository
import it.alessiobassetto.expenses.data.repository.ScheduledPaymentRepository
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.reality.LeverKind
import it.alessiobassetto.expenses.engine.reality.MistakeFilter
import it.alessiobassetto.expenses.engine.reality.Tone
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Dura Realtà sui dati del database: spese di dicembre fino al 17/12/2026. */
@RunWith(AndroidJUnit4::class)
class RealityServiceTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var reality: RealityService
    private lateinit var categories: CategoryRepository
    private lateinit var settings: SettingsRepository

    private val today = LocalDate.of(2026, 12, 17)
    private fun dec(day: Int): Instant = LocalDate.of(2026, 12, day).atTime(12, 0).atZone(clock.zone).toInstant()
    private suspend fun cat(key: CategoryKey) = categories.byKey(key).id

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        settings = SettingsRepository(db)
        val salary = SalaryRepository(db, ledger, settings, clock)
        val calendar = CalendarService(db, settings)
        categories = CategoryRepository(db)
        reality = RealityService(db, OverviewService(db, ledger, salary, settings, calendar, clock), salary, settings, calendar)
    }

    private suspend fun populate() {
        val salary = SalaryRepository(db, ledger, settings, clock)
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(
            YearMonth.of(2026, 11),
            listOf(SalaryEntry(Money(180_000), IncomeType.SALARY)),
            LocalDate.of(2026, 11, 30).atTime(12, 0).atZone(clock.zone).toInstant(),
        )
        val streaming = ScheduledPaymentRepository(db, clock).add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.SUBSCRIPTION, name = "Streaming", amountCents = 1_299,
                categoryId = cat(CategoryKey.SUBSCRIPTIONS), startDate = LocalDate.of(2026, 12, 1),
                periodUnit = PeriodUnit.MONTH, periodCount = 1, markedToCancel = true,
            ),
        )
        PaymentOccurrenceRepository(db, ledger, clock)
            .markPaid(OccurrenceSource.Scheduled(streaming), LocalDate.of(2026, 12, 1), occurredAt = dec(1))
        (1..17).forEach { ledger.addExpense(Money(350), cat(CategoryKey.OUT_FUN), "Bar", occurredAt = dec(it)) }
        listOf(5, 12).forEach { ledger.addExpense(Money(990), cat(CategoryKey.OUT_FUN), "Delivery", isAvoidable = true, occurredAt = dec(it)) }
        ledger.addExpense(Money(4_200), cat(CategoryKey.TRANSPORT), "Multa parcheggio", isAvoidable = true, occurredAt = dec(10))
        listOf(2, 9).forEach { ledger.addExpense(Money(8_500), cat(CategoryKey.GROCERIES), "Supermercato", occurredAt = dec(it)) }
        SavingsGoalRepository(db, clock).setActiveGoal(
            SavingsGoalEntity(name = "Cuscinetto", targetCents = 500_000, targetDate = LocalDate.of(2027, 12, 31), startDate = today),
        )
    }

    @Test
    fun `rapporto completo sui dati reali`() = runTest {
        populate()
        val report = reality.report(today)

        assertEquals(LocalDate.of(2026, 12, 1), report.window.from, "Mai prima della prima spesa")
        assertEquals(17L, report.window.days)
        assertEquals(
            listOf(CategoryKey.GROCERIES, CategoryKey.OUT_FUN, CategoryKey.TRANSPORT, CategoryKey.SUBSCRIPTIONS),
            report.ranking.map { it.key },
        )
        assertEquals("Supermercato", report.reasons.first().label)

        val bar = report.micro.items.single()
        assertEquals("Bar", bar.label)
        assertEquals(Money(127_750), bar.perYear, "3,50 € al giorno")

        val burned = assertNotNull(report.salaryDays, "Metro: lo stipendio di novembre")
        assertEquals(7, burned.avoidableTenths, "61,80 € su 1.800 € in 21 giorni lavorativi")
        assertEquals(2, burned.subscriptionTenths)

        assertEquals(Money.ZERO, report.verdict.actualSaving, "La quota di novembre è del 30/11")
        assertEquals(Money(36_154), report.verdict.requiredSaving)
        assertEquals(Tone.WARNING, report.verdict.tone)
        assertEquals(2, report.verdict.lines.size)

        assertEquals(
            listOf(LeverKind.CUT_AVOIDABLE, LeverKind.HALVE_OUT_FUN, LeverKind.CANCEL_SUBSCRIPTIONS),
            report.levers.levers.map { it.kind },
        )
        assertEquals(Money(132_688), report.levers.levers[0].yearly)
        assertEquals(Money(63_875), report.levers.levers[1].yearly)
        assertEquals(Money(15_588), report.levers.levers[2].yearly)
        assertTrue(report.levers.levers.all { it.monthsEarlier == null }, "Nessun debito")
    }

    @Test
    fun `soglia delle micro-spese dalle impostazioni e muro degli errori`() = runTest {
        populate()
        settings.putLong(SettingKeys.MICRO_EXPENSE_THRESHOLD_CENTS, 300)
        assertTrue(reality.report(today).micro.items.isEmpty(), "Il caffè da 3,50 € supera la soglia di 3 €")

        val wall = reality.mistakeWall()
        assertEquals(3, wall.count)
        assertEquals(Money(990 + 990 + 4_200), wall.total)
        assertEquals("Delivery", wall.items.first().note, "Dal più recente: 12/12")
        assertEquals(listOf("Multa parcheggio"), reality.mistakeWall(MistakeFilter(query = "multa")).items.map { it.note })
        assertEquals(1, reality.mistakeWall(MistakeFilter(from = LocalDate.of(2026, 12, 11))).count)
    }

    @Test
    fun `senza dati il rapporto è vuoto ma valido`() = runTest {
        val report = reality.report(today)
        assertTrue(report.ranking.isEmpty() && report.micro.items.isEmpty() && report.levers.levers.isEmpty())
        assertNull(report.salaryDays)
        assertEquals(90L, report.window.days)
    }
}
