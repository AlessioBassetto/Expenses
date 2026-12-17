package it.alessiobassetto.expenses.data.backup

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.engine.text.SearchText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Esportazione e ripristino dei dati.
 *
 * Il ripristino SOSTITUISCE tutti i dati (non li unisce): prima valida l'intero file,
 * poi salva una copia di sicurezza dei dati attuali, poi sostituisce tutto in un'unica
 * transazione. Se qualcosa va storto a metà, il database torna com'era.
 */
class BackupManager(
    private val db: AppDatabase,
    private val clock: Clock,
    private val appVersion: String,
    private val safetyDir: File,
    private val kdfIterations: Int = BackupCrypto.DEFAULT_ITERATIONS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        const val MIN_PASSPHRASE_LENGTH = 8
        const val MAX_FILE_BYTES = 64 * 1024 * 1024
        const val MAX_SAFETY_SNAPSHOTS = 3
        const val ENCRYPTED_EXTENSION = "expbak"
        const val PLAIN_EXTENSION = "json"
    }

    /** Fotografia coerente di tutte le tabelle (letta in una transazione). */
    suspend fun createSnapshot(): BackupFile = db.withTransaction {
        BackupFile(
            format = BackupCodec.FORMAT_ID,
            formatVersion = BackupCodec.FORMAT_VERSION,
            dbSchemaVersion = AppDatabase.VERSION,
            exportedAt = Instant.now(clock),
            appVersion = appVersion,
            data = BackupData(
                categories = db.categoryDao().getAll(),
                scheduledPayments = db.scheduledPaymentDao().getAll(),
                externalLoans = db.externalLoanDao().getAll(),
                internalLoans = db.internalLoanDao().getAll(),
                salaryMonths = db.salaryMonthDao().getAll(),
                savingsGoals = db.savingsGoalDao().getAll(),
                settings = db.appSettingDao().getAll(),
                movements = db.movementDao().getAll(),
                paymentOccurrences = db.paymentOccurrenceDao().getAll(),
            ),
        )
    }

    /** Senza passphrase produce JSON leggibile; con passphrase il contenitore cifrato. */
    suspend fun encode(file: BackupFile, passphrase: CharArray?): ByteArray = withContext(io) {
        val json = BackupCodec.encode(file)
        if (passphrase == null) {
            json
        } else {
            require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
                "La passphrase deve avere almeno $MIN_PASSPHRASE_LENGTH caratteri"
            }
            BackupCrypto.encrypt(json, passphrase, kdfIterations)
        }
    }

    suspend fun export(output: OutputStream, passphrase: CharArray?): ExportResult {
        val snapshot = createSnapshot()
        val bytes = encode(snapshot, passphrase)
        withContext(io) {
            output.write(bytes)
            output.flush()
        }
        return ExportResult(
            bytes = bytes.size,
            encrypted = passphrase != null,
            summary = snapshot.data.summary(),
            warnings = BackupValidator.validate(snapshot),
        )
    }

    /** Legge e valida un backup senza modificare nulla: serve per mostrare il riepilogo. */
    suspend fun read(input: InputStream, passphrase: CharArray?): BackupFile = withContext(io) {
        decode(readLimited(input), passphrase)
    }

    fun decode(bytes: ByteArray, passphrase: CharArray?): BackupFile {
        val json = if (BackupCrypto.isEncrypted(bytes)) {
            if (passphrase == null || passphrase.isEmpty()) throw BackupException.PassphraseRequired()
            BackupCrypto.decrypt(bytes, passphrase)
        } else {
            bytes
        }
        val file = BackupCodec.decode(json)
        val problems = BackupValidator.validate(file)
        if (problems.isNotEmpty()) throw BackupException.Invalid(problems)
        return file
    }

    suspend fun restore(file: BackupFile): RestoreResult {
        val problems = BackupValidator.validate(file)
        if (problems.isNotEmpty()) throw BackupException.Invalid(problems)

        val safety = writeSafetySnapshot()
        val d = file.data
        db.withTransaction {
            // Cancellazione dai figli ai genitori, inserimento al contrario.
            db.paymentOccurrenceDao().deleteAll()
            db.movementDao().deleteAll()
            db.appSettingDao().deleteAll()
            db.savingsGoalDao().deleteAll()
            db.salaryMonthDao().deleteAll()
            db.internalLoanDao().deleteAll()
            db.externalLoanDao().deleteAll()
            db.scheduledPaymentDao().deleteAll()
            db.categoryDao().deleteAll()

            db.categoryDao().insertAll(d.categories)
            db.scheduledPaymentDao().insertAll(d.scheduledPayments)
            db.externalLoanDao().insertAll(d.externalLoans)
            db.internalLoanDao().insertAll(d.internalLoans)
            db.salaryMonthDao().insertAll(d.salaryMonths)
            db.savingsGoalDao().insertAll(d.savingsGoals)
            db.appSettingDao().insertAll(d.settings)
            // La nota normalizzata per la ricerca non è nel file: si ricalcola qui.
            db.movementDao().insertAll(d.movements.map { it.copy(noteSearch = SearchText.normalize(it.note)) })
            db.paymentOccurrenceDao().insertAll(d.paymentOccurrences)
        }
        return RestoreResult(d.summary(), safety)
    }

    suspend fun restore(input: InputStream, passphrase: CharArray?): RestoreResult = restore(read(input, passphrase))

    // ---------- File scelti con il selettore di sistema (Storage Access Framework) ----------

    suspend fun exportTo(resolver: ContentResolver, uri: Uri, passphrase: CharArray?): ExportResult =
        withContext(io) {
            resolver.openOutputStream(uri, "wt")?.use { export(it, passphrase) }
                ?: throw IOException("Impossibile scrivere il file scelto")
        }

    suspend fun readFrom(resolver: ContentResolver, uri: Uri, passphrase: CharArray?): BackupFile =
        withContext(io) {
            resolver.openInputStream(uri)?.use { read(it, passphrase) }
                ?: throw IOException("Impossibile leggere il file scelto")
        }

    fun suggestedFileName(encrypted: Boolean, date: LocalDate = LocalDate.now(clock)): String =
        "expenses-backup-$date.${if (encrypted) ENCRYPTED_EXTENSION else PLAIN_EXTENSION}"

    /** Copie di sicurezza create dai ripristini, dalla più recente. */
    fun safetySnapshots(): List<File> =
        safetyDir.listFiles { f -> f.name.startsWith("pre-restore-") }?.sortedByDescending { it.name } ?: emptyList()

    // ---------- Interni ----------

    private suspend fun writeSafetySnapshot(): File {
        val bytes = BackupCodec.encode(createSnapshot())
        return withContext(io) {
            safetyDir.mkdirs()
            val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(clock.zone).format(Instant.now(clock))
            var file = File(safetyDir, "pre-restore-$stamp.json")
            var counter = 1
            while (file.exists()) file = File(safetyDir, "pre-restore-$stamp-${counter++}.json")
            file.writeBytes(bytes)
            safetySnapshots().drop(MAX_SAFETY_SNAPSHOTS).forEach { it.delete() }
            file
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_FILE_BYTES) throw BackupException.TooLarge()
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
