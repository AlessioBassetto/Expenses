package it.alessiobassetto.expenses.engine.money

/**
 * Stato del tastierino "a riempimento da destra" dell'inserimento rapido.
 * Si digitano solo cifre: 1 → 0,01 €; 3, 5, 0 → 3,50 €. Nessuna virgola da cercare.
 */
data class AmountInput(val cents: Long = 0) {

    init {
        require(cents in 0..MAX_CENTS) { "Importo fuori intervallo: $cents" }
    }

    val money: Money get() = Money(cents)
    val isEmpty: Boolean get() = cents == 0L

    /** Aggiunge una cifra a destra; oltre il massimo la cifra viene ignorata. */
    fun appendDigit(digit: Int): AmountInput {
        require(digit in 0..9) { "Cifra non valida: $digit" }
        if (cents == 0L && digit == 0) return this
        val next = cents * 10 + digit
        return if (next > MAX_CENTS) this else AmountInput(next)
    }

    /** Tasto "00": comodo per gli importi tondi (5 → 00 → 5,00 €). */
    fun appendDoubleZero(): AmountInput {
        if (cents == 0L) return this
        val next = cents * 100
        return if (next > MAX_CENTS) this else AmountInput(next)
    }

    fun backspace(): AmountInput = AmountInput(cents / 10)

    fun clear(): AmountInput = AmountInput(0)

    companion object {
        /** 9.999.999,99 €: nove cifre bastano per qualsiasi spesa personale. */
        const val MAX_CENTS = 999_999_999L

        fun of(money: Money): AmountInput = AmountInput(money.cents.coerceIn(0, MAX_CENTS))
    }
}
