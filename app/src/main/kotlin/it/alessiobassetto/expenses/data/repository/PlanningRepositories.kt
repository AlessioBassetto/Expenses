package it.alessiobassetto.expenses.data.repository

import androidx.room.withTransaction
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.AppSettingEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.engine.model.AllocationScenario
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.money.Money
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Una voce dello stipendio del mese: lo stipendio nominale o un extra (straordinari, 13ª, bonus...). */
data class SalaryEntry(val amount: Money, val type: IncomeType, val note: String = "")

/** Movimenti creati registrando lo stipendio. */
data class SalaryRecorded(val incomeIds: List<Long>, val fixedSavingsId: Long?)

/**
 * Stipendio del mese e uscita fissa di risparmio: la quota standard sta nelle impostazioni,
 * la rettifica del singolo mese in salary_months, la quota accantonata nel registro.
 */
class SalaryRepository(
    private val db: AppDatabase,
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    private val dao = db.salaryMonthDao()
    private val movements = db.movementDao()

    suspend fun get(month: YearMonth): SalaryMonthEntity? = dao.get(month)

    fun observe(month: YearMonth): Flow<SalaryMonthEntity?> = dao.observe(month)

    /** Entrate (stipendio ed extra) registrate per quel mese. */
    suspend fun salaryEntries(month: YearMonth): List<MovementEntity> = movements.salaryEntries(month)

    /** Lo stipendio nominale di quel mese è già stato inserito? (Banner e notifica del giorno di paga.) */
    suspend fun isSalaryRecorded(month: YearMonth): Boolean =
        movements.salaryEntries(month).any { it.incomeType == IncomeType.SALARY }

    // ---------- Uscita fissa di risparmio ----------

    suspend fun standardFixedSavings(): Money = Money(settings.getLong(SettingKeys.FIXED_SAVINGS_MONTHLY_CENTS) ?: 0L)

    /** Quota da mettere da parte ogni mese (zero = nessuna uscita fissa). Vale dai prossimi stipendi. */
    suspend fun setStandardFixedSavings(amount: Money) =
        settings.putLong(SettingKeys.FIXED_SAVINGS_MONTHLY_CENTS, amount.cents)

    /** Quota che vale per il mese: la rettifica del mese se c'è, altrimenti quella standard. */
    suspend fun fixedSavingsFor(month: YearMonth): Money =
        dao.get(month)?.fixedSavingsOverrideCents?.let(::Money) ?: standardFixedSavings()

    /** Trasferimento della quota fissa già accantonata per il mese, se c'è. */
    suspend fun fixedSavingsMovement(month: YearMonth): MovementEntity? = movements.fixedSavingsFor(month)

    /**
     * Registra lo stipendio del mese (con eventuali extra) e accantona la quota fissa nel Fondo,
     * tutto in un'unica transazione. Gli extra arrivati dopo (13ª, bonus...) si registrano allo
     * stesso modo e non creano una seconda quota. Cascata e avviso di sostenibilità li calcola
     * il motore prima della conferma.
     */
    suspend fun recordSalary(
        month: YearMonth,
        entries: List<SalaryEntry>,
        occurredAt: Instant = Instant.now(clock),
    ): SalaryRecorded = db.withTransaction {
        if (entries.isEmpty()) throw InvalidDataException(listOf("Nessuna voce dello stipendio da registrare"))
        if (entries.none { it.type == IncomeType.SALARY } && !isSalaryRecorded(month)) {
            throw InvalidDataException(listOf("Manca lo stipendio nominale del mese"))
        }
        val incomeIds = entries.map { ledger.addIncome(it.amount, it.type, month, it.note, occurredAt) }
        val quota = fixedSavingsFor(month)
        val quotaId = if (quota.isPositive && movements.fixedSavingsFor(month) == null) {
            ledger.recordFixedSavings(month, quota, occurredAt)
        } else {
            null
        }
        SalaryRecorded(incomeIds, quotaId)
    }

    /**
     * Rettifica la quota fissa di un singolo mese: [Money.ZERO] la sospende, null torna alla quota standard.
     * Se lo stipendio del mese è già registrato, la quota accantonata si adegua nella stessa transazione
     * (corretta, cancellata o creata). Il Fondo non può andare sotto zero.
     */
    suspend fun setFixedSavingsOverride(month: YearMonth, amount: Money?) {
        db.withTransaction {
            val updated = (dao.get(month) ?: SalaryMonthEntity(month)).copy(fixedSavingsOverrideCents = amount?.cents)
            requireValid(DataRules.salaryMonth(updated))
            dao.upsert(updated)

            val target = fixedSavingsFor(month)
            val transferred = movements.fixedSavingsFor(month)
            when {
                transferred == null -> if (target.isPositive && isSalaryRecorded(month)) {
                    ledger.recordFixedSavings(month, target)
                }
                target.isZero -> ledger.delete(transferred.id)
                target.cents != transferred.amountCents -> ledger.update(transferred.copy(amountCents = target.cents))
            }
        }
    }

    // ---------- Giorno di paga e piano ----------

    /** Corregge (o con null ripristina) il giorno di paga di un singolo mese. */
    suspend fun setPaydayOverride(month: YearMonth, day: LocalDate?) {
        val updated = (dao.get(month) ?: SalaryMonthEntity(month)).copy(paydayOverride = day)
        requireValid(DataRules.salaryMonth(updated))
        dao.upsert(updated)
    }

    /** Piano extra recupero debiti scelto per il mese (uno dei 3 scenari, eventualmente ritoccato). */
    suspend fun savePlan(
        month: YearMonth,
        scenario: AllocationScenario,
        internalRepay: Money,
        externalExtra: Money,
        savings: Money,
        confirmedAt: Instant = Instant.now(clock),
    ) {
        val updated = (dao.get(month) ?: SalaryMonthEntity(month)).copy(
            plannedScenario = scenario,
            plannedInternalRepayCents = internalRepay.cents,
            plannedExternalExtraCents = externalExtra.cents,
            plannedSavingsCents = savings.cents,
            planConfirmedAt = confirmedAt,
        )
        requireValid(DataRules.salaryMonth(updated))
        dao.upsert(updated)
    }
}

