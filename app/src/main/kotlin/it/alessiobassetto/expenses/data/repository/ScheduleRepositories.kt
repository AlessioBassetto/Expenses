package it.alessiobassetto.expenses.data.repository

import androidx.room.withTransaction
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.domain.installmentRule
import it.alessiobassetto.expenses.domain.rule
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.ScheduleStatus
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** Abbonamenti e scadenze personalizzate: qui si gestiscono le regole. */
class ScheduledPaymentRepository(db: AppDatabase, private val clock: Clock) {

    private val dao = db.scheduledPaymentDao()

    fun observeAll(): Flow<List<ScheduledPaymentEntity>> = dao.observeAll()

    suspend fun get(id: Long): ScheduledPaymentEntity? = dao.getById(id)

    suspend fun active(): List<ScheduledPaymentEntity> = dao.getActive()

    suspend fun add(item: ScheduledPaymentEntity): Long {
        val now = Instant.now(clock)
        val toInsert = item.copy(id = 0, name = item.name.trim(), note = item.note.trim(), createdAt = now, updatedAt = now)
        requireValid(DataRules.scheduled(toInsert))
        return dao.insert(toInsert)
    }

    suspend fun update(item: ScheduledPaymentEntity) {
        val existing = dao.getById(item.id) ?: throw NotFoundException("Scadenza #${item.id}")
        val updated = item.copy(
            name = item.name.trim(),
            note = item.note.trim(),
            createdAt = existing.createdAt,
            updatedAt = Instant.now(clock),
        )
        requireValid(DataRules.scheduled(updated))
        dao.update(updated)
    }

    suspend fun setStatus(id: Long, status: ScheduleStatus) = modify(id) { it.copy(status = status) }

    suspend fun setMarkedToCancel(id: Long, marked: Boolean) = modify(id) { it.copy(markedToCancel = marked) }

    /** Le ricorrenze chiuse spariscono; i movimenti già registrati restano e perdono solo il collegamento. */
    suspend fun delete(id: Long) {
        dao.deleteById(id)
    }

    private suspend fun modify(id: Long, change: (ScheduledPaymentEntity) -> ScheduledPaymentEntity) {
        val existing = dao.getById(id) ?: throw NotFoundException("Scadenza #$id")
        val updated = change(existing).copy(updatedAt = Instant.now(clock))
        requireValid(DataRules.scheduled(updated))
        dao.update(updated)
    }
}

/** A cosa appartiene una ricorrenza: un abbonamento o una scadenza, oppure la rata di un finanziamento. */
sealed interface OccurrenceSource {
    data class Scheduled(val id: Long) : OccurrenceSource
    data class Loan(val id: Long) : OccurrenceSource
}

/**
 * Azioni sulle singole ricorrenze, dal Centro Avvisi: segna come pagato, salta, posticipa.
 * La prossima ricorrenza non si crea mai a mano: il motore la ricava dalla regola.
 */
