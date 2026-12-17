package it.alessiobassetto.expenses.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import it.alessiobassetto.expenses.data.db.entity.AppSettingEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth

@Dao
interface ScheduledPaymentDao {

    @Query("SELECT * FROM scheduled_payments ORDER BY status, start_date, id")
    fun observeAll(): Flow<List<ScheduledPaymentEntity>>

    @Query("SELECT * FROM scheduled_payments WHERE status = 'ACTIVE' ORDER BY start_date, id")
    suspend fun getActive(): List<ScheduledPaymentEntity>

    @Query("SELECT * FROM scheduled_payments WHERE id = :id")
    suspend fun getById(id: Long): ScheduledPaymentEntity?

    @Query("SELECT * FROM scheduled_payments ORDER BY id")
    suspend fun getAll(): List<ScheduledPaymentEntity>

    @Insert
    suspend fun insert(item: ScheduledPaymentEntity): Long

    @Insert
    suspend fun insertAll(items: List<ScheduledPaymentEntity>)

    @Update
    suspend fun update(item: ScheduledPaymentEntity)

    @Query("DELETE FROM scheduled_payments WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM scheduled_payments")
    suspend fun deleteAll()
}

@Dao
interface PaymentOccurrenceDao {

    /** Tutte le ricorrenze chiuse: il motore le toglie da quelle calcolate dalle regole. */
    @Query("SELECT * FROM payment_occurrences ORDER BY due_date, id")
    fun observeAll(): Flow<List<PaymentOccurrenceEntity>>

    @Query("SELECT * FROM payment_occurrences ORDER BY id")
    suspend fun getAll(): List<PaymentOccurrenceEntity>

    @Query("SELECT * FROM payment_occurrences WHERE scheduled_payment_id = :scheduledPaymentId AND due_date = :dueDate")
    suspend fun getForScheduled(scheduledPaymentId: Long, dueDate: LocalDate): PaymentOccurrenceEntity?

    @Query("SELECT * FROM payment_occurrences WHERE external_loan_id = :externalLoanId AND due_date = :dueDate")
    suspend fun getForLoan(externalLoanId: Long, dueDate: LocalDate): PaymentOccurrenceEntity?

    @Query("SELECT * FROM payment_occurrences WHERE movement_id = :movementId")
    suspend fun getByMovement(movementId: Long): PaymentOccurrenceEntity?

    @Query("SELECT * FROM payment_occurrences WHERE external_loan_id = :externalLoanId ORDER BY due_date")
    suspend fun getAllForLoan(externalLoanId: Long): List<PaymentOccurrenceEntity>

    /** Tutte le ricorrenze chiuse, con l'importo effettivamente pagato. */
    @Query(
        """
        SELECT o.*, m.amount_cents AS paid_amount_cents
        FROM payment_occurrences o LEFT JOIN movements m ON m.id = o.movement_id
        ORDER BY o.due_date, o.id
        """,
    )
    suspend fun getAllWithAmounts(): List<OccurrenceWithAmount>

    @Insert
    suspend fun insert(item: PaymentOccurrenceEntity): Long

    @Insert
    suspend fun insertAll(items: List<PaymentOccurrenceEntity>)

    @Update
    suspend fun update(item: PaymentOccurrenceEntity)

    @Query("DELETE FROM payment_occurrences WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM payment_occurrences")
    suspend fun deleteAll()
}

@Dao
interface SalaryMonthDao {

    @Query("SELECT * FROM salary_months WHERE year_month = :yearMonth")
    suspend fun get(yearMonth: YearMonth): SalaryMonthEntity?

    @Query("SELECT * FROM salary_months WHERE year_month = :yearMonth")
    fun observe(yearMonth: YearMonth): Flow<SalaryMonthEntity?>

    @Query("SELECT * FROM salary_months ORDER BY year_month")
    suspend fun getAll(): List<SalaryMonthEntity>

    @Query("SELECT * FROM salary_months WHERE payday_override IS NOT NULL")
    suspend fun getPaydayOverrides(): List<SalaryMonthEntity>

    @Upsert
    suspend fun upsert(month: SalaryMonthEntity)

    @Insert
    suspend fun insertAll(months: List<SalaryMonthEntity>)

    @Query("DELETE FROM salary_months")
    suspend fun deleteAll()
}

@Dao
interface SavingsGoalDao {

    @Query("SELECT * FROM savings_goals WHERE is_active = 1 ORDER BY id DESC LIMIT 1")
    fun observeActive(): Flow<SavingsGoalEntity?>

    @Query("SELECT * FROM savings_goals WHERE is_active = 1 ORDER BY id DESC LIMIT 1")
    suspend fun getActive(): SavingsGoalEntity?

    @Query("SELECT * FROM savings_goals ORDER BY id")
    suspend fun getAll(): List<SavingsGoalEntity>

    @Query("UPDATE savings_goals SET is_active = 0 WHERE is_active = 1")
    suspend fun deactivateAll()

    @Insert
    suspend fun insert(goal: SavingsGoalEntity): Long

    @Insert
    suspend fun insertAll(goals: List<SavingsGoalEntity>)

    @Update
    suspend fun update(goal: SavingsGoalEntity)

    @Query("DELETE FROM savings_goals")
    suspend fun deleteAll()
}

@Dao
interface AppSettingDao {

    @Query("SELECT value FROM app_settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM app_settings WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT * FROM app_settings ORDER BY `key`")
    suspend fun getAll(): List<AppSettingEntity>

    @Upsert
    suspend fun upsert(setting: AppSettingEntity)

    @Query("DELETE FROM app_settings WHERE `key` = :key")
    suspend fun delete(key: String)

    @Insert
    suspend fun insertAll(settings: List<AppSettingEntity>)

    @Query("DELETE FROM app_settings")
    suspend fun deleteAll()
}
