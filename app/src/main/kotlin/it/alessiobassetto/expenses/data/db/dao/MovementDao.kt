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
