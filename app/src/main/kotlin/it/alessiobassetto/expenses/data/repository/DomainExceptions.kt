package it.alessiobassetto.expenses.data.repository

import it.alessiobassetto.expenses.engine.money.Money

/** Il Fondo Risparmio non contiene abbastanza per il prelievo richiesto. */
class InsufficientSavingsException(val available: Money, val requested: Money) :
    IllegalStateException("Nel Fondo Risparmio ci sono $available: non bastano per prelevare $requested")

/** La modifica o la cancellazione lascerebbe il Fondo Risparmio sotto zero. */
class SavingsWouldGoNegativeException(val shortfall: Money) :
    IllegalStateException("Così il Fondo Risparmio andrebbe sotto zero di $shortfall: operazione annullata")

/** Il reintegro supera quanto resta da restituire al Fondo. */
class RepaymentExceedsDebtException(val remaining: Money, val requested: Money) :
    IllegalStateException("Restano da reintegrare $remaining: il reintegro di $requested è troppo alto")

/** Elemento non trovato. */
class NotFoundException(what: String) : NoSuchElementException("$what non trovato")

/** Operazione rifiutata perché lascerebbe i dati incoerenti. */
class ConflictException(message: String) : IllegalStateException(message)
