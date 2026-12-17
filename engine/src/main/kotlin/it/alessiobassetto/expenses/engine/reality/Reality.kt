package it.alessiobassetto.expenses.engine.reality

import it.alessiobassetto.expenses.engine.debt.DebtPayoff
import it.alessiobassetto.expenses.engine.debt.DebtPosition
import it.alessiobassetto.expenses.engine.goal.GoalPlan
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.money.sumOfMoney
import it.alessiobassetto.expenses.engine.text.SearchText
import java.math.BigInteger
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Una spesa, già unita alla sua categoria. */
data class SpendingEntry(
    val id: Long,
    val date: LocalDate,
    val amount: Money,
    val categoryId: Long,
    val categoryName: String,
    val categoryKey: CategoryKey?,
    val note: String,
    val isAvoidable: Boolean,
    val scheduledPaymentId: Long? = null,
    val externalLoanId: Long? = null,
) {
    /** Le spese pagate da un abbonamento, una scadenza o una rata non sono scelte del momento. */
    val isPlanned: Boolean get() = scheduledPaymentId != null || externalLoanId != null
}

/** Intervallo analizzato, estremi compresi. */
data class Window(val from: LocalDate, val to: LocalDate) {
    init {
        require(!to.isBefore(from)) { "Intervallo non valido" }
    }

    val days: Long get() = ChronoUnit.DAYS.between(from, to) + 1
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(from) && !date.isAfter(to)

    companion object {
        fun of(month: YearMonth) = Window(month.atDay(1), month.atEndOfMonth())

        /** Gli ultimi [days] giorni fino a [today] compreso. */
        fun lastDays(today: LocalDate, days: Long) = Window(today.minusDays(days - 1), today)
    }
}

data class CategoryRank(
    val categoryId: Long,
    val name: String,
    val key: CategoryKey?,
    val total: Money,
    val count: Int,
    val avoidable: Money,
    /** Quota sul totale speso, in punti base. */
    val shareBps: Int,
)

/** Motivo ricorrente: spese con la stessa nota (maiuscole e accenti non contano). */
data class ReasonRank(
    val label: String,
    val total: Money,
    val count: Int,
    val avoidableCount: Int,
    val avoidable: Money,
)

/** Piccola uscita ripetuta, trasformata in cifre annuali. */
data class MicroExpense(
    val label: String,
    val count: Int,
    val total: Money,
    val perDay: Money,
    val perMonth: Money,
    val perYear: Money,
)

data class MicroReport(val items: List<MicroExpense>, val threshold: Money, val windowDays: Long) {
    val totalPerYear: Money get() = items.sumOfMoney { it.perYear }
}

/** Spese evitabili e abbonamenti da disdire convertiti in giorni lavorativi di stipendio. */
data class SalaryDaysBurned(
    val dailyWage: Money,
    val avoidable: Money,
    val uselessSubscriptions: Money,
    /** In decimi di giorno: 25 = 2,5 giorni. */
    val avoidableTenths: Int,
    val subscriptionTenths: Int,
) {
    val totalTenths: Int get() = avoidableTenths + subscriptionTenths
}

enum class Tone { GOOD, WARNING, BAD }

data class MonthlyVerdict(
    val month: YearMonth,
    /** Variazione netta del Fondo nel mese: quota fissa + extra − prelievi. */
    val actualSaving: Money,
    /** Quanto servirebbe al mese per arrivare all'obiettivo nei tempi; null senza scadenza. */
    val requiredSaving: Money?,
    /** Mesi di ritardo (positivi) o di anticipo (negativi) rispetto alla scadenza dell'obiettivo. */
    val goalSlipMonths: Int?,
    /** Mesi per arrivare all'obiettivo a questo ritmo; null se a questo ritmo non ci arrivi mai. */
    val monthsToGoalAtPace: Int?,
    val goalReached: Boolean,
    val plannedDebtRepayment: Money?,
    val actualDebtRepayment: Money,
    val tone: Tone,
    val lines: List<String>,
)

enum class LeverKind { CANCEL_SUBSCRIPTIONS, CUT_AVOIDABLE, HALVE_OUT_FUN }

