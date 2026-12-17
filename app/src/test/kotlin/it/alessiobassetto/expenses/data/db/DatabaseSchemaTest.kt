package it.alessiobassetto.expenses.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.testutil.DatabaseTest
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class DatabaseSchemaTest : DatabaseTest() {

    @Test
    fun `alla creazione ci sono le 8 macro-categorie in ordine`() = runTest {
        val categories = db.categoryDao().getAll()
        assertEquals(CategoryKey.entries.toList(), categories.map { it.systemKey })
        assertEquals(
            listOf(
                "Casa & Utenze", "Spesa & Alimentari", "Fuori casa & Svago", "Trasporti & Auto",
                "Abbonamenti & Servizi", "Salute & Persona", "Rate & Debiti", "Imprevisti & Varie",
            ),
            categories.map { it.name },
        )
        assertEquals((1..8).toList(), categories.map { it.sortOrder })
        val essential = categories.filter { it.isEssential }.mapNotNull { it.systemKey }.toSet()
        assertEquals(
            setOf(CategoryKey.HOME, CategoryKey.GROCERIES, CategoryKey.TRANSPORT, CategoryKey.HEALTH, CategoryKey.DEBTS),
            essential,
        )
    }

    @Test
    fun `lo schema della versione corrente è esportato e versionato`() {
        val schema = File("schemas/${AppDatabase::class.qualifiedName}/${AppDatabase.VERSION}.json")
        assertTrue(schema.isFile, "Manca ${schema.path}: compila il progetto e aggiungi il file a git")
        val text = schema.readText()
        listOf(
            "movements", "categories", "scheduled_payments", "payment_occurrences", "external_loans",
            "internal_loans", "salary_months", "savings_goals", "app_settings",
        ).forEach { table -> assertTrue("\"tableName\": \"$table\"" in text, "Tabella $table assente dallo schema") }
    }
}
