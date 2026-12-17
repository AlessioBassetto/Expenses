package it.alessiobassetto.expenses.engine.text

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SearchTextTest {

    @Test
    fun `minuscole e senza accenti`() {
        assertEquals("caffe al bar", SearchText.normalize("Caffè al BAR"))
        assertEquals("caffe", SearchText.normalize("CAFFÈ"))
        assertEquals("perche citta", SearchText.normalize("Perché   città"))
        // Accento scomposto (e + accento combinante) come alcune tastiere lo producono.
        assertEquals("caffe", SearchText.normalize("caffe\u0300"))
    }

    @Test
    fun `simboli e numeri restano`() {
        assertEquals("sconto 50% - 12,50 €", SearchText.normalize("Sconto 50% - 12,50 €"))
        assertEquals("", SearchText.normalize("   "))
    }
}