data class Lever(
    val kind: LeverKind,
    val monthly: Money,
    val yearly: Money,
    /** Mesi prima in cui azzeri i debiti; null se non hai debiti o non cambia nulla. */
    val monthsEarlier: Int?,
    /** Stipendi per azzerare i debiti con questa leva (null = mai, 0 = niente debiti). */
    val debtFreeMonths: Int?,
    val detail: String,
)

data class LeverReport(
    val levers: List<Lever>,
    val totalYearly: Money,
    /** Tutte le leve insieme. */
    val combinedMonthsEarlier: Int?,
    val baseDebtFreeMonths: Int?,
)

/** Un abbonamento segnato "da disdire". */
data class CancelCandidate(val scheduledPaymentId: Long, val name: String, val yearlyCost: Money)

data class MistakeFilter(
    val categoryId: Long? = null,
    val query: String = "",
    val from: LocalDate? = null,
    val to: LocalDate? = null,
)

data class MistakeWall(val items: List<SpendingEntry>, val total: Money, val byCategory: List<CategoryRank>) {
    val count: Int get() = items.size
}

/** "Dura Realtà": i numeri veri, senza filtri. */
object RealityEngine {

    val DEFAULT_MICRO_THRESHOLD = Money(1_000)
    const val MIN_MICRO_OCCURRENCES = 3
    const val MIN_REASON_OCCURRENCES = 2
    private const val FULL_BPS = 10_000L
    private const val DAYS_PER_YEAR = 365L

    // ---------- Dove butto davvero i soldi ----------

    fun categoryRanking(entries: List<SpendingEntry>): List<CategoryRank> {
        val total = entries.sumOfMoney { it.amount }
        return entries.groupBy { it.categoryId }.map { (id, list) ->
            val sum = list.sumOfMoney { it.amount }
            CategoryRank(
                categoryId = id,
                name = list.first().categoryName,
                key = list.first().categoryKey,
                total = sum,
                count = list.size,
                avoidable = list.filter { it.isAvoidable }.sumOfMoney { it.amount },
                shareBps = bps(sum, total),
            )
        }.sortedWith(compareByDescending<CategoryRank> { it.total }.thenBy { it.name })
    }

    /** Motivi ricorrenti (note uguali almeno due volte) o segnati come evitabili, dal più costoso. */
    fun reasonRanking(entries: List<SpendingEntry>, limit: Int = 10): List<ReasonRank> =
        entries.filter { it.note.isNotBlank() }
            .groupBy { SearchText.normalize(it.note) }
            .filterValues { list -> list.size >= MIN_REASON_OCCURRENCES || list.any { it.isAvoidable } }
            .values.map { list ->
                val avoidable = list.filter { it.isAvoidable }
                ReasonRank(
                    label = list.maxBy { it.date }.note.trim(),
                    total = list.sumOfMoney { it.amount },
                    count = list.size,
                    avoidableCount = avoidable.size,
                    avoidable = avoidable.sumOfMoney { it.amount },
                )
            }
            .sortedWith(compareByDescending<ReasonRank> { it.total }.thenBy { it.label })
            .take(limit)

    // ---------- Micro-spese ----------

    /**
     * Spese fino a [threshold] ripetute almeno 3 volte nell'intervallo, raggruppate per nota
     * (o per categoria se la nota manca), proiettate su un anno.
     */
    fun microExpenses(entries: List<SpendingEntry>, window: Window, threshold: Money = DEFAULT_MICRO_THRESHOLD): MicroReport {
        val days = window.days
        val items = entries
            .filter { it.date in window && !it.isPlanned && it.amount <= threshold }
            .groupBy { if (it.note.isBlank()) "#${it.categoryId}" else SearchText.normalize(it.note) }
            .values.filter { it.size >= MIN_MICRO_OCCURRENCES }
            .map { list ->
                val total = list.sumOfMoney { it.amount }
                val perYear = total.scaled(DAYS_PER_YEAR, days)
                MicroExpense(
                    label = list.filter { it.note.isNotBlank() }.maxByOrNull { it.date }?.note?.trim() ?: list.first().categoryName,
                    count = list.size,
                    total = total,
                    perDay = total.scaled(1, days),
                    perMonth = perYear.scaled(1, 12),
                    perYear = perYear,
                )
            }
            .sortedWith(compareByDescending<MicroExpense> { it.perYear }.thenBy { it.label })
        return MicroReport(items, threshold, days)
    }