/** Obiettivo di risparmio: uno solo attivo alla volta. */
class SavingsGoalRepository(private val db: AppDatabase, private val clock: Clock) {

    private val dao = db.savingsGoalDao()

    fun observeActive(): Flow<SavingsGoalEntity?> = dao.observeActive()

    suspend fun getActive(): SavingsGoalEntity? = dao.getActive()

    /** Imposta un nuovo obiettivo attivo; i precedenti restano nello storico come non attivi. */
    suspend fun setActiveGoal(goal: SavingsGoalEntity): Long = db.withTransaction {
        val now = Instant.now(clock)
        val toInsert = goal.copy(id = 0, name = goal.name.trim(), isActive = true, createdAt = now, updatedAt = now)
        requireValid(DataRules.savingsGoal(toInsert))
        dao.deactivateAll()
        dao.insert(toInsert)
    }

    suspend fun update(goal: SavingsGoalEntity) {
        val updated = goal.copy(name = goal.name.trim(), updatedAt = Instant.now(clock))
        requireValid(DataRules.savingsGoal(updated))
        dao.update(updated)
    }
}

/**
 * Chiavi delle impostazioni che descrivono le tue finanze: stanno nel database e quindi nel backup.
 * Quelle del solo dispositivo (tema, blocco, privacy del widget, aggiornamenti) vanno in DataStore.
 */
object SettingKeys {
    /** Uscita fissa di risparmio mensile, in centesimi. */
    const val FIXED_SAVINGS_MONTHLY_CENTS = "savings.fixed_monthly_cents"

    /** Preavviso predefinito delle scadenze, in giorni. */
    const val ALERTS_DEFAULT_LEAD_DAYS = "alerts.default_lead_days"

    /** Ora della notifica giornaliera (0–23). */
    const val ALERTS_NOTIFY_HOUR = "alerts.notify_hour"

    const val PAYDAY_RULE = "salary.payday_rule"
    const val PATRON_DAY = "calendar.patron_day"
    const val MICRO_EXPENSE_THRESHOLD_CENTS = "reality.micro_expense_threshold_cents"
}

class SettingsRepository(db: AppDatabase) {

    private val dao = db.appSettingDao()

    suspend fun get(key: String): String? = dao.get(key)

    fun observe(key: String): Flow<String?> = dao.observe(key)

    suspend fun put(key: String, value: String) {
        val setting = AppSettingEntity(key, value)
        requireValid(DataRules.setting(setting))
        dao.upsert(setting)
    }

    suspend fun remove(key: String) = dao.delete(key)

    suspend fun getLong(key: String): Long? = get(key)?.toLongOrNull()

    suspend fun putLong(key: String, value: Long) = put(key, value.toString())
}
