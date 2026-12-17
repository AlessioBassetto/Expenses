package it.alessiobassetto.expenses.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.data.repository.CategoryRepository
import it.alessiobassetto.expenses.data.repository.ExternalLoanRepository
import it.alessiobassetto.expenses.data.repository.LedgerRepository
import it.alessiobassetto.expenses.data.repository.MovementFilter
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.data.repository.PaymentOccurrenceRepository
import it.alessiobassetto.expenses.data.repository.SalaryEntry
import it.alessiobassetto.expenses.data.repository.SalaryRepository
import it.alessiobassetto.expenses.data.repository.SavingsGoalRepository
import it.alessiobassetto.expenses.data.repository.ScheduledPaymentRepository
import it.alessiobassetto.expenses.data.repository.SettingKeys
import it.alessiobassetto.expenses.data.repository.SettingsRepository
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.model.PostingMode
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class BackupManagerTest : DatabaseTest() {

    @get:Rule
    val tmp = TemporaryFolder()

    private val passphrase = "una passphrase lunga".toCharArray()

    /** Poche iterazioni: i test restano veloci, il formato è identico. */
    private fun manager(database: AppDatabase = db) =
        BackupManager(database, clock, "test", tmp.root.resolve("safety"), kdfIterations = 1_000)

    private suspend fun exportBytes(database: AppDatabase = db, pass: CharArray? = null): ByteArray =
        ByteArrayOutputStream().also { manager(database).export(it, pass) }.toByteArray()

    /**
     * Un po' di tutto: stipendio con quota fissa, centesimi, accenti, emoji, prestiti interni,
     * finanziamenti, abbonamenti e scadenze con ricorrenze pagate e posticipate, obiettivo.
     */
    private suspend fun populate(database: AppDatabase = db) {
        val ledger = LedgerRepository(database, clock)
        val categories = CategoryRepository(database)
        val settings = SettingsRepository(database)
        val salary = SalaryRepository(database, ledger, settings, clock)
        val schedules = ScheduledPaymentRepository(database, clock)
        val occurrences = PaymentOccurrenceRepository(database, ledger, clock)
        suspend fun cat(key: CategoryKey) = categories.byKey(key).id

        salary.setStandardFixedSavings(Money(30_000))
        salary.recordSalary(
            YearMonth.of(2026, 11),
            listOf(
                SalaryEntry(Money(185_000), IncomeType.SALARY, "Stipendio novembre"),
                SalaryEntry(Money(10_000), IncomeType.BONUS, "Premio"),
            ),
        )
        ledger.addExpense(
            Money(1), cat(CategoryKey.OUT_FUN),
            note = "Caramella \"pentimento\" 🍬 àèìòù",
            isAvoidable = true,
            paymentMethod = PaymentMethod.CASH,
        )
        ledger.depositToSavings(Money(50_000))
        clock.advance(Duration.ofHours(1))
        val fund = ledger.payWithSavingsFund(Money(12_000), cat(CategoryKey.MISC), note = "Multa", reason = "Multa imprevista")
        ledger.repayInternalLoan(fund.loanId, Money(2_000))

        val streaming = schedules.add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.SUBSCRIPTION,
                name = "Streaming",
                amountCents = 1_299,
                categoryId = cat(CategoryKey.SUBSCRIPTIONS),
                startDate = LocalDate.of(2026, 10, 31),
                periodUnit = PeriodUnit.MONTH,
                periodCount = 1,
                markedToCancel = true,
            ),
        )
        occurrences.markPaid(OccurrenceSource.Scheduled(streaming), LocalDate.of(2026, 11, 30))
        occurrences.postpone(OccurrenceSource.Scheduled(streaming), LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 5))
        schedules.add(
            ScheduledPaymentEntity(
                kind = ScheduledKind.PLANNED,
                name = "Bollo auto",
                amountCents = 20_000,
                isEstimate = true,
                categoryId = cat(CategoryKey.TRANSPORT),
                startDate = LocalDate.of(2027, 3, 31),
                leadDays = 14,
                postingMode = PostingMode.REMIND,
            ),
        )

        val car = ExternalLoanRepository(database, clock).add(
            ExternalLoanEntity(
                name = "Auto",
                principalCents = 1_200_000,
                installmentCents = 25_000,
                totalInstallments = 60,
                tanBps = 699,
                firstDueDate = LocalDate.of(2025, 1, 15),
                dueDayOfMonth = 15,
                paidBeforeTracking = 23,
                categoryId = cat(CategoryKey.DEBTS),
            ),
        )
        occurrences.markPaid(OccurrenceSource.Loan(car), LocalDate.of(2026, 12, 15))

        salary.setPaydayOverride(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 30))
        salary.setFixedSavingsOverride(YearMonth.of(2026, 12), Money(15_000))
        SavingsGoalRepository(database, clock).setActiveGoal(
            SavingsGoalEntity(
                name = "Cuscinetto",
                targetCents = 1_000_000,
                targetDate = LocalDate.of(2028, 6, 30),
                startDate = LocalDate.of(2026, 12, 1),
            ),
        )
        settings.put(SettingKeys.PATRON_DAY, "06-29")
        val home = categories.byKey(CategoryKey.HOME)
        categories.update(home.copy(name = "Casa & Bollette"))
    }

    // ---------- Andata e ritorno ----------

    @Test
    fun `backup in chiaro ripristinato su un telefono nuovo è identico`() = runTest {
        populate()
        val original = manager().createSnapshot().data
        val bytes = exportBytes()

        val newPhone = newDatabase()
        manager(newPhone).restore(ByteArrayInputStream(bytes), null)

        assertEquals(original, manager(newPhone).createSnapshot().data)
        val ledger = LedgerRepository(newPhone, clock)
        assertEquals(LedgerRepository(db, clock).balance(Pot.AVAILABLE), ledger.balance(Pot.AVAILABLE))
        assertEquals(Money(70_000), ledger.balance(Pot.SAVINGS))
        // La ricerca funziona anche sui dati ripristinati (nota normalizzata ricalcolata).
        assertEquals(1, ledger.search(MovementFilter(noteQuery = "pentimento")).size)
    }

    @Test
    fun `backup cifrato ripristinato su un telefono nuovo è identico`() = runTest {
        populate()
        val original = manager().createSnapshot().data
        val bytes = exportBytes(pass = passphrase)

        assertTrue(BackupCrypto.isEncrypted(bytes))
        assertFalse("Streaming" in bytes.decodeToString(), "Il contenuto non deve essere leggibile")

        val newPhone = newDatabase()
        manager(newPhone).restore(ByteArrayInputStream(bytes), passphrase)
        assertEquals(original, manager(newPhone).createSnapshot().data)
    }

    @Test
    fun `il JSON in chiaro è leggibile e non contiene dati derivati`() = runTest {
        populate()
        val text = exportBytes().decodeToString()
        assertContains(text, "\"format\": \"expenses-backup\"")
        assertContains(text, "\"localDate\": \"2026-12-17\"")
        assertContains(text, "\"amountCents\": 1,")
        assertContains(text, "\"yearMonth\": \"2026-12\"")
        assertContains(text, "\"fixedSavingsOverrideCents\": 15000")
        assertContains(text, "\"postponedTo\": \"2027-01-05\"")
        assertContains(text, "🍬 àèìòù")
        assertFalse("noteSearch" in text)
    }

    @Test
    fun `l'esportazione di dati normali non segnala incoerenze`() = runTest {
        populate()
        val result = manager().export(ByteArrayOutputStream(), null)
        assertEquals(emptyList(), result.warnings)
        assertEquals(10, result.summary.movements)
        assertEquals(2, result.summary.scheduledPayments)
        assertEquals(3, result.summary.paymentOccurrences)
        assertEquals(LocalDate.of(2026, 12, 17), result.summary.lastMovement)
    }

    // ---------- Ripristino: sostituzione e copia di sicurezza ----------

    @Test
    fun `il ripristino sostituisce i dati e salva una copia di quelli precedenti`() = runTest {
        populate()
        val backup = exportBytes()
        val phoneData = manager().createSnapshot().data

        // Sul secondo telefono ci sono dati diversi, che verranno sostituiti.
        val other = newDatabase()
        LedgerRepository(other, clock).addExpense(Money(999), CategoryRepository(other).byKey(CategoryKey.GROCERIES).id)
        val otherBefore = manager(other).createSnapshot().data

        val result = manager(other).restore(ByteArrayInputStream(backup), null)

        assertEquals(phoneData, manager(other).createSnapshot().data)
        assertTrue(result.safetySnapshot.isFile)
        val saved = BackupCodec.decode(result.safetySnapshot.readBytes())
        assertEquals(otherBefore.movements.map { it.amountCents }, saved.data.movements.map { it.amountCents })
    }

    @Test
    fun `restano solo le ultime 3 copie di sicurezza`() = runTest {
        populate()
        val backup = exportBytes()
        repeat(5) {
            clock.advance(Duration.ofMinutes(1))
            manager().restore(ByteArrayInputStream(backup), null)
        }
        assertEquals(BackupManager.MAX_SAFETY_SNAPSHOTS, manager().safetySnapshots().size)
    }

    // ---------- Errori ----------

    @Test
    fun `passphrase errata`() = runTest {
        populate()
        val bytes = exportBytes(pass = passphrase)
        assertFailsWith<BackupException.WrongPassphraseOrCorrupted> {
            manager().read(ByteArrayInputStream(bytes), "passphrase sbagliata".toCharArray())
        }
    }

    @Test
    fun `backup cifrato senza passphrase`() = runTest {
        val bytes = exportBytes(pass = passphrase)
        assertFailsWith<BackupException.PassphraseRequired> { manager().read(ByteArrayInputStream(bytes), null) }
    }

    @Test
    fun `un solo byte modificato rende il file illeggibile`() = runTest {
        populate()
        val bytes = exportBytes(pass = passphrase)
        listOf(12, bytes.size / 2, bytes.size - 1).forEach { index ->
            val tampered = bytes.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            assertFailsWith<BackupException.WrongPassphraseOrCorrupted>("byte $index") {
                manager().read(ByteArrayInputStream(tampered), passphrase)
            }
        }
    }

    @Test
    fun `file che non sono backup`() = runTest {
        val notBackups = listOf(
            ByteArray(0),
            Random(42).nextBytes(500),
            "{\"hello\": 1}".encodeToByteArray(),
            "[1, 2, 3]".encodeToByteArray(),
            "{\"format\": \"altra-app\", \"formatVersion\": 1}".encodeToByteArray(),
            exportBytes(pass = passphrase).copyOf(20),
        )
        notBackups.forEachIndexed { i, bytes ->
            assertFailsWith<BackupException.NotABackup>("caso $i") { manager().read(ByteArrayInputStream(bytes), passphrase) }
        }
    }

    @Test
    fun `backup di una versione futura dell'app rifiutato con messaggio chiaro`() = runTest {
        val json = editJson(exportBytes()) { root -> JsonObject(root + ("formatVersion" to JsonPrimitive(99))) }
        val error = assertFailsWith<BackupException.UnsupportedVersion> { manager().read(ByteArrayInputStream(json), null) }
        assertEquals(99, error.found)
    }

    @Test
    fun `dati incoerenti rifiutati senza toccare il database`() = runTest {
        populate()
        val before = manager().createSnapshot().data
        val broken = editJson(exportBytes()) { root ->
            editFirstMovement(root) { JsonObject(it + ("categoryId" to JsonPrimitive(9_999))) }
        }
        val error = assertFailsWith<BackupException.Invalid> { manager().restore(ByteArrayInputStream(broken), null) }
        assertTrue(error.problems.any { "categoria #9999 inesistente" in it }, error.problems.toString())
        assertEquals(before, manager().createSnapshot().data)
        assertTrue(manager().safetySnapshots().isEmpty(), "Nessuna copia di sicurezza se il file è rifiutato")
    }

    @Test
    fun `campo sconosciuto o importo negativo rifiutati`() = runTest {
        populate()
        val unknownField = editJson(exportBytes()) { root -> editFirstMovement(root) { JsonObject(it + ("hacked" to JsonPrimitive(true))) } }
        assertFailsWith<BackupException.Invalid> { manager().read(ByteArrayInputStream(unknownField), null) }

        val negative = editJson(exportBytes()) { root -> editFirstMovement(root) { JsonObject(it + ("amountCents" to JsonPrimitive(-5))) } }
        val error = assertFailsWith<BackupException.Invalid> { manager().read(ByteArrayInputStream(negative), null) }
        assertTrue(error.problems.any { "maggiore di zero" in it })
    }

    @Test
    fun `ricorrenza pagata da un movimento inesistente rifiutata`() = runTest {
        populate()
        val broken = editJson(exportBytes()) { root ->
            editTable(root, "paymentOccurrences", { it["status"] == JsonPrimitive("PAID") }) {
                JsonObject(it + ("movementId" to JsonPrimitive(9_999)))
            }
        }
        val error = assertFailsWith<BackupException.Invalid> { manager().read(ByteArrayInputStream(broken), null) }
        assertTrue(error.problems.any { "movimento #9999 inesistente" in it }, error.problems.toString())
    }

    @Test
    fun `due quote fisse nello stesso mese rifiutate`() = runTest {
        populate()
        // L'accantonamento libero diventa una seconda quota fissa di novembre.
        val broken = editJson(exportBytes()) { root ->
            editTable(root, "movements", { it["kind"] == JsonPrimitive("TRANSFER") && it["salaryYearMonth"] == JsonNull && it["internalLoanId"] == JsonNull }) {
                JsonObject(it + ("salaryYearMonth" to JsonPrimitive("2026-11")))
            }
        }
        val error = assertFailsWith<BackupException.Invalid> { manager().read(ByteArrayInputStream(broken), null) }
        assertTrue(error.problems.any { "registrata più volte" in it }, error.problems.toString())
    }

    @Test
    fun `passphrase troppo corta rifiutata`() = runTest {
        assertFailsWith<IllegalArgumentException> { exportBytes(pass = "corta".toCharArray()) }
    }

    @Test
    fun `nome file suggerito`() {
        assertEquals("expenses-backup-2026-12-17.expbak", manager().suggestedFileName(encrypted = true))
        assertEquals("expenses-backup-2026-12-17.json", manager().suggestedFileName(encrypted = false))
    }

    // ---------- Utilità ----------

    private fun editJson(bytes: ByteArray, change: (JsonObject) -> JsonObject): ByteArray {
        val root = BackupCodec.json.parseToJsonElement(bytes.decodeToString()).jsonObject
        return BackupCodec.json.encodeToString(JsonObject.serializer(), change(root)).encodeToByteArray()
    }

    private fun editFirstMovement(root: JsonObject, change: (JsonObject) -> JsonObject): JsonObject =
        editTable(root, "movements", { true }, change)

    /** Modifica la prima riga di [table] che soddisfa [where]. */
    private fun editTable(
        root: JsonObject,
        table: String,
        where: (JsonObject) -> Boolean,
        change: (JsonObject) -> JsonObject,
    ): JsonObject {
        val data = root.getValue("data").jsonObject
        val rows = data.getValue(table).jsonArray.map { it.jsonObject }
        val index = rows.indexOfFirst(where)
        check(index >= 0) { "Nessuna riga di $table corrisponde" }
        val edited = JsonArray(rows.mapIndexed { i, row -> if (i == index) change(row) else row })
        return JsonObject(root + ("data" to JsonObject(data + (table to edited))))
    }
}