    // ---------- Giorni di stipendio bruciati ----------

    /** Null se manca lo stipendio nominale. [workingDays] = giorni lavorativi del mese. */
    fun salaryDaysBurned(nominalSalary: Money, workingDays: Int, avoidable: Money, uselessSubscriptions: Money): SalaryDaysBurned? {
        if (!nominalSalary.isPositive || workingDays <= 0) return null
        fun tenths(amount: Money): Int =
            amount.cents.coerceAtLeast(0).toBigInteger()
                .multiply(BigInteger.valueOf(workingDays * 10L))
                .toBigDecimal()
                .divide(nominalSalary.cents.toBigDecimal(), 0, RoundingMode.HALF_UP)
                .toInt()
        return SalaryDaysBurned(
            dailyWage = nominalSalary.scaled(1, workingDays.toLong()),
            avoidable = avoidable,
            uselessSubscriptions = uselessSubscriptions,
            avoidableTenths = tenths(avoidable),
            subscriptionTenths = tenths(uselessSubscriptions),
        )
    }

    // ---------- Verdetto mensile ----------

    fun verdict(
        month: YearMonth,
        savingsNetChange: Money,
        goal: GoalPlan?,
        plannedDebtRepayment: Money?,
        actualDebtRepayment: Money,
    ): MonthlyVerdict {
        val lines = mutableListOf<String>()
        val pace = savingsNetChange
        when {
            pace.isNegative -> lines += "Questo mese il Fondo è sceso di ${(-pace)}: stai andando indietro."
            pace.isZero -> lines += "Questo mese non hai messo da parte nulla."
        }

        var required: Money? = null
        var slip: Int? = null
        var monthsAtPace: Int? = null
        val reached = goal?.reached == true
        var goalBehind = false
        if (goal != null && !reached) {
            monthsAtPace = if (pace.isPositive) ceilDiv(goal.remaining.cents, pace.cents) else null
            val quotas = goal.remainingQuotas
            if (quotas != null) {
                required = if (quotas > 0) goal.remaining.scaled(1, quotas.toLong(), RoundingMode.UP) else goal.remaining
                slip = monthsAtPace?.let { it - quotas }
                goalBehind = pace < required
                lines += when {
                    monthsAtPace == null ->
                        "Al ritmo attuale non ti avvicini all'obiettivo: servono $required al mese."
                    goalBehind ->
                        "Al ritmo attuale risparmi $pace invece dei $required necessari: slitti di ${months(slip!!)} rispetto al tuo obiettivo."
                    slip != null && slip < 0 ->
                        "Risparmi $pace al mese, ne servono $required: sei in anticipo di ${months(-slip)} sull'obiettivo."
                    else -> "Risparmi $pace al mese, ne servono $required: sei in linea con l'obiettivo."
                }
            } else {
                goalBehind = monthsAtPace == null
                lines += if (monthsAtPace == null) {
                    "Al ritmo attuale non raggiungerai mai l'obiettivo."
                } else {
                    "Al ritmo attuale raggiungi l'obiettivo in ${months(monthsAtPace)}."
                }
            }
        } else if (reached) {
            lines += "Obiettivo raggiunto: ora non toccare il Fondo."
        }

        val debtBehind = plannedDebtRepayment != null && actualDebtRepayment < plannedDebtRepayment
        if (plannedDebtRepayment != null && plannedDebtRepayment.isPositive) {
            lines += if (debtBehind) {
                "Sul piano rientro debiti hai versato $actualDebtRepayment invece di $plannedDebtRepayment: mancano ${plannedDebtRepayment - actualDebtRepayment}."
            } else {
                "Piano rientro debiti rispettato: $actualDebtRepayment versati."
            }
        }

        val tone = when {
            pace.isNegative || (goalBehind && debtBehind) -> Tone.BAD
            goalBehind || debtBehind || pace.isZero -> Tone.WARNING
            else -> Tone.GOOD
        }
        return MonthlyVerdict(
            month, pace, required, slip, monthsAtPace, reached, plannedDebtRepayment, actualDebtRepayment, tone, lines,
        )
    }

    // ---------- Leve di risparmio ----------

