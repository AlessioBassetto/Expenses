package it.alessiobassetto.expenses.ui.common

import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.engine.alerts.AlertEngine
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Testi in italiano usati da più schermate. */
object Fmt {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY_NAMES = arrayOf("lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica")
    private val MONTHS = arrayOf(
        "gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno",
        "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre",
    )

    fun money(value: Money, showPlus: Boolean = false): String = ItalianFormat.money(value, showPlus)
    fun money(cents: Long, showPlus: Boolean = false): String = money(Money(cents), showPlus)

    /** Importo oppure "••• €" quando va nascosto. */
    fun moneyOrHidden(value: Money, hidden: Boolean): String = if (hidden) "•••${ItalianFormat.NBSP}€" else money(value)

    /** Per i campi di testo: "12,50" senza simbolo, vuoto se zero. */
    fun moneyInput(value: Money?): String = if (value == null || value.isZero) "" else ItalianFormat.moneyPlain(value)

    fun date(value: LocalDate): String = ItalianFormat.date(value)
    fun time(value: LocalDateTime): String = value.format(TIME)

    fun dateTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val local = LocalDateTime.ofInstant(instant, zone)
        return "${date(local.toLocalDate())} ${time(local)}"
    }

    /** "Oggi", "Ieri", "Domani" oppure "lun 15/12/2026". */
    fun relativeDay(value: LocalDate, today: LocalDate): String = when (value) {
        today -> "Oggi"
        today.minusDays(1) -> "Ieri"
        today.plusDays(1) -> "Domani"
        else -> "${dayShort(value.dayOfWeek)} ${date(value)}"
    }

    fun dayShort(day: DayOfWeek): String = DAY_NAMES[day.value - 1].take(3)
    fun dayName(day: DayOfWeek): String = DAY_NAMES[day.value - 1]

    fun monthName(month: Int): String = MONTHS[month - 1]

    /** "dicembre 2026". */
    fun month(value: YearMonth): String = AlertEngine.monthName(value)

    /** "Dicembre 2026". */
    fun monthTitle(value: YearMonth): String = month(value).replaceFirstChar { it.uppercase() }

    fun percent(bps: Int): String = ItalianFormat.percentBps(bps)

    fun months(count: Int): String = if (count == 1) "1 mese" else "$count mesi"

    /** "1 spesa", "3 spese": singolare o plurale secondo il numero. */
    fun count(n: Int, singular: String, plural: String): String = if (n == 1) "1 $singular" else "$n $plural"

    /** "2 anni e 3 mesi" per durate lunghe. */
    fun duration(months: Int): String {
        if (months < 12) return months(months)
        val years = months / 12
        val rest = months % 12
        val y = if (years == 1) "1 anno" else "$years anni"
        return if (rest == 0) y else "$y e ${months(rest)}"
    }

    fun days(count: Long): String = if (count == 1L) "1 giorno" else "$count giorni"

    fun paymentMethod(method: PaymentMethod): String = when (method) {
        PaymentMethod.CASH -> "Contanti"
        PaymentMethod.CARD -> "Carta"
        PaymentMethod.ACCOUNT -> "Conto"
    }

    fun incomeType(type: IncomeType): String = when (type) {
        IncomeType.SALARY -> "Stipendio"
        IncomeType.OVERTIME -> "Straordinari"
        IncomeType.THIRTEENTH -> "Tredicesima"
        IncomeType.FOURTEENTH -> "Quattordicesima"
        IncomeType.BONUS -> "Bonus"
        IncomeType.REFUND -> "Rimborso"
        IncomeType.OTHER -> "Altra entrata"
    }

    /** "ogni mese", "ogni 3 mesi", "una tantum". */
    fun period(unit: PeriodUnit?, count: Int?): String {
        if (unit == null) return "una tantum"
        val n = count ?: 1
        return when (unit) {
            PeriodUnit.DAY -> if (n == 1) "ogni giorno" else "ogni $n giorni"
            PeriodUnit.WEEK -> if (n == 1) "ogni settimana" else "ogni $n settimane"
            PeriodUnit.MONTH -> when (n) {
                1 -> "ogni mese"
                2 -> "ogni 2 mesi"
                3 -> "ogni trimestre"
                6 -> "ogni semestre"
                12 -> "ogni anno"
                else -> "ogni $n mesi"
            }
            PeriodUnit.YEAR -> if (n == 1) "ogni anno" else "ogni $n anni"
        }
    }
}

/** Icona delle categorie: emoji, leggibili anche nel widget e senza librerie di icone. */
object CategoryIcons {
    private val SYSTEM = mapOf(
        "home" to "🏠", "cart" to "🛒", "fun" to "🍹", "car" to "🚗",
        "repeat" to "🔁", "health" to "💊", "debt" to "💳", "misc" to "🎲",
    )

    /** Emoji tra cui scegliere per una categoria personalizzata. */
    val CHOICES = listOf("🐶", "👶", "🎁", "📚", "✈️", "🏋️", "🎮", "👕", "💼", "🔧", "☕", "🍕", "⛽", "🎓", "💡", "📱")

    fun emoji(iconKey: String): String = SYSTEM[iconKey] ?: iconKey.takeIf { it.isNotBlank() && it.length <= 8 } ?: "•"
    fun emoji(category: CategoryEntity?): String = category?.let { emoji(it.iconKey) } ?: "•"
}

/** Colore "#RRGGBB" → intero ARGB. */
fun parseHexColor(hex: String, fallback: Long = 0xFF9E9E9E): Long =
    runCatching {
        val clean = hex.removePrefix("#")
        when (clean.length) {
            6 -> 0xFF000000 or clean.toLong(16)
            8 -> clean.toLong(16)
            else -> fallback
        }
    }.getOrDefault(fallback)

/** Istante di un pagamento registrato a [date]: adesso se è oggi, altrimenti mezzogiorno di quel giorno. */
fun paymentInstant(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant {
    val time = if (date == LocalDate.now(zone)) java.time.LocalTime.now(zone) else java.time.LocalTime.NOON
    return date.atTime(time).atZone(zone).toInstant()
}
