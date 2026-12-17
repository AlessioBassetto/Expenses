package it.alessiobassetto.expenses.engine.debt

import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.RecurrenceRule
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebtTest {

    /** 10.000 € in 60 rate al TAN 6 %: rata 193,33 €. */
    private val terms = LoanTerms(
        principal = Money(1_000_000),
        installment = Money(19_333),
        totalInstallments = 60,
        tanBps = 600,
        schedule = RecurrenceRule(LocalDate.of(2024, 7, 15), PeriodUnit.MONTH, anchorDay = 15, maxOccurrences = 60),
    )
    private val rate = Amortization.monthlyRate(600)

    private fun assertAbout(expected: Long, actual: Money, tolerance: Long = 200) =
        assertTrue(Math.abs(actual.cents - expected) <= tolerance, "Atteso circa ${Money(expected)}, ottenuto $actual")

    @Test
    fun `rata alla francese e tasso implicito`() {
        assertEquals(Money(19_333), Amortization.installment(Money(1_000_000), rate, 60))
        assertEquals(Money(10_000), Amortization.installment(Money(120_000), BigDecimal.ZERO, 12), "Tasso zero")

        val implicit = Amortization.implicitMonthlyRate(Money(1_000_000), Money(19_333), 60)
        assertEquals(600, Amortization.tanBps(implicit), "Il TAN ricavato dalla rata è il 6 %")
        assertEquals(BigDecimal.ZERO, Amortization.implicitMonthlyRate(Money(120_000), Money(10_000), 12))
    }

    @Test
    fun `capitale residuo durante l'ammortamento`() {
        assertEquals(Money(1_000_000), Amortization.residual(Money(1_000_000), rate, Money(19_333), 0))
        assertAbout(537_331, Amortization.residual(Money(1_000_000), rate, Money(19_333), 30))
        assertTrue(Amortization.residual(Money(1_000_000), rate, Money(19_333), 60).cents < 100, "A fine piano resta al più qualche centesimo")
    }

    @Test
    fun `riepilogo a metà finanziamento distingue capitale residuo e costo residuo`() {
        val summary = LoanAnalyzer.summarize(terms, LoanProgress(paidInstallments = 30))
        assertFalse(summary.rateIsImplicit)
        assertEquals(30, summary.remainingInstallments)
        assertAbout(537_331, summary.residualPrincipal)
        assertEquals(Money(19_333 * 30), summary.residualTotalCost, "Rate rimanenti × rata")
        assertEquals(summary.residualTotalCost - summary.residualPrincipal, summary.residualInterest)
        assertEquals(LocalDate.of(2027, 1, 15), summary.nextDueDate)
        assertEquals(LocalDate.of(2029, 6, 15), summary.estimatedPayoffDate)

        val implicit = LoanAnalyzer.summarize(terms.copy(tanBps = null), LoanProgress(paidInstallments = 30))
        assertTrue(implicit.rateIsImplicit)
        assertAbout(537_331, implicit.residualPrincipal, tolerance = 500)
    }

    @Test
    fun `versamenti extra e debito residuo da estratto conto accorciano il piano`() {
        val withExtra = LoanAnalyzer.summarize(terms, LoanProgress(paidInstallments = 30, extraPaid = Money(200_000)))
        assertAbout(337_331, withExtra.residualPrincipal)
        assertEquals(19, withExtra.remainingInstallments)
        assertEquals(LocalDate.of(2028, 7, 15), withExtra.estimatedPayoffDate)

        // Estratto conto al 01/11/2026: 5.000 € di debito residuo.
        val statement = LoanAnalyzer.summarize(
            terms,
            LoanProgress(paidInstallments = 30, statementResidual = Money(500_000), statementDate = LocalDate.of(2026, 11, 1)),
        )
        // Dopo l'estratto conto sono passate le rate del 15/11 e del 15/12: 5.000 × 1,005² − 193,33 × 2,005.
        assertAbout(466_249, statement.residualPrincipal)

        val paidOff = LoanAnalyzer.summarize(terms, LoanProgress(paidInstallments = 60))
        assertEquals(0, paidOff.remainingInstallments)
        assertNull(paidOff.nextDueDate)
    }

    @Test
    fun `simulatore di estinzione anticipata`() {
        val residual = Amortization.residual(terms.principal, rate, terms.installment, 30)
        val result = assertNotNull(EarlyRepayment.simulate(residual, rate, terms.installment, oneOff = Money(200_000), feeBps = 100))
        assertEquals(30, result.baseMonths)
        assertEquals(19, result.newMonths)
        assertEquals(11, result.monthsSaved)
        assertAbout(42_659, result.baseInterest, tolerance = 300)
        assertTrue(result.interestSaved.isPositive && result.newInterest < result.baseInterest)
        assertEquals(Money(2_000), result.fee, "1 % dei 2.000 € rimborsati prima")
        assertEquals(result.interestSaved - result.fee, result.netSaving)

        val monthly = assertNotNull(EarlyRepayment.simulate(residual, rate, terms.installment, monthlyExtra = Money(10_000), feeBps = 0))
        assertTrue(monthly.newMonths < 30 && monthly.fee.isZero)
        assertTrue(monthly.prepaid.isPositive && monthly.prepaid <= residual)

        // Penale oltre il limite di legge ridotta: 0,5 % se mancano al massimo 12 mesi.
        val short = assertNotNull(EarlyRepayment.simulate(Money(100_000), rate, Money(10_000), oneOff = Money(50_000), feeBps = 300))
        assertTrue(short.baseMonths <= 12)
        assertEquals(Money(250), short.fee)
    }

    @Test
    fun `rata che non copre gli interessi`() {
        val monthly1pct = BigDecimal("0.01")
        assertNull(Amortization.simulate(Money(10_000_000), monthly1pct, Money(50_000)))
        assertNull(EarlyRepayment.simulate(Money(10_000_000), monthly1pct, Money(50_000), oneOff = Money(1_000)))
    }

    @Test
    fun `mesi per azzerare i debiti, prima il Fondo poi i finanziamenti`() {
        assertEquals(0, DebtPayoff.monthsToDebtFree(DebtPosition(Money.ZERO, emptyList()), Money.ZERO))
        assertEquals(4, DebtPayoff.monthsToDebtFree(DebtPosition(Money(100_000), emptyList()), Money(25_000)))
        assertNull(DebtPayoff.monthsToDebtFree(DebtPosition(Money(100_000), emptyList()), Money.ZERO), "Senza extra il Fondo non si reintegra")

        val zeroRateLoan = LoanBalance(Money(100_000), BigDecimal.ZERO, Money(10_000))
        assertEquals(10, DebtPayoff.monthsToDebtFree(DebtPosition(Money.ZERO, listOf(zeroRateLoan)), Money.ZERO))
        assertEquals(5, DebtPayoff.monthsToDebtFree(DebtPosition(Money.ZERO, listOf(zeroRateLoan)), Money(10_000)))
        // 300 € al Fondo, poi l'extra va sul finanziamento: 3 mesi + 4 mesi.
        assertEquals(7, DebtPayoff.monthsToDebtFree(DebtPosition(Money(30_000), listOf(zeroRateLoan)), Money(10_000)))

        val hopeless = LoanBalance(Money(10_000_000), BigDecimal("0.01"), Money(50_000))
        assertNull(DebtPayoff.monthsToDebtFree(DebtPosition(Money.ZERO, listOf(hopeless)), Money.ZERO))
    }
}
