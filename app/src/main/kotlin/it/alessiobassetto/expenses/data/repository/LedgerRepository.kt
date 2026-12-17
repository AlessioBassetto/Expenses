package it.alessiobassetto.expenses.data.repository

import androidx.room.withTransaction
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.InternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.domain.installmentRule
import it.alessiobassetto.expenses.domain.resolved
import it.alessiobassetto.expenses.engine.ledger.InvalidMovementException
import it.alessiobassetto.expenses.engine.ledger.MovementRules
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.Occurrences
import it.alessiobassetto.expenses.engine.text.SearchText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Prestito interno appena aperto: il prestito e il trasferimento dal Fondo. */
data class InternalLoanDraw(val loanId: Long, val transferId: Long)

/** Spesa pagata con il Fondo: prestito interno, trasferimento e spesa, creati insieme. */
data class FundPayment(val loanId: Long, val transferId: Long, val expenseId: Long)

/**
 * Unico punto di scrittura del registro dei movimenti. Ogni scrittura passa da
 * MovementRules; le operazioni su più righe avvengono in una sola transazione:
 * o tutto o niente.
 */
class LedgerRepository(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val movements = db.movementDao()
    private val internalLoans = db.internalLoanDao()
    private val externalLoans = db.externalLoanDao()
    private val occurrences = db.paymentOccurrenceDao()

    // ---------- Lettura ----------

    fun observeBalance(pot: Pot): Flow<Money> = movements.observeBalance(pot.name).map(::Money)

    suspend fun balance(pot: Pot): Money = Money(movements.balance(pot.name))

    fun observe(filter: MovementFilter): Flow<List<MovementEntity>> = movements.observeFiltered(
        filter.fromOrMin, filter.toOrMax, filter.kind?.name, filter.categoryId, filter.avoidableOnly, filter.escapedNoteQuery,
    )

    suspend fun search(filter: MovementFilter): List<MovementEntity> = movements.filtered(
        filter.fromOrMin, filter.toOrMax, filter.kind?.name, filter.categoryId, filter.avoidableOnly, filter.escapedNoteQuery,
    )

    suspend fun get(id: Long): MovementEntity? = movements.getById(id)

    // ---------- Spese ed entrate ----------

    suspend fun addExpense(
        amount: Money,
        categoryId: Long,
        note: String = "",
        isAvoidable: Boolean = false,
        paymentMethod: PaymentMethod? = null,
        occurredAt: Instant = now(),
        scheduledPaymentId: Long? = null,
    ): Long = insert(
        draft(MovementKind.EXPENSE, amount, occurredAt, note).copy(
            fromPot = Pot.AVAILABLE,
            categoryId = categoryId,
            isAvoidable = isAvoidable,
            paymentMethod = paymentMethod,
            scheduledPaymentId = scheduledPaymentId,
        ),
    )

    /**
     * Entrata singola. Per lo stipendio, se [salaryMonth] manca vale il mese della data.
     * Lo stipendio del mese con la quota fissa di risparmio si registra con SalaryRepository.recordSalary.
     */
    suspend fun addIncome(
        amount: Money,
        type: IncomeType,
        salaryMonth: YearMonth? = null,
        note: String = "",
        occurredAt: Instant = now(),
    ): Long {
        val base = draft(MovementKind.INCOME, amount, occurredAt, note)
        val month = if (type == IncomeType.SALARY) salaryMonth ?: YearMonth.from(base.localDate) else salaryMonth
        return insert(base.copy(toPot = Pot.AVAILABLE, incomeType = type, salaryYearMonth = month))
    }

    /**
     * Pagamento di un finanziamento esterno: rata o versamento extra.
     * Una rata chiude sempre una ricorrenza del piano: quella di [dueDate] o, se manca, la prima
     * ancora da pagare. Così Centro Avvisi e riepilogo del finanziamento non possono divergere.
     */
    suspend fun recordLoanPayment(
        loanId: Long,
        amount: Money,
        type: LoanPaymentType,
        note: String = "",
        paymentMethod: PaymentMethod? = null,
        occurredAt: Instant = now(),
        dueDate: LocalDate? = null,
    ): Long = db.withTransaction {
        val loan = externalLoans.getById(loanId) ?: throw NotFoundException("Finanziamento #$loanId")
        if (type != LoanPaymentType.INSTALLMENT && dueDate != null) {
            throw InvalidDataException(listOf("Solo una rata ha una data di scadenza"))
        }
        val installment = if (type == LoanPaymentType.INSTALLMENT) resolveInstallment(loan, dueDate) else null
        val movementId = insert(
            draft(MovementKind.EXPENSE, amount, occurredAt, note).copy(
                fromPot = Pot.AVAILABLE,
                categoryId = loan.categoryId,
                paymentMethod = paymentMethod,
                externalLoanId = loanId,
                loanPaymentType = type,
            ),
        )
        if (installment != null) {
            val (due, existing) = installment
            val row = PaymentOccurrenceEntity(
                id = existing?.id ?: 0,
                externalLoanId = loanId,
                dueDate = due,
                status = OccurrenceStatus.PAID,
                postponedTo = existing?.postponedTo,
                movementId = movementId,
                resolvedAt = now(),
            )
            requireValid(DataRules.occurrence(row))
            if (existing == null) occurrences.insert(row) else occurrences.update(row)
        }
        movementId
    }

    // ---------- Fondo Risparmio ----------

    /** Accantonamento: dal Disponibile al Fondo, senza prestiti coinvolti. */
    suspend fun depositToSavings(amount: Money, note: String = "", occurredAt: Instant = now()): Long =
        insert(draft(MovementKind.TRANSFER, amount, occurredAt, note).copy(fromPot = Pot.AVAILABLE, toPot = Pot.SAVINGS))

    /**
     * Quota fissa di risparmio del mese: dal Disponibile al Fondo, marcata con il mese.
     * Non è una spesa né un errore. Al massimo una per mese.
     */
    suspend fun recordFixedSavings(month: YearMonth, amount: Money, occurredAt: Instant = now()): Long =
        db.withTransaction {
            if (movements.fixedSavingsFor(month) != null) {
                throw ConflictException("La quota fissa di risparmio di ${monthLabel(month)} è già stata accantonata")
            }
            insert(
                draft(MovementKind.TRANSFER, amount, occurredAt, "Quota fissa di risparmio ${monthLabel(month)}").copy(
                    fromPot = Pot.AVAILABLE,
                    toPot = Pot.SAVINGS,
                    salaryYearMonth = month,
                ),
            )
        }

    /** Prelievo definitivo dal Fondo (es. spesa pianificata): non crea un debito verso il Fondo. */
    suspend fun withdrawFromSavings(amount: Money, note: String = "", occurredAt: Instant = now()): Long =
        db.withTransaction {
            requireSavings(amount)
            insert(draft(MovementKind.TRANSFER, amount, occurredAt, note).copy(fromPot = Pot.SAVINGS, toPot = Pot.AVAILABLE))
        }

    /** Prestito a te stesso: preleva dal Fondo e registra il debito da reintegrare. */
    suspend fun borrowFromSavings(
        amount: Money,
        reason: String,
        occurredAt: Instant = now(),
        targetDate: LocalDate? = null,
    ): InternalLoanDraw = db.withTransaction { borrowInTransaction(amount, reason, occurredAt, targetDate) }

    /** "Paga con il Fondo": prestito interno + prelievo + spesa, in un'unica transazione. */
    suspend fun payWithSavingsFund(
        amount: Money,
        categoryId: Long,
        note: String = "",
        isAvoidable: Boolean = false,
        paymentMethod: PaymentMethod? = null,
        occurredAt: Instant = now(),
        reason: String = note,
    ): FundPayment = db.withTransaction {
        val draw = borrowInTransaction(amount, reason, occurredAt, targetDate = null)
        val expenseId = insert(
            draft(MovementKind.EXPENSE, amount, occurredAt, note).copy(
                fromPot = Pot.AVAILABLE,
                categoryId = categoryId,
                isAvoidable = isAvoidable,
                paymentMethod = paymentMethod,
            ),
        )
        FundPayment(draw.loanId, draw.transferId, expenseId)
    }

    /** Reintegro (anche parziale) di un prestito interno. Chiude il prestito quando è saldato. */
    suspend fun repayInternalLoan(
        loanId: Long,
        amount: Money,
        note: String = "",
        occurredAt: Instant = now(),
    ): Long = db.withTransaction {
        val loan = internalLoans.getWithRepayments(loanId) ?: throw NotFoundException("Prestito interno #$loanId")
        if (amount > loan.remaining) throw RepaymentExceedsDebtException(loan.remaining, amount)
        val id = insert(
            draft(MovementKind.TRANSFER, amount, occurredAt, note).copy(
                fromPot = Pot.AVAILABLE,
                toPot = Pot.SAVINGS,
                internalLoanId = loanId,
            ),
        )
        refreshLoanClosure(loanId)
        id
    }

    /**
     * "Allinea saldo": registra la differenza tra il saldo reale e quello calcolato.
     * Restituisce null se i due coincidono già.
     */
    suspend fun alignBalance(
        pot: Pot,
        actual: Money,
        note: String = "Allineamento saldo",
        occurredAt: Instant = now(),
    ): Long? = db.withTransaction {
        val difference = actual - balance(pot)
        when {
            difference.isZero -> null
            difference.isPositive -> insert(draft(MovementKind.ADJUSTMENT, difference, occurredAt, note).copy(toPot = pot))
            else -> insert(draft(MovementKind.ADJUSTMENT, difference.abs(), occurredAt, note).copy(fromPot = pot))
        }
    }

    // ---------- Modifica e cancellazione ----------

    /**
     * Aggiorna un movimento esistente; la data locale viene ricalcolata dall'istante.
     * Il Fondo non può restare sotto zero dopo la modifica.
     */
    suspend fun update(movement: MovementEntity) = db.withTransaction {
        val existing = movements.getById(movement.id) ?: throw NotFoundException("Movimento #${movement.id}")
        if (existing.internalLoanId != movement.internalLoanId) {
            throw ConflictException("Il collegamento a un prestito interno non si può cambiare")
        }
        if (existing.internalLoanId != null && isDrawOf(existing) != isDrawOf(movement)) {
            throw ConflictException("Un prelievo dal Fondo non può diventare un reintegro, né il contrario")
        }
        if (existing.externalLoanId != movement.externalLoanId || existing.loanPaymentType != movement.loanPaymentType) {
            throw ConflictException("Il collegamento a un finanziamento non si può cambiare: cancella il pagamento e registralo di nuovo")
        }
        if (existing.scheduledPaymentId != movement.scheduledPaymentId && occurrences.getByMovement(existing.id) != null) {
            throw ConflictException("Questo movimento paga una scadenza: il collegamento non si può cambiare")
        }
        val quotaMonth = movement.salaryYearMonth?.takeIf { MovementRules.isFixedSavings(movement.shape()) }
        if (quotaMonth != null) {
            val other = movements.fixedSavingsFor(quotaMonth)
            if (other != null && other.id != movement.id) {
                throw ConflictException("La quota fissa di risparmio di ${monthLabel(quotaMonth)} è già stata accantonata")
            }
        }
        val updated = movement.copy(
            note = movement.note.trim(),
            noteSearch = SearchText.normalize(movement.note),
            localDate = localDateOf(movement.occurredAt),
            createdAt = existing.createdAt,
            updatedAt = now(),
        )
        validate(updated)
        movements.update(updated)
        movement.internalLoanId?.let { loanId ->
            if (isDrawOf(existing)) syncLoanPrincipal(loanId, updated)
            requireNotOverRepaid(loanId)
            refreshLoanClosure(loanId)
        }
        requireSavingsNotNegative()
    }

    /**
     * Cancella un movimento. Il prelievo che ha aperto un prestito interno si può cancellare
     * solo se non ci sono reintegri: in quel caso sparisce anche il prestito.
     * Se il movimento pagava una scadenza, la ricorrenza torna aperta.
     * Il Fondo non può restare sotto zero dopo la cancellazione.
     */
    suspend fun delete(id: Long): Boolean = db.withTransaction {
        val existing = movements.getById(id) ?: return@withTransaction false
        val loanId = existing.internalLoanId
        if (loanId != null && isDrawOf(existing)) {
            val loan = internalLoans.getWithRepayments(loanId)
            if (loan != null && loan.repaidCents > 0) {
                throw ConflictException("Cancella prima i reintegri di questo prestito interno")
            }
            movements.deleteById(id)
            internalLoans.deleteById(loanId)
        } else {
            movements.deleteById(id)
            if (loanId != null) refreshLoanClosure(loanId)
        }
        requireSavingsNotNegative()
        true
    }

    // ---------- Interni ----------

    /**
     * Rata da chiudere con il pagamento: [dueDate] se indicata (deve essere una rata del piano non
     * ancora pagata), altrimenti la prima ancora aperta. Restituisce la data e la riga già esistente
     * (saltata o posticipata), da aggiornare.
     */
    private suspend fun resolveInstallment(
        loan: ExternalLoanEntity,
        dueDate: LocalDate?,
    ): Pair<LocalDate, PaymentOccurrenceEntity?> {
        val rows = occurrences.getAllForLoan(loan.id)
        val rule = loan.installmentRule()
        val due = if (dueDate != null) {
            val index = rule.indexOf(dueDate)
                ?: throw InvalidDataException(listOf("Il ${ItalianFormat.date(dueDate)} non è una rata di \"${loan.name}\""))
            if (index < loan.paidBeforeTracking) {
                throw ConflictException("La rata del ${ItalianFormat.date(dueDate)} risulta pagata prima di usare l'app")
            }
            dueDate
        } else {
            Occurrences.firstOpenInstallment(rule, loan.paidBeforeTracking, rows.map { it.resolved() })
                ?: throw ConflictException("Tutte le rate di \"${loan.name}\" risultano già pagate")
        }
        val existing = rows.firstOrNull { it.dueDate == due }
        if (existing?.status == OccurrenceStatus.PAID) {
            throw ConflictException("La rata del ${ItalianFormat.date(due)} risulta già pagata")
        }
        return due to existing
    }

    private suspend fun borrowInTransaction(
        amount: Money,
        reason: String,
        occurredAt: Instant,
        targetDate: LocalDate?,
    ): InternalLoanDraw {
        requireValid(DataRules.positiveAmount(amount))
        requireSavings(amount)
        val timestamp = now()
        val loanId = internalLoans.insert(
            InternalLoanEntity(
                openedOn = localDateOf(occurredAt),
                principalCents = amount.cents,
                reason = reason.trim(),
                targetDate = targetDate,
                createdAt = timestamp,
                updatedAt = timestamp,
            ),
        )
        val transferId = insert(
            draft(MovementKind.TRANSFER, amount, occurredAt, reason).copy(
                fromPot = Pot.SAVINGS,
                toPot = Pot.AVAILABLE,
                internalLoanId = loanId,
            ),
        )
        return InternalLoanDraw(loanId, transferId)
    }

    private suspend fun requireSavings(amount: Money) {
        val available = balance(Pot.SAVINGS)
        if (amount > available) throw InsufficientSavingsException(available, amount)
    }

    /** Dopo una modifica o una cancellazione: il Fondo non può andare sotto zero. */
    private suspend fun requireSavingsNotNegative() {
        val savings = balance(Pot.SAVINGS)
        if (savings.isNegative) throw SavingsWouldGoNegativeException(savings.abs())
    }

    private fun monthLabel(month: YearMonth): String = "${month.monthValue.toString().padStart(2, '0')}/${month.year}"

    private fun isDrawOf(m: MovementEntity) = m.fromPot == Pot.SAVINGS && m.toPot == Pot.AVAILABLE

    /** Se cambia l'importo del prelievo, il capitale del prestito lo segue. */
    private suspend fun syncLoanPrincipal(loanId: Long, draw: MovementEntity) {
        val loan = internalLoans.getById(loanId) ?: return
        if (loan.principalCents != draw.amountCents || loan.openedOn != draw.localDate) {
            internalLoans.update(loan.copy(principalCents = draw.amountCents, openedOn = draw.localDate, updatedAt = now()))
        }
    }

    private suspend fun requireNotOverRepaid(loanId: Long) {
        val loan = internalLoans.getWithRepayments(loanId) ?: return
        if (loan.repaidCents > loan.loan.principalCents) {
            throw RepaymentExceedsDebtException(Money.ZERO, Money(loan.repaidCents - loan.loan.principalCents))
        }
    }

    private suspend fun refreshLoanClosure(loanId: Long) {
        val loan = internalLoans.getWithRepayments(loanId) ?: return
        val settled = loan.repaidCents >= loan.loan.principalCents
        val closedOn = if (settled) loan.loan.closedOn ?: localDateOf(now()) else null
        if (closedOn != loan.loan.closedOn) internalLoans.update(loan.loan.copy(closedOn = closedOn, updatedAt = now()))
    }

    private fun draft(kind: MovementKind, amount: Money, occurredAt: Instant, note: String): MovementEntity {
        val timestamp = now()
        return MovementEntity(
            kind = kind,
            amountCents = amount.cents,
            note = note.trim(),
            noteSearch = SearchText.normalize(note),
            occurredAt = occurredAt,
            localDate = localDateOf(occurredAt),
            createdAt = timestamp,
            updatedAt = timestamp,
        )
    }

    private suspend fun insert(movement: MovementEntity): Long {
        validate(movement)
        return movements.insert(movement)
    }

    private fun validate(movement: MovementEntity) {
        val violations = MovementRules.validate(movement.shape())
        if (violations.isNotEmpty()) throw InvalidMovementException(violations)
    }

    private fun now(): Instant = Instant.now(clock)

    /** Giorno locale nel fuso del telefono (LocalDate.ofInstant non esiste su Android 8). */
    private fun localDateOf(instant: Instant): LocalDate = instant.atZone(clock.zone).toLocalDate()
}
