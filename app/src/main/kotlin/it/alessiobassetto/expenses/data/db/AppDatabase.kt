package it.alessiobassetto.expenses.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import it.alessiobassetto.expenses.data.db.dao.AppSettingDao
import it.alessiobassetto.expenses.data.db.dao.CategoryDao
import it.alessiobassetto.expenses.data.db.dao.ExternalLoanDao
import it.alessiobassetto.expenses.data.db.dao.InternalLoanDao
import it.alessiobassetto.expenses.data.db.dao.MovementDao
import it.alessiobassetto.expenses.data.db.dao.PaymentOccurrenceDao
import it.alessiobassetto.expenses.data.db.dao.SalaryMonthDao
import it.alessiobassetto.expenses.data.db.dao.SavingsGoalDao
import it.alessiobassetto.expenses.data.db.dao.ScheduledPaymentDao
import it.alessiobassetto.expenses.data.db.entity.AppSettingEntity
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.InternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey

@Database(
    entities = [
        CategoryEntity::class,
        MovementEntity::class,
        ScheduledPaymentEntity::class,
        PaymentOccurrenceEntity::class,
        ExternalLoanEntity::class,
        InternalLoanEntity::class,
        SalaryMonthEntity::class,
        SavingsGoalEntity::class,
        AppSettingEntity::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun categoryDao(): CategoryDao
    abstract fun movementDao(): MovementDao
    abstract fun scheduledPaymentDao(): ScheduledPaymentDao
    abstract fun paymentOccurrenceDao(): PaymentOccurrenceDao
    abstract fun externalLoanDao(): ExternalLoanDao
    abstract fun internalLoanDao(): InternalLoanDao
    abstract fun salaryMonthDao(): SalaryMonthDao
    abstract fun savingsGoalDao(): SavingsGoalDao
    abstract fun appSettingDao(): AppSettingDao

    companion object {
        /** Ogni modifica allo schema: +1 qui, una Migration in [AppMigrations] e il suo test. */
        const val VERSION = 1
        const val FILE_NAME = "expenses.db"

        /**
         * Nessun fallbackToDestructiveMigration(): se una migrazione manca, l'app si ferma
         * invece di cancellare in silenzio tutti i dati.
         */
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, FILE_NAME)
                .addMigrations(*AppMigrations.ALL)
                .addCallback(SeedCallback)
                .build()

        /** Database in memoria per i test. */
        fun buildInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                .addCallback(SeedCallback)
                .allowMainThreadQueries()
                .build()
    }
}

/** Alla creazione del database inserisce le 8 macro-categorie predefinite. */
internal object SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        CategoryKey.entries.forEachIndexed { index, key ->
            db.execSQL(
                """
                INSERT INTO categories (system_key, name, icon_key, color_hex, is_essential, sort_order, is_archived)
                VALUES (?, ?, ?, ?, ?, ?, 0)
                """.trimIndent(),
                arrayOf<Any>(key.name, key.defaultName, key.iconKey, key.colorHex, if (key.isEssential) 1 else 0, index + 1),
            )
        }
    }
}