    /**
     * Dove tagliare per primo, con gli euro all'anno recuperati e quanti mesi prima azzeri i debiti
     * mettendo il risparmio sui debiti, oltre a [currentMonthlyDebtExtra] che già versi.
     * Niente doppi conteggi: le spese degli abbonamenti da disdire non entrano negli evitabili,
     * e il taglio di "Fuori casa & Svago" riguarda solo le spese non evitabili.
     */
    fun levers(
        entries: List<SpendingEntry>,
        window: Window,
        toCancel: List<CancelCandidate>,
        debts: DebtPosition,
        currentMonthlyDebtExtra: Money = Money.ZERO,
    ): LeverReport {
        val days = window.days
        val inWindow = entries.filter { it.date in window }
        val cancelIds = toCancel.map { it.scheduledPaymentId }.toSet()
        val base = DebtPayoff.monthsToDebtFree(debts, currentMonthlyDebtExtra)

        fun lever(kind: LeverKind, yearly: Money, detail: String): Lever {
            val monthly = yearly.scaled(1, 12, RoundingMode.DOWN)
            val after = if (debts.isDebtFree) 0 else DebtPayoff.monthsToDebtFree(debts, currentMonthlyDebtExtra + monthly)
            return Lever(kind, monthly, yearly, earlier(base, after), after, detail)
        }

        val levers = mutableListOf<Lever>()
        if (toCancel.isNotEmpty()) {
            val names = toCancel.sortedByDescending { it.yearlyCost }.joinToString(", ") { it.name }
            levers += lever(LeverKind.CANCEL_SUBSCRIPTIONS, toCancel.sumOfMoney { it.yearlyCost }, names)
        }
        val avoidable = inWindow.filter { it.isAvoidable && it.scheduledPaymentId !in cancelIds }
        if (avoidable.isNotEmpty()) {
            levers += lever(LeverKind.CUT_AVOIDABLE, avoidable.sumOfMoney { it.amount }.scaled(DAYS_PER_YEAR, days), "${avoidable.size} spese evitabili")
        }
        val outFun = inWindow.filter { it.categoryKey == CategoryKey.OUT_FUN && !it.isAvoidable && it.scheduledPaymentId !in cancelIds }
        if (outFun.isNotEmpty()) {
            val half = outFun.sumOfMoney { it.amount }.scaled(DAYS_PER_YEAR, days * 2)
            levers += lever(LeverKind.HALVE_OUT_FUN, half, outFun.first().categoryName)
        }
        val sorted = levers.filter { it.yearly.isPositive }.sortedByDescending { it.yearly }
        val totalYearly = sorted.sumOfMoney { it.yearly }
        val combinedAfter = if (debts.isDebtFree) 0 else {
            DebtPayoff.monthsToDebtFree(debts, currentMonthlyDebtExtra + sorted.sumOfMoney { it.monthly })
        }
        return LeverReport(sorted, totalYearly, earlier(base, combinedAfter), base)
    }

    // ---------- Muro degli Errori ----------

    fun mistakeWall(entries: List<SpendingEntry>, filter: MistakeFilter = MistakeFilter()): MistakeWall {
        val query = SearchText.normalize(filter.query)
        val items = entries.filter { e ->
            e.isAvoidable &&
                (filter.categoryId == null || e.categoryId == filter.categoryId) &&
                (filter.from == null || !e.date.isBefore(filter.from)) &&
                (filter.to == null || !e.date.isAfter(filter.to)) &&
                (query.isEmpty() || SearchText.normalize(e.note).contains(query) || SearchText.normalize(e.categoryName).contains(query))
        }.sortedWith(compareByDescending<SpendingEntry> { it.date }.thenByDescending { it.id })
        return MistakeWall(items, items.sumOfMoney { it.amount }, categoryRanking(items))
    }

    // ---------- Utilità ----------

    fun months(n: Int): String = if (n == 1) "1 mese" else "$n mesi"

    private fun earlier(base: Int?, after: Int?): Int? = when {
        base == null || after == null -> null
        base - after > 0 -> base - after
        else -> null
    }

    private fun ceilDiv(a: Long, b: Long): Int = ((a + b - 1) / b).toInt()

    private fun bps(part: Money, whole: Money): Int =
        if (!whole.isPositive) 0 else (part.cents.toBigInteger() * FULL_BPS.toBigInteger() / whole.cents.toBigInteger()).toInt()
}
