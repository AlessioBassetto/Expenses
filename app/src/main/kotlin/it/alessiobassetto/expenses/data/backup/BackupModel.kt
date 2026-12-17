@file:UseSerializers(InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.backup

import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.entity.AppSettingEntity
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.InternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.io.File
import java.time.Instant
import java.time.LocalDate

/** Contenuto di un file di backup: intestazione + tutte le tabelle. */
@Serializable
data class BackupFile(
    val format: String,
    val formatVersion: Int,
    val dbSchemaVersion: Int,
    val exportedAt: Instant,
    val appVersion: String,
    val data: BackupData,
)

/** Le tabelle, nell'ordine in cui vanno reinserite (prima chi è referenziato). */
@Serializable
data class BackupData(
    val categories: List<CategoryEntity>,
    val scheduledPayments: List<ScheduledPaymentEntity>,
    val externalLoans: List<ExternalLoanEntity>,
    val internalLoans: List<InternalLoanEntity>,
    val salaryMonths: List<SalaryMonthEntity>,
    val savingsGoals: List<SavingsGoalEntity>,
    val settings: List<AppSettingEntity>,
    val movements: List<MovementEntity>,
    val paymentOccurrences: List<PaymentOccurrenceEntity>,
) {
    fun summary(): BackupSummary = BackupSummary(
        movements = movements.size,
        categories = categories.size,
        scheduledPayments = scheduledPayments.size,
        paymentOccurrences = paymentOccurrences.size,
        externalLoans = externalLoans.size,
        internalLoans = internalLoans.size,
        savingsGoals = savingsGoals.size,
        firstMovement = movements.minOfOrNull { it.localDate },
        lastMovement = movements.maxOfOrNull { it.localDate },
    )
}

/** Riepilogo mostrato prima di confermare un ripristino. */
data class BackupSummary(
    val movements: Int,
    val categories: Int,
    val scheduledPayments: Int,
    val paymentOccurrences: Int,
    val externalLoans: Int,
    val internalLoans: Int,
    val savingsGoals: Int,
    val firstMovement: LocalDate?,
    val lastMovement: LocalDate?,
)

data class ExportResult(
    val bytes: Int,
    val encrypted: Boolean,
    val summary: BackupSummary,
    /** Incoerenze trovate nei dati esportati (normalmente nessuna). Il file viene scritto comunque. */
    val warnings: List<String>,
)

data class RestoreResult(
    val summary: BackupSummary,
    /** Copia dei dati presenti prima del ripristino, nella memoria privata dell'app. */
    val safetySnapshot: File,
)

/** Errori di lettura e ripristino, con messaggi pronti da mostrare. */
sealed class BackupException(message: String) : Exception(message) {
    class NotABackup : BackupException("Il file non è un backup di Expenses")
    class PassphraseRequired : BackupException("Il backup è cifrato: inserisci la passphrase")
    class WrongPassphraseOrCorrupted : BackupException("Passphrase errata oppure file danneggiato")
    class TooLarge : BackupException("Il file è troppo grande per essere un backup di Expenses")
    class UnsupportedVersion(val found: Int, val supported: Int) : BackupException(
        "Il backup viene da una versione più recente dell'app (formato $found, questa legge fino al $supported): " +
            "aggiorna l'app prima di ripristinarlo",
    )
    class Invalid(val problems: List<String>) : BackupException(
        "Il backup contiene dati incoerenti e non è stato ripristinato:\n" + problems.joinToString("\n"),
    )
}