class PaymentOccurrenceRepository(
    private val db: AppDatabase,
    private val ledger: LedgerRepository,
    private val clock: Clock,
) {
    private val dao = db.paymentOccurrenceDao()
    private val scheduled = db.scheduledPaymentDao()
    private val loans = db.externalLoanDao()

    fun observeAll(): Flow<List<PaymentOccurrenceEntity>> = dao.observeAll()

    suspend fun get(source: OccurrenceSource, dueDate: LocalDate): PaymentOccurrenceEntity? = when (source) {
        is OccurrenceSource.Scheduled -> dao.getForScheduled(source.id, dueDate)
        is OccurrenceSource.Loan -> dao.getForLoan(source.id, dueDate)
    }

    /**
     * "Segna come pagato": crea il movimento collegato e chiude la ricorrenza, in un'unica transazione.
     * Importo, metodo di pagamento e nota, se mancano, vengono dalla scadenza o dal finanziamento.
     * Restituisce l'id del movimento creato.
     */
    suspend fun markPaid(
        source: OccurrenceSource,
        dueDate: LocalDate,
        amount: Money? = null,
        occurredAt: Instant = Instant.now(clock),
        paymentMethod: PaymentMethod? = null,
        note: String? = null,
    ): Long = db.withTransaction {
        val existing = requireNotPaid(source, dueDate)
        val movementId = when (source) {
            is OccurrenceSource.Scheduled -> {
                val item = requireScheduled(source.id, dueDate)
                ledger.addExpense(
                    amount = amount ?: Money(item.amountCents),
                    categoryId = item.categoryId,
                    note = note ?: item.name,
                    paymentMethod = paymentMethod ?: item.paymentMethod,
                    occurredAt = occurredAt,
                    scheduledPaymentId = item.id,
                )
            }
            is OccurrenceSource.Loan -> {
                val loan = requireLoan(source.id, dueDate)
                // Il registro chiude la rata nella stessa transazione.
                return@withTransaction ledger.recordLoanPayment(
                    loanId = loan.id,
                    amount = amount ?: Money(loan.installmentCents),
                    type = LoanPaymentType.INSTALLMENT,
                    note = note ?: "Rata ${loan.name}",
                    paymentMethod = paymentMethod,
                    occurredAt = occurredAt,
                    dueDate = dueDate,
                )
            }
        }
        save(existing, source, dueDate, OccurrenceStatus.PAID, existing?.postponedTo, movementId)
        movementId
    }

    /** "Salta questo giro": chiude la ricorrenza senza registrare nulla. */
    suspend fun skip(source: OccurrenceSource, dueDate: LocalDate) {
        db.withTransaction {
            val existing = requireNotPaid(source, dueDate)
            requireSource(source, dueDate)
            save(existing, source, dueDate, OccurrenceStatus.SKIPPED, existing?.postponedTo, movementId = null)
        }
    }

    /** "Posticipa": sposta solo questa ricorrenza; le successive restano alle date originali. */
    suspend fun postpone(source: OccurrenceSource, dueDate: LocalDate, to: LocalDate) {
        db.withTransaction {
            val existing = requireNotPaid(source, dueDate)
            requireSource(source, dueDate)
            save(existing, source, dueDate, OccurrenceStatus.POSTPONED, to, movementId = null)
        }
    }

    /**
     * Annulla "salta" o "posticipa": la ricorrenza torna aperta alla data originale.
     * Una ricorrenza pagata si riapre cancellando il suo movimento.
     */
    suspend fun reopen(source: OccurrenceSource, dueDate: LocalDate): Boolean = db.withTransaction {
        val existing = get(source, dueDate) ?: return@withTransaction false
        if (existing.status == OccurrenceStatus.PAID) {
            throw ConflictException("Questa scadenza è pagata: per riaprirla cancella il movimento collegato")
        }
        dao.deleteById(existing.id) > 0
    }

    // ---------- Interni ----------

    private suspend fun requireNotPaid(source: OccurrenceSource, dueDate: LocalDate): PaymentOccurrenceEntity? {
        val existing = get(source, dueDate)
        if (existing?.status == OccurrenceStatus.PAID) {
            throw ConflictException("La scadenza del ${ItalianFormat.date(dueDate)} risulta già pagata")
        }
        return existing
    }

    private suspend fun requireSource(source: OccurrenceSource, dueDate: LocalDate) {
        when (source) {
            is OccurrenceSource.Scheduled -> requireScheduled(source.id, dueDate)
            is OccurrenceSource.Loan -> requireLoan(source.id, dueDate)
        }
    }

    /** La data deve essere una ricorrenza vera della regola attuale (es. il 30/11 per un addebito il 31). */
    private suspend fun requireScheduled(id: Long, dueDate: LocalDate): ScheduledPaymentEntity {
        val item = scheduled.getById(id) ?: throw NotFoundException("Scadenza #$id")
        if (dueDate < item.startDate || (item.endDate != null && dueDate > item.endDate)) {
            throw InvalidDataException(listOf("Il ${ItalianFormat.date(dueDate)} è fuori dal periodo di \"${item.name}\""))
        }
        if (!item.rule().isOccurrence(dueDate)) {
            throw InvalidDataException(listOf("Il ${ItalianFormat.date(dueDate)} non è una scadenza di \"${item.name}\""))
        }
        return item
    }

    /** La data deve essere una rata del piano, successiva a quelle pagate prima di usare l'app. */
    private suspend fun requireLoan(id: Long, dueDate: LocalDate): ExternalLoanEntity {
        val loan = loans.getById(id) ?: throw NotFoundException("Finanziamento #$id")
        val index = loan.installmentRule().indexOf(dueDate)
            ?: throw InvalidDataException(listOf("Il ${ItalianFormat.date(dueDate)} non è una rata di \"${loan.name}\""))
        if (index < loan.paidBeforeTracking) {
            throw InvalidDataException(listOf("La rata del ${ItalianFormat.date(dueDate)} risulta pagata prima di usare l'app"))
        }
        return loan
    }

    private suspend fun save(
        existing: PaymentOccurrenceEntity?,
        source: OccurrenceSource,
        dueDate: LocalDate,
        status: OccurrenceStatus,
        postponedTo: LocalDate?,
        movementId: Long?,
    ) {
        val row = PaymentOccurrenceEntity(
            id = existing?.id ?: 0,
            scheduledPaymentId = (source as? OccurrenceSource.Scheduled)?.id,
            externalLoanId = (source as? OccurrenceSource.Loan)?.id,
            dueDate = dueDate,
            status = status,
            postponedTo = postponedTo,
            movementId = movementId,
            resolvedAt = Instant.now(clock),
        )
        requireValid(DataRules.occurrence(row))
        if (existing == null) dao.insert(row) else dao.update(row)
    }
}
