package it.alessiobassetto.expenses.engine.money

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Formattazione e lettura in formato italiano: "1.234,50 €", "17/12/2026", "7,45 %".
 *
 * Implementata a mano invece di usare NumberFormat: il risultato non dipende
 * dalla versione dei dati di localizzazione del telefono o del PC.
 */
object ItalianFormat {

    /** Spazio non separabile: "12,50 €" non va mai a capo tra numero e simbolo. */
    const val NBSP = '\u00A0'

    private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /** "1.234,50 €"; con [showPlus] gli importi positivi diventano "+1.234,50 €". */
    fun money(value: Money, showPlus: Boolean = false): String =
        moneyPlain(value, showPlus) + NBSP + "€"

    /** "1.234,50" senza simbolo. */
    fun moneyPlain(value: Money, showPlus: Boolean = false): String {
        val cents = value.cents
        val sign = when {
            cents < 0 -> "-"
            cents > 0 && showPlus -> "+"
            else -> ""
        }
        // Long.MIN_VALUE non ha opposto: lo gestisce la stringa senza negare.
        val digits = if (cents == Long.MIN_VALUE) "9223372036854775808" else Math.abs(cents).toString()
        val padded = digits.padStart(3, '0')
        val euros = padded.dropLast(2)
        val decimals = padded.takeLast(2)
        return sign + groupThousands(euros) + "," + decimals
    }

    /** Punti base in percentuale: 745 → "7,45 %". */
    fun percentBps(bps: Int): String {
        val sign = if (bps < 0) "-" else ""
        val abs = Math.abs(bps.toLong())
        return "$sign${abs / 100},${(abs % 100).toString().padStart(2, '0')}$NBSP%"
    }

    fun date(value: LocalDate): String = value.format(DATE)

    /**
     * Legge un importo scritto a mano. Accetta "0,01", "12,5", "1.234,50", "1234",
     * "12.50", "€ 12,50", "-3,20". Restituisce null se il testo non è un importo valido
     * o ha più di due decimali.
     */
    fun parseMoney(text: String): Money? {
        var s = text.trim()
            .replace("€", "")
            .replace(NBSP.toString(), "")
            .replace(" ", "")
        if (s.isEmpty()) return null

        var negative = false
        if (s.startsWith("-")) {
            negative = true
            s = s.substring(1)
        } else if (s.startsWith("+")) {
            s = s.substring(1)
        }
        if (s.isEmpty() || s.any { it !in "0123456789.," }) return null

        val integerPart: String
        val decimalPart: String
        if (s.contains(',')) {
            if (s.count { it == ',' } > 1) return null
            val (intRaw, dec) = s.split(',')
            if (!isValidGrouping(intRaw, '.')) return null
            integerPart = intRaw.replace(".", "")
            decimalPart = dec
        } else if (s.contains('.')) {
            val dots = s.count { it == '.' }
            val afterLastDot = s.substringAfterLast('.')
            if (dots == 1 && afterLastDot.length in 1..2) {
                // "12.5" o "12.50": il punto è il separatore decimale.
                integerPart = s.substringBefore('.')
                decimalPart = afterLastDot
            } else {
                // "1.234" o "1.234.567": il punto separa le migliaia.
                if (!isValidGrouping(s, '.')) return null
                integerPart = s.replace(".", "")
                decimalPart = ""
            }
        } else {
            integerPart = s
            decimalPart = ""
        }

        if (decimalPart.length > 2) return null
        if (decimalPart.any { !it.isDigit() } || integerPart.any { !it.isDigit() }) return null
        if (integerPart.isEmpty() && decimalPart.isEmpty()) return null

        return try {
            val euros = if (integerPart.isEmpty()) 0L else integerPart.toLong()
            val cents = decimalPart.padEnd(2, '0').ifEmpty { "00" }.toLong()
            val total = Math.addExact(Math.multiplyExact(euros, 100L), cents)
            Money(if (negative) -total else total)
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun groupThousands(digits: String): String {
        val sb = StringBuilder()
        digits.forEachIndexed { index, c ->
            if (index > 0 && (digits.length - index) % 3 == 0) sb.append('.')
            sb.append(c)
        }
        return sb.toString()
    }

    /** "1.234.567" valido, "12.34" o "1.2345" no. Senza separatori è sempre valido. */
    private fun isValidGrouping(s: String, separator: Char): Boolean {
        if (!s.contains(separator)) return true
        val groups = s.split(separator)
        if (groups.first().isEmpty() || groups.first().length > 3) return false
        return groups.drop(1).all { it.length == 3 }
    }
}
