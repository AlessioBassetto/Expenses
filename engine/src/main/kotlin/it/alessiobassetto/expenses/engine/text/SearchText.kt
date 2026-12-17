package it.alessiobassetto.expenses.engine.text

import java.text.Normalizer
import java.util.Locale

/**
 * Testo normalizzato per la ricerca: minuscolo e senza accenti.
 * Così "caffe", "CAFFÈ" e "Caffè" si trovano a vicenda.
 */
object SearchText {
    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .replace(SPACES, " ")
            .trim()
}
