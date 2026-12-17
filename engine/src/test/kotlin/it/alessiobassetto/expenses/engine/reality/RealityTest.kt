package it.alessiobassetto.expenses.engine.reality

import it.alessiobassetto.expenses.engine.calendar.ItalianCalendar
import it.alessiobassetto.expenses.engine.calendar.Paydays
import it.alessiobassetto.expenses.engine.debt.DebtPosition
import it.alessiobassetto.expenses.engine.debt.LoanBalance
import it.alessiobassetto.expenses.engine.goal.GoalInput
import it.alessiobassetto.expenses.engine.goal.GoalPlanner
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.money.Money
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RealityTest {

    private val november = YearMonth.of(2026, 11)
    private val window = Window.of(november)
    private fun nov(day: Int) = LocalDate.of(2026, 11, day)
    private fun String.plain() = replace('\u00A0', ' ')

    private var nextId = 1L
    private fun spend(
        day: Int, cents: Long, key: CategoryKey, note: String, avoidable: Boolean = false,
        scheduled: Long? = null, loan: Long? = null,
    ) = SpendingEntry(nextId++, nov(day), Money(cents), key.ordinal + 1L, key.defaultName, key, note, avoidable, scheduled, loan)

    private val entries: List<SpendingEntry> = buildList {
        val barNotes = listOf("Bar", "bar", "BAR ")
        (1..30).forEach { add(spend(it, 350, CategoryKey.OUT_FUN, if (it == 30) "Bar" else barNotes[it % 3])) }
        listOf(3, 10, 17, 24).forEach { add(spend(it, 990, CategoryKey.OUT_FUN, "Delivery", avoidable = true)) }
        listOf(2, 9, 16, 23).forEach { add(spend(it, 8_500, CategoryKey.GROCERIES, "Supermercato")) }
        add(spend(14, 4_500, CategoryKey.OUT_FUN, "Cena con amici"))
        add(spend(30, 1_299, CategoryKey.SUBSCRIPTIONS, "Streaming", scheduled = 10))
        add(spend(15, 19_333, CategoryKey.DEBTS, "Rata Auto", loan = 1))
        add(spend(20, 4_200, CategoryKey.TRANSPORT, "Multa parcheggio", avoidable = true))
        add(spend(5, 600, CategoryKey.MISC, "Sigarette"))
        add(spend(6, 600, CategoryKey.MISC, "sigarette"))
    }

    @Test
    fun `classifica delle macro-categorie`() {
        val ranking = RealityEngine.categoryRanking(entries)
        assertEquals(
            listOf(CategoryKey.GROCERIES, CategoryKey.DEBTS, CategoryKey.OUT_FUN, CategoryKey.TRANSPORT, CategoryKey.SUBSCRIPTIONS, CategoryKey.MISC),
            ranking.map { it.key },
        )
        val outFun = ranking.single { it.key == CategoryKey.OUT_FUN }
        assertEquals(Money(18_960), outFun.total)
        assertEquals(35, outFun.count)
        assertEquals(Money(3_960), outFun.avoidable)
        assertEquals(4_304, ranking.first().shareBps, "340 € su 789,92 €")
        assertEquals("Spesa & Alimentari: 340,00 € (43,04 % del totale)", RealityText.rank(ranking.first()).plain())
    }

    @Test
    fun `motivi ricorrenti dalle note e dal flag evitabile`() {
        val reasons = RealityEngine.reasonRanking(entries)
        assertEquals(listOf("Supermercato", "Bar", "Multa parcheggio", "Delivery", "sigarette"), reasons.map { it.label })
        val bar = reasons.single { it.label == "Bar" }
        assertEquals(30, bar.count, "Maiuscole e spazi non contano")
        assertEquals(Money(10_500), bar.total)
        val delivery = reasons.single { it.label == "Delivery" }
        assertEquals(4, delivery.avoidableCount)
        assertEquals(Money(3_960), delivery.avoidable)
    }

    @Test
    fun `micro-spese annualizzate`() {
        val report = RealityEngine.microExpenses(entries, window)
        assertEquals(listOf("Bar", "Delivery"), report.items.map { it.label }, "Le sigarette sono solo 2, lo streaming è un abbonamento")
        val bar = report.items.first()
        assertEquals(Money(350), bar.perDay)
        assertEquals(Money(127_750), bar.perYear)
        assertEquals(Money(10_646), bar.perMonth)
        assertEquals("3,50 €/giorno in bar = 1.277,50 € buttati l'anno", RealityText.micro(bar).plain())
        assertEquals(Money(48_180), report.items[1].perYear)
        assertEquals(Money(175_930), report.totalPerYear)
        assertEquals("Le micro-spese sotto 10,00 € ti costano 1.759,30 € l'anno.", RealityText.microSummary(report)!!.plain())

        val lowThreshold = RealityEngine.microExpenses(entries, window, threshold = Money(500))
        assertEquals(listOf("Bar"), lowThreshold.items.map { it.label })
        assertNull(RealityText.microSummary(RealityEngine.microExpenses(emptyList(), window)))
    }

    @Test
    fun `giorni di stipendio bruciati`() {
        val workingDays = ItalianCalendar().workingDays(november)
        assertEquals(21, workingDays)
        val burned = assertNotNull(RealityEngine.salaryDaysBurned(Money(180_000), workingDays, avoidable = Money(8_160), uselessSubscriptions = Money(1_299)))
        assertEquals(Money(8_571), burned.dailyWage)
        assertEquals(10, burned.avoidableTenths)
        assertEquals(2, burned.subscriptionTenths)
        assertEquals(
            "Questo mese hai lavorato 1,2 giorni solo per pagare errori e abbonamenti inutili (1,0 in spese evitabili e 0,2 in abbonamenti da disdire).",
            RealityText.salaryDays(burned),
        )
        assertNull(RealityEngine.salaryDaysBurned(Money.ZERO, 21, Money(100), Money.ZERO))
        val none = RealityEngine.salaryDaysBurned(Money(180_000), 21, Money.ZERO, Money.ZERO)!!
        assertTrue(RealityText.salaryDays(none).startsWith("Questo mese non hai bruciato"))
    }

    @Test
    fun `verdetto mensile crudo`() {
        val today = LocalDate.of(2026, 12, 17)
        val paydays = Paydays(ItalianCalendar())
        val goal = GoalPlanner.plan(
            GoalInput(Money(1_000_000), LocalDate.of(2027, 12, 31), Money(200_000), Money(50_000), Money(30_000), false),
            today, paydays,
        )

        val late = RealityEngine.verdict(november, Money(30_000), goal, plannedDebtRepayment = Money(36_000), actualDebtRepayment = Money(20_000))
        assertEquals(Money(61_539), late.requiredSaving)
        assertEquals(27, late.monthsToGoalAtPace)
        assertEquals(14, late.goalSlipMonths)
        assertEquals(Tone.BAD, late.tone)
        assertEquals(
            listOf(
                "Al ritmo attuale risparmi 300,00 € invece dei 615,39 € necessari: slitti di 14 mesi rispetto al tuo obiettivo.",
                "Sul piano rientro debiti hai versato 200,00 € invece di 360,00 €: mancano 160,00 €.",
            ),
            late.lines.map { it.plain() },
        )

        val early = RealityEngine.verdict(november, Money(70_000), goal, Money(36_000), Money(36_000))
        assertEquals(-1, early.goalSlipMonths)
        assertEquals(Tone.GOOD, early.tone)
        assertEquals("Risparmi 700,00 € al mese, ne servono 615,39 €: sei in anticipo di 1 mese sull'obiettivo.", early.lines.first().plain())

        val backwards = RealityEngine.verdict(november, Money(-5_000), goal, null, Money.ZERO)
        assertEquals(Tone.BAD, backwards.tone)
        assertNull(backwards.monthsToGoalAtPace)
        assertEquals(
            listOf(
                "Questo mese il Fondo è sceso di 50,00 €: stai andando indietro.",
                "Al ritmo attuale non ti avvicini all'obiettivo: servono 615,39 € al mese.",
            ),
            backwards.lines.map { it.plain() },
        )

        val openGoal = GoalPlanner.plan(GoalInput(Money(1_000_000), null, Money(200_000), Money.ZERO, Money(30_000), false), today, paydays)
        val noDate = RealityEngine.verdict(november, Money(30_000), openGoal, null, Money.ZERO)
        assertEquals(listOf("Al ritmo attuale raggiungi l'obiettivo in 27 mesi."), noDate.lines)
        assertEquals(Tone.GOOD, noDate.tone)

        val idle = RealityEngine.verdict(november, Money.ZERO, null, null, Money.ZERO)
        assertEquals(Tone.WARNING, idle.tone)
        assertEquals(listOf("Questo mese non hai messo da parte nulla."), idle.lines)
    }

    @Test
    fun `leve di risparmio senza doppi conteggi`() {
        val debts = DebtPosition(Money(40_000), listOf(LoanBalance(Money(300_000), BigDecimal("0.005"), Money(19_333))))
        val toCancel = listOf(CancelCandidate(10, "Streaming", Money(15_588)))
        val report = RealityEngine.levers(entries, window, toCancel, debts, currentMonthlyDebtExtra = Money(10_000))

        assertEquals(listOf(LeverKind.CUT_AVOIDABLE, LeverKind.HALVE_OUT_FUN, LeverKind.CANCEL_SUBSCRIPTIONS), report.levers.map { it.kind })
        val (avoidable, outFun, cancel) = report.levers
        assertEquals(Money(99_280), avoidable.yearly, "81,60 € in 30 giorni")
        assertEquals(Money(91_250), outFun.yearly, "Metà di 150 € (bar e cena, non evitabili)")
        assertEquals(Money(15_588), cancel.yearly)
        assertEquals(Money(1_299), cancel.monthly)
        assertEquals(Money(206_118), report.totalYearly)

        val base = assertNotNull(report.baseDebtFreeMonths)
        listOf(avoidable, outFun).forEach { lever ->
            val earlier = assertNotNull(lever.monthsEarlier, lever.kind.name)
            assertEquals(base - earlier, lever.debtFreeMonths)
        }
        assertNull(cancel.monthsEarlier, "12,99 € al mese non anticipano di un mese intero")
        assertEquals(base, cancel.debtFreeMonths)
        assertTrue(report.combinedMonthsEarlier!! > avoidable.monthsEarlier!!)
        assertEquals(
            "Elimina le spese evitabili: recuperi 992,80 € l'anno e azzeri i debiti ${RealityEngine.months(avoidable.monthsEarlier)} prima.",
            RealityText.lever(avoidable).plain(),
        )

        val debtFree = RealityEngine.levers(entries, window, toCancel, DebtPosition(Money.ZERO, emptyList()))
        assertTrue(debtFree.levers.all { it.monthsEarlier == null && it.debtFreeMonths == 0 })
        assertEquals("Disdici Streaming: recuperi 155,88 € l'anno.", RealityText.lever(debtFree.levers.last()).plain())
    }

    @Test
    fun `muro degli errori filtrabile`() {
        val wall = RealityEngine.mistakeWall(entries)
        assertEquals(5, wall.count)
        assertEquals(Money(8_160), wall.total)
        assertEquals(nov(24), wall.items.first().date, "Dal più recente")
        assertEquals(listOf(CategoryKey.TRANSPORT, CategoryKey.OUT_FUN), wall.byCategory.map { it.key })

        assertEquals(listOf("Multa parcheggio"), RealityEngine.mistakeWall(entries, MistakeFilter(query = "MULTA")).items.map { it.note })
        assertEquals(4, RealityEngine.mistakeWall(entries, MistakeFilter(categoryId = CategoryKey.OUT_FUN.ordinal + 1L)).count)
        assertEquals(3, RealityEngine.mistakeWall(entries, MistakeFilter(from = nov(10), to = nov(20))).count, "Consegne del 10 e del 17, multa del 20")
        assertEquals(4, RealityEngine.mistakeWall(entries, MistakeFilter(query = "fuori casa")).count, "Cerca anche nel nome della categoria")
    }
}
