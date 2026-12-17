package it.alessiobassetto.expenses.engine.ledger

import it.alessiobassetto.expenses.engine.model.InternalLoanStatus
import it.alessiobassetto.expenses.engine.money.Money

/** Calcoli sui prestiti presi dal Fondo Risparmio. */
object InternalLoans {

    fun status(principal: Money, repaid: Money): InternalLoanStatus = when {
        repaid >= principal -> InternalLoanStatus.SETTLED
        repaid.isPositive -> InternalLoanStatus.PARTIALLY_REPAID
        else -> InternalLoanStatus.OPEN
    }

    /** Quanto resta da reintegrare; mai negativo. */
    fun remaining(principal: Money, repaid: Money): Money =
        if (repaid >= principal) Money.ZERO else principal - repaid
}
