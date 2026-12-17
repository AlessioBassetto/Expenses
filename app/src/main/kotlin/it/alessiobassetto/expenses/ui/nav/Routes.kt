package it.alessiobassetto.expenses.ui.nav

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.net.toUri
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import it.alessiobassetto.expenses.MainActivity
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.ui.quickadd.QuickAddActivity
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth

/** Destinazioni dell'app. Sono serializzabili: la pila di navigazione sopravvive alla rotazione. */
@Serializable sealed interface Route : NavKey

@Serializable data object DashboardRoute : Route
@Serializable data object MovementsRoute : Route
@Serializable data object DebtsRoute : Route
@Serializable data object RealityRoute : Route

@Serializable data class AlertsRoute(val focus: String? = null) : Route
@Serializable data object SettingsRoute : Route
@Serializable data class MovementEditRoute(val id: Long? = null, val kind: MovementKind = MovementKind.EXPENSE) : Route
@Serializable data object ScheduledListRoute : Route
@Serializable data class ScheduledFormRoute(val id: Long? = null, val kind: ScheduledKind = ScheduledKind.PLANNED) : Route
@Serializable data class LoanDetailRoute(val id: Long) : Route
@Serializable data class LoanFormRoute(val id: Long? = null) : Route
@Serializable data class SalaryRoute(val month: String? = null) : Route
@Serializable data object GoalRoute : Route
@Serializable data object MistakeWallRoute : Route
@Serializable data object CategoriesRoute : Route
@Serializable data object BackupRoute : Route
@Serializable data object UpdatesRoute : Route

enum class Tab(val route: Route, val title: String) {
    DASHBOARD(DashboardRoute, "Dashboard"),
    MOVEMENTS(MovementsRoute, "Movimenti"),
    DEBTS(DebtsRoute, "Debiti & Fondo"),
    REALITY(RealityRoute, "Dura Realtà"),
}

/** Spostamenti tra schermate; disponibile a tutte tramite [LocalNav]. */
class Navigator(private val backStack: NavBackStack<NavKey>, private val context: Context) {

    fun go(route: Route) {
        if (backStack.lastOrNull() != route) backStack.add(route)
    }

    fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    /** Le schede principali stanno sopra la Dashboard: indietro riporta lì, poi esce. */
    fun tab(tab: Tab) {
        val target = if (tab == Tab.DASHBOARD) listOf(DashboardRoute) else listOf(DashboardRoute, tab.route)
        if (backStack.toList() == target) return
        backStack.clear()
        backStack.addAll(target)
    }

    /** Apre una destinazione arrivata da widget o notifica, sopra la scheda giusta. */
    fun open(route: Route) {
        backStack.clear()
        backStack.add(DashboardRoute)
        if (route != DashboardRoute) backStack.add(route)
    }

    fun quickAdd() {
        context.startActivity(Intent(context, QuickAddActivity::class.java))
    }
}

val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator non fornito") }

/** Collegamenti diretti da widget e notifiche: solo intent espliciti verso le activity dell'app. */
object DeepLinks {
    private const val PREFIX = "it.alessiobassetto.expenses."
    const val EXTRA_DESTINATION = PREFIX + "DESTINATION"
    const val EXTRA_ALERT = PREFIX + "ALERT"
    const val EXTRA_MONTH = PREFIX + "MONTH"

    const val DASHBOARD = "dashboard"
    const val ALERTS = "alerts"
    const val SALARY = "salary"
    const val BACKUP = "backup"
    const val UPDATES = "updates"

    /** Chiave stabile di un avviso: tipo, sorgente e data di scadenza. */
    fun alertKey(kind: AlertKind, sourceId: Long, dueDate: LocalDate): String = "${kind.name}:$sourceId:$dueDate"

    fun main(context: Context, destination: String, alert: String? = null, month: YearMonth? = null): Intent =
        Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_DESTINATION, destination)
            alert?.let { putExtra(EXTRA_ALERT, it) }
            month?.let { putExtra(EXTRA_MONTH, it.toString()) }
            // Dati diversi = PendingIntent diversi per ogni scadenza del widget (nessuno schema pubblico).
            data = "expenses-internal:$destination/${alert ?: ""}/${month ?: ""}".toUri()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    fun quickAdd(context: Context): Intent =
        Intent(context, QuickAddActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

    fun routeFor(intent: Intent?): Route? {
        val extras = intent?.extras ?: return null
        return when (extras.getString(EXTRA_DESTINATION)) {
            DASHBOARD -> DashboardRoute
            ALERTS -> AlertsRoute(focus = extras.getString(EXTRA_ALERT))
            SALARY -> SalaryRoute(month = extras.getString(EXTRA_MONTH))
            BACKUP -> BackupRoute
            UPDATES -> UpdatesRoute
            else -> null
        }
    }
}
