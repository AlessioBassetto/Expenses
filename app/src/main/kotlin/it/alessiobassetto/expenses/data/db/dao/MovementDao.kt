package it.alessiobassetto.expenses.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth

/** Saldo di un salvadanaio = entrate verso di esso − uscite da esso. */
private const val BALANCE_SQL = """
    SELECT COALESCE(SUM(CASE WHEN to_pot = :pot THEN amount_cents ELSE 0 END), 0)
         - COALESCE(SUM(CASE WHEN from_pot = :pot THEN amount_cents ELSE 0 END), 0)
    FROM movements
"""

private const val FILTER_SQL = """
    SELECT * FROM movements
    WHERE local_date BETWEEN :from AND :to
      AND (:kind IS NULL OR kind = :kind)
      AND (:categoryId IS NULL OR category_id = :categoryId)
      AND (:avoidableOnly = 0 OR is_avoidable = 1)
      AND (:noteQuery IS NULL OR note_search LIKE '%' || :noteQuery || '%' ESCAPE '\')
    ORDER BY occurred_at DESC, id DESC
"""

@Dao
interface MovementDao {

    @Insert
    suspend fun insert(movement: MovementEntity): Long

    @Insert
    suspend fun insertAll(movements: List<MovementEntity>)

    @Update
    suspend fun update(movement: MovementEntity)

    @Query("DELETE FROM movements WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("SELECT * FROM movements WHERE id = :id")
    suspend fun getById(id: Long): MovementEntity?

    @Query("SELECT * FROM movements ORDER BY id")
    suspend fun getAll(): List<MovementEntity>

    @Query("DELETE FROM movements")
    suspend fun deleteAll()

    @Query(BALANCE_SQL)
    suspend fun balance(pot: String): Long

    @Query(BALANCE_SQL)
    fun observeBalance(pot: String): Flow<Long>

    /** [noteQuery] va già normalizzata (SearchText) e con i caratteri speciali di LIKE protetti da '\'. */
    @Query(FILTER_SQL)
    fun observeFiltered(
        from: LocalDate,
        to: LocalDate,
        kind: String?,
        categoryId: Long?,
        avoidableOnly: Boolean,
        noteQuery: String?,
    ): Flow<List<MovementEntity>>

    @Query(FILTER_SQL)
    suspend fun filtered(
        from: LocalDate,
        to: LocalDate,
        kind: String?,
        categoryId: Long?,
        avoidableOnly: Boolean,
        noteQuery: String?,
    ): List<MovementEntity>

    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE internal_loan_id = :loanId AND from_pot = 'AVAILABLE' AND to_pot = 'SAVINGS'
        """,
    )
    suspend fun internalLoanRepaid(loanId: Long): Long

    /** Entrate (stipendio ed extra) di competenza di quel mese. */
    @Query("SELECT * FROM movements WHERE kind = 'INCOME' AND salary_year_month = :yearMonth ORDER BY occurred_at, id")
    suspend fun salaryEntries(yearMonth: YearMonth): List<MovementEntity>

    // ---------- Aggregati per il motore (date comprese) ----------

    /** Spese con la loro categoria, per Dura Realtà. */
    @Query(
        """
        SELECT m.id, m.local_date, m.amount_cents, m.category_id, c.name AS category_name,
               c.system_key AS category_key, m.note, m.is_avoidable, m.scheduled_payment_id, m.external_loan_id
        FROM movements m JOIN categories c ON c.id = m.category_id
        WHERE m.kind = 'EXPENSE' AND m.local_date BETWEEN :from AND :to
        ORDER BY m.local_date, m.id
        """,
    )
    suspend fun spendingBetween(from: LocalDate, to: LocalDate): List<SpendingRow>

    /** Totale speso; con [avoidableOnly] solo le spese evitabili. */
    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE kind = 'EXPENSE' AND local_date BETWEEN :from AND :to AND (:avoidableOnly = 0 OR is_avoidable = 1)
        """,
    )
    suspend fun expensesBetween(from: LocalDate, to: LocalDate, avoidableOnly: Boolean = false): Long

    /** Spese programmate già pagate: scadenze, abbonamenti e rate. */
    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE kind = 'EXPENSE' AND local_date BETWEEN :from AND :to
          AND (scheduled_payment_id IS NOT NULL OR loan_payment_type = 'INSTALLMENT')
        """,
    )
    suspend fun plannedExpensesBetween(from: LocalDate, to: LocalDate): Long

    /** Spese libere (non programmate), per stimare la spesa variabile. */
    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE kind = 'EXPENSE' AND local_date BETWEEN :from AND :to
          AND scheduled_payment_id IS NULL AND external_loan_id IS NULL
        """,
    )
    suspend fun variableExpensesBetween(from: LocalDate, to: LocalDate): Long

    /** Variazione netta di un salvadanaio: entrate verso di esso − uscite da esso. */
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN to_pot = :pot THEN amount_cents ELSE 0 END), 0)
             - COALESCE(SUM(CASE WHEN from_pot = :pot THEN amount_cents ELSE 0 END), 0)
        FROM movements WHERE local_date BETWEEN :from AND :to
        """,
    )
    suspend fun netChange(pot: String, from: LocalDate, to: LocalDate): Long

    /** Rientro dai debiti oltre le rate: reintegri al Fondo e versamenti extra sui finanziamenti. */
    @Query(
        """
        SELECT COALESCE(SUM(amount_cents), 0) FROM movements
        WHERE local_date BETWEEN :from AND :to AND (
            (internal_loan_id IS NOT NULL AND from_pot = 'AVAILABLE' AND to_pot = 'SAVINGS')
            OR loan_payment_type = 'EXTRA'
        )
        """,
    )
    suspend fun debtRepaymentsBetween(from: LocalDate, to: LocalDate): Long

    /** Data della prima spesa registrata, per non stimare medie su mesi vuoti. */
    @Query("SELECT MIN(local_date) FROM movements WHERE kind = 'EXPENSE'")
    suspend fun firstExpenseDate(): LocalDate?

    /** Quota fissa di risparmio di quel mese (al massimo una). */
    @Query(
        """
        SELECT * FROM movements
        WHERE kind = 'TRANSFER' AND salary_year_month = :yearMonth AND internal_loan_id IS NULL
        ORDER BY id LIMIT 1
        """,
    )
    suspend fun fixedSavingsFor(yearMonth: YearMonth): MovementEntity?
}
