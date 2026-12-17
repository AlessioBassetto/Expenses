package it.alessiobassetto.expenses.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.engine.ledger.InvalidMovementException
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class SalaryRepositoryTest : DatabaseTest() {

    private lateinit var ledger: LedgerRepository
    private lateinit var settings: SettingsRepository
    private lateinit var salary: SalaryRepository

    private val december = YearMonth.of(2026, 12)
    private val january = YearMonth.of(2027, 1)

    @Before
    fun setUp() {
        ledger = LedgerRepository(db, clock)
        settings = SettingsRepository(db)
        salary = SalaryRepository(db, ledger, settings, clock)
    }

    private fun nominal(cents: Long) = SalaryEntry(Money(cents), IncomeType.SALARY, "Stipendio")

    @Test
    fun `lo stipendio accantona subito la quota fissa nel Fondo`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        assertFalse(salary.isSalaryRecorded(december))

        val recorded = salary.recordSalary(december, listOf(nominal(180_000)))

        assertEquals(Money(150_000), ledger.balance(Pot.AVAILABLE))
        assertEquals(Money(30_000), ledger.balance(Pot.SAVINGS))
        val quota = assertNotNull(salary.fixedSavingsMovement(december))
        assertEquals(recorded.fixedSavingsId, quota.id)
        assertEquals(MovementKind.TRANSFER, quota.kind)
        assertEquals(december, quota.salaryYearMonth)
        assertNull(quota.categoryId, "La quota non è una spesa")
        assertFalse(quota.isAvoidable)
        assertEquals("Quota fissa di risparmio 12/2026", quota.note)
        assertTrue(salary.isSalaryRecorded(december))
    }

    @Test
    fun `gli extra registrati dopo non creano una seconda quota`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(december, listOf(nominal(180_000)))
        val later = salary.recordSalary(december, listOf(SalaryEntry(Money(170_000), IncomeType.THIRTEENTH, "Tredicesima")))

        assertNull(later.fixedSavingsId)
        assertEquals(Money(30_000), ledger.balance(Pot.SAVINGS))
        assertEquals(listOf(IncomeType.SALARY, IncomeType.THIRTEENTH), salary.salaryEntries(december).map { it.incomeType })
    }

    @Test
    fun `senza stipendio nominale o con una voce non valida non si scrive nulla`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        assertFailsWith<InvalidDataException> {
            salary.recordSalary(december, listOf(SalaryEntry(Money(10_000), IncomeType.BONUS)))
        }
        assertFailsWith<InvalidDataException> { salary.recordSalary(december, emptyList()) }
        assertFailsWith<InvalidMovementException> {
            salary.recordSalary(december, listOf(nominal(180_000), SalaryEntry(Money.ZERO, IncomeType.BONUS)))
        }
        assertTrue(db.movementDao().getAll().isEmpty())
    }

    @Test
    fun `senza uscita fissa impostata non c'è trasferimento`() = runTest {
        val recorded = salary.recordSalary(december, listOf(nominal(180_000)))
        assertNull(recorded.fixedSavingsId)
        assertEquals(Money.ZERO, ledger.balance(Pot.SAVINGS))
    }

    @Test
    fun `quota sospesa o rettificata solo per un mese`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        salary.setFixedSavingsOverride(december, Money.ZERO)
        salary.setFixedSavingsOverride(january, Money(15_000))

        assertNull(salary.recordSalary(december, listOf(nominal(180_000))).fixedSavingsId)
        salary.recordSalary(january, listOf(nominal(180_000)))
        assertEquals(15_000L, salary.fixedSavingsMovement(january)?.amountCents)
        assertEquals(Money(30_000), salary.fixedSavingsFor(YearMonth.of(2027, 2)))
        assertFailsWith<InvalidDataException> { salary.setFixedSavingsOverride(january, Money(-1)) }
    }

    @Test
    fun `rettificare la quota dopo lo stipendio corregge il trasferimento`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(december, listOf(nominal(180_000)))

        salary.setFixedSavingsOverride(december, Money(20_000))
        assertEquals(20_000L, salary.fixedSavingsMovement(december)?.amountCents)
        assertEquals(Money(20_000), ledger.balance(Pot.SAVINGS))

        salary.setFixedSavingsOverride(december, Money.ZERO)
        assertNull(salary.fixedSavingsMovement(december))
        assertEquals(Money(180_000), ledger.balance(Pot.AVAILABLE))

        salary.setFixedSavingsOverride(december, null)
        assertEquals(30_000L, salary.fixedSavingsMovement(december)?.amountCents)
        assertEquals(Money(30_000), ledger.balance(Pot.SAVINGS))
    }

    @Test
    fun `sospendere una quota già spesa dal Fondo è bloccato`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(december, listOf(nominal(180_000)))
        ledger.withdrawFromSavings(Money(25_000))

        assertFailsWith<SavingsWouldGoNegativeException> { salary.setFixedSavingsOverride(december, Money.ZERO) }
        assertNull(salary.get(december)?.fixedSavingsOverrideCents, "La rettifica è stata annullata")
        assertEquals(30_000L, salary.fixedSavingsMovement(december)?.amountCents)
    }

    @Test
    fun `un accantonamento libero non può diventare una seconda quota del mese`() = runTest {
        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(december, listOf(nominal(180_000)))
        val deposit = assertNotNull(ledger.get(ledger.depositToSavings(Money(5_000))))

        assertFailsWith<ConflictException> { ledger.update(deposit.copy(salaryYearMonth = december)) }
        assertFailsWith<ConflictException> { ledger.recordFixedSavings(december, Money(1_000)) }
    }

    @Test
    fun `impostazioni numeriche fuori intervallo rifiutate`() = runTest {
        assertFailsWith<InvalidDataException> { salary.setStandardFixedSavings(Money(-1)) }
        assertFailsWith<InvalidDataException> { settings.put(SettingKeys.ALERTS_NOTIFY_HOUR, "25") }
        assertFailsWith<InvalidDataException> { settings.put(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS, "tre") }
        settings.put(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS, "7")
        assertEquals(7L, settings.getLong(SettingKeys.ALERTS_DEFAULT_LEAD_DAYS))
    }
}
