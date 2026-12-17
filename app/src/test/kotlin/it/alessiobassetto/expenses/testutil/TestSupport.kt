package it.alessiobassetto.expenses.testutil

import androidx.test.core.app.ApplicationProvider
import it.alessiobassetto.expenses.data.db.AppDatabase
import org.junit.After
import org.junit.Before
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Orologio controllabile dai test, fuso orario italiano. */
class MutableClock(
    var now: Instant,
    private val zoneId: ZoneId = ZoneId.of("Europe/Rome"),
) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

/** Base per i test che usano un database Room in memoria (con le 8 categorie iniziali). */
abstract class DatabaseTest {
    protected lateinit var db: AppDatabase
    protected val clock = MutableClock(Instant.parse("2026-12-17T10:00:00Z"))
    private val extraDatabases = mutableListOf<AppDatabase>()

    @Before
    fun openDatabase() {
        db = newDatabase()
    }

    @After
    fun closeDatabases() {
        db.close()
        extraDatabases.forEach { it.close() }
    }

    /** Un secondo database vuoto, per simulare il telefono nuovo su cui ripristinare. */
    protected fun newDatabase(): AppDatabase =
        AppDatabase.buildInMemory(ApplicationProvider.getApplicationContext()).also {
            if (::db.isInitialized) extraDatabases += it
        }
}
