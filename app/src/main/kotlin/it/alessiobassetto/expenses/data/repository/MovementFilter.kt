package it.alessiobassetto.expenses.data.repository

import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.text.SearchText
import java.time.LocalDate
import java.time.YearMonth

/** Filtri di ricerca dei movimenti. Tutti opzionali e combinabili. */
data class MovementFilter(
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val kind: MovementKind? = null,
    val categoryId: Long? = null,
    val avoidableOnly: Boolean = false,
    /** Testo da cercare nelle note, senza distinzione tra maiuscole e minuscole. */
    val noteQuery: String? = null,
) {
    internal val fromOrMin: LocalDate get() = from ?: MIN_DATE
    internal val toOrMax: LocalDate get() = to ?: MAX_DATE

    /**
     * Testo normalizzato (minuscolo, senza accenti) e con %, _ e \ protetti:
     * "50%" cerca proprio "50%", non "50 seguito da qualsiasi cosa".
     */
    internal val escapedNoteQuery: String?
        get() = noteQuery?.let(SearchText::normalize)?.takeIf { it.isNotEmpty() }?.let(::escapeLike)

    companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1900, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)

        fun month(month: YearMonth): MovementFilter = MovementFilter(from = month.atDay(1), to = month.atEndOfMonth())

        internal fun escapeLike(text: String): String =
            text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }
}
