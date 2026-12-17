package it.alessiobassetto.expenses.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanWithPayments
import it.alessiobassetto.expenses.data.db.entity.InternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.InternalLoanWithRepayments
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

private const val INTERNAL_WITH_REPAID = """
    SELECT l.*, COALESCE((
        SELECT SUM(m.amount_cents) FROM movements m
        WHERE m.internal_loan_id = l.id AND m.from_pot = 'AVAILABLE' AND m.to_pot = 'SAVINGS'
    ), 0) AS repaid_cents
    FROM internal_loans l
"""

private const val OUTSTANDING_SQL = """
    SELECT COALESCE(SUM(MAX(l.principal_cents - COALESCE((
        SELECT SUM(m.amount_cents) FROM movements m
        WHERE m.internal_loan_id = l.id AND m.from_pot = 'AVAILABLE' AND m.to_pot = 'SAVINGS'
    ), 0), 0)), 0)
    FROM internal_loans l
"""

@Dao
interface InternalLoanDao {

    @Query("$INTERNAL_WITH_REPAID ORDER BY l.opened_on DESC, l.id DESC")
    fun observeAllWithRepayments(): Flow<List<InternalLoanWithRepayments>>

    @Query("$INTERNAL_WITH_REPAID WHERE l.id = :id")
    suspend fun getWithRepayments(id: Long): InternalLoanWithRepayments?

    @Query("$INTERNAL_WITH_REPAID ORDER BY l.opened_on, l.id")
    suspend fun getAllWithRepayments(): List<InternalLoanWithRepayments>

    /** Totale ancora da reintegrare nel Fondo. */
    @Query(OUTSTANDING_SQL)
    suspend fun totalOutstanding(): Long

    @Query(OUTSTANDING_SQL)
    fun observeTotalOutstanding(): Flow<Long>

    @Query("SELECT * FROM internal_loans WHERE id = :id")
    suspend fun getById(id: Long): InternalLoanEntity?

    @Query("SELECT * FROM internal_loans ORDER BY id")
    suspend fun getAll(): List<InternalLoanEntity>

    @Insert
    suspend fun insert(loan: InternalLoanEntity): Long

    @Insert
    suspend fun insertAll(loans: List<InternalLoanEntity>)

    @Update
    suspend fun update(loan: InternalLoanEntity)

    @Query("DELETE FROM internal_loans WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM internal_loans")
    suspend fun deleteAll()
}

private const val EXTERNAL_WITH_PAYMENTS = """
    SELECT l.*,
        (SELECT COUNT(*) FROM movements m
            WHERE m.external_loan_id = l.id AND m.loan_payment_type = 'INSTALLMENT') AS tracked_installments,
        COALESCE((SELECT SUM(m.amount_cents) FROM movements m
            WHERE m.external_loan_id = l.id AND m.loan_payment_type = 'INSTALLMENT'), 0) AS paid_installment_cents,
        COALESCE((SELECT SUM(m.amount_cents) FROM movements m
            WHERE m.external_loan_id = l.id AND m.loan_payment_type = 'EXTRA'), 0) AS paid_extra_cents
    FROM external_loans l
"""

@Dao
interface ExternalLoanDao {

    @Query("$EXTERNAL_WITH_PAYMENTS ORDER BY l.status, l.id")
    fun observeAllWithPayments(): Flow<List<ExternalLoanWithPayments>>

    @Query("$EXTERNAL_WITH_PAYMENTS WHERE l.id = :id")
    suspend fun getWithPayments(id: Long): ExternalLoanWithPayments?

    @Query("$EXTERNAL_WITH_PAYMENTS WHERE l.status = 'ACTIVE' ORDER BY l.id")
    suspend fun getActiveWithPayments(): List<ExternalLoanWithPayments>

    /** Versamenti extra successivi a una data (per il debito residuo da estratto conto). */
    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE external_loan_id = :loanId AND loan_payment_type = 'EXTRA' AND local_date > :after
        """,
    )
    suspend fun extrasAfter(loanId: Long, after: LocalDate): Long

    @Query("SELECT * FROM external_loans WHERE id = :id")
    suspend fun getById(id: Long): ExternalLoanEntity?

    @Query("SELECT * FROM external_loans ORDER BY id")
    suspend fun getAll(): List<ExternalLoanEntity>

    @Insert
    suspend fun insert(loan: ExternalLoanEntity): Long

    @Insert
    suspend fun insertAll(loans: List<ExternalLoanEntity>)

    @Update
    suspend fun update(loan: ExternalLoanEntity)

    @Query("DELETE FROM external_loans WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM external_loans")
    suspend fun deleteAll()
}
