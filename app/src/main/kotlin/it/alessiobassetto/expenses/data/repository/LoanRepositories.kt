package it.alessiobassetto.expenses.data.repository

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanWithPayments
import it.alessiobassetto.expenses.data.db.entity.InternalLoanWithRepayments
import it.alessiobassetto.expenses.engine.model.LoanStatus
import it.alessiobassetto.expenses.engine.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** Finanziamenti esterni. I pagamenti si registrano con LedgerRepository.recordLoanPayment. */
class ExternalLoanRepository(db: AppDatabase, private val clock: Clock) {

    private val dao = db.externalLoanDao()

    fun observeAll(): Flow<List<ExternalLoanWithPayments>> = dao.observeAllWithPayments()

    suspend fun get(id: Long): ExternalLoanWithPayments? = dao.getWithPayments(id)

    suspend fun add(loan: ExternalLoanEntity): Long {
        val now = Instant.now(clock)
        val toInsert = loan.copy(id = 0, name = loan.name.trim(), createdAt = now, updatedAt = now)
        requireValid(DataRules.externalLoan(toInsert))
        return dao.insert(toInsert)
    }

    suspend fun update(loan: ExternalLoanEntity) {
        val existing = dao.getById(loan.id) ?: throw NotFoundException("Finanziamento #${loan.id}")
        val updated = loan.copy(name = loan.name.trim(), createdAt = existing.createdAt, updatedAt = Instant.now(clock))
        requireValid(DataRules.externalLoan(updated))
        dao.update(updated)
    }

    /** Aggiorna il debito residuo con il dato dell'estratto conto. */
    suspend fun setResidualFromStatement(id: Long, residual: Money, date: LocalDate) {
        val existing = dao.getById(id) ?: throw NotFoundException("Finanziamento #$id")
        update(existing.copy(residualOverrideCents = residual.cents, residualOverrideDate = date))
    }

    suspend fun setStatus(id: Long, status: LoanStatus) {
        val existing = dao.getById(id) ?: throw NotFoundException("Finanziamento #$id")
        dao.update(existing.copy(status = status, updatedAt = Instant.now(clock)))
    }

    /** Si può cancellare solo un finanziamento senza pagamenti registrati: altrimenti si chiude. */
    suspend fun delete(id: Long) {
        val loan = dao.getWithPayments(id) ?: return
        if (loan.trackedInstallments > 0 || loan.paidExtraCents > 0) {
            throw ConflictException("Questo finanziamento ha pagamenti registrati: chiudilo invece di cancellarlo")
        }
        dao.deleteById(id)
    }
}

/**
 * Prestiti presi dal Fondo. Si aprono e si reintegrano dal LedgerRepository
 * (borrowFromSavings, payWithSavingsFund, repayInternalLoan), così registro e prestiti
 * restano sempre coerenti. Qui si leggono e se ne modificano i dettagli.
 */
class InternalLoanRepository(db: AppDatabase, private val clock: Clock) {

    private val dao = db.internalLoanDao()

    fun observeAll(): Flow<List<InternalLoanWithRepayments>> = dao.observeAllWithRepayments()

    suspend fun get(id: Long): InternalLoanWithRepayments? = dao.getWithRepayments(id)

    /** Totale ancora da restituire al Fondo. */
    fun observeTotalOutstanding(): Flow<Money> = dao.observeTotalOutstanding().map(::Money)

    suspend fun totalOutstanding(): Money = Money(dao.totalOutstanding())

    suspend fun updateDetails(id: Long, reason: String, targetDate: LocalDate?) {
        val existing = dao.getById(id) ?: throw NotFoundException("Prestito interno #$id")
        dao.update(existing.copy(reason = reason.trim(), targetDate = targetDate, updatedAt = Instant.now(clock)))
    }
}
