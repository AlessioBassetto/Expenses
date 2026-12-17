package it.alessiobassetto.expenses.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.ui.alerts.AlertsScreen
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.LocalSnackbar
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.dashboard.DashboardScreen
import it.alessiobassetto.expenses.ui.debts.DebtsScreen
import it.alessiobassetto.expenses.ui.debts.LoanDetailScreen
import it.alessiobassetto.expenses.ui.debts.LoanFormScreen
import it.alessiobassetto.expenses.ui.goal.GoalScreen
import it.alessiobassetto.expenses.ui.movements.MovementEditScreen
import it.alessiobassetto.expenses.ui.movements.MovementsScreen
import it.alessiobassetto.expenses.ui.nav.AlertsRoute
import it.alessiobassetto.expenses.ui.nav.BackupRoute
import it.alessiobassetto.expenses.ui.nav.UpdatesRoute
import it.alessiobassetto.expenses.ui.nav.CategoriesRoute
import it.alessiobassetto.expenses.ui.nav.DashboardRoute
import it.alessiobassetto.expenses.ui.nav.DebtsRoute
import it.alessiobassetto.expenses.ui.nav.GoalRoute
import it.alessiobassetto.expenses.ui.nav.LoanDetailRoute
import it.alessiobassetto.expenses.ui.nav.LoanFormRoute
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.MistakeWallRoute
import it.alessiobassetto.expenses.ui.nav.MovementEditRoute
import it.alessiobassetto.expenses.ui.nav.MovementsRoute
import it.alessiobassetto.expenses.ui.nav.RealityRoute
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.nav.ScheduledFormRoute
import it.alessiobassetto.expenses.ui.nav.ScheduledListRoute
import it.alessiobassetto.expenses.ui.nav.SettingsRoute
import it.alessiobassetto.expenses.ui.nav.Tab
import it.alessiobassetto.expenses.ui.reality.MistakeWallScreen
import it.alessiobassetto.expenses.ui.reality.RealityScreen
import it.alessiobassetto.expenses.ui.salary.SalaryScreen
import it.alessiobassetto.expenses.ui.scheduled.ScheduledFormScreen
import it.alessiobassetto.expenses.ui.scheduled.ScheduledListScreen
import it.alessiobassetto.expenses.ui.settings.BackupScreen
import it.alessiobassetto.expenses.ui.settings.UpdatesScreen
import it.alessiobassetto.expenses.ui.settings.CategoriesScreen
import it.alessiobassetto.expenses.ui.settings.SettingsScreen

@Composable
fun AppRoot(backStack: NavBackStack<NavKey>) {
    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut() },
        popTransitionSpec = { fadeIn() togetherWith (slideOutHorizontally { it / 3 } + fadeOut()) },
        predictivePopTransitionSpec = { fadeIn() togetherWith (slideOutHorizontally { it / 3 } + fadeOut()) },
        entryProvider = entryProvider {
            entry<DashboardRoute> { TabScaffold(Tab.DASHBOARD) { DashboardScreen(it) } }
            entry<MovementsRoute> { TabScaffold(Tab.MOVEMENTS) { MovementsScreen(it) } }
            entry<DebtsRoute> { TabScaffold(Tab.DEBTS) { DebtsScreen(it) } }
            entry<RealityRoute> { TabScaffold(Tab.REALITY) { RealityScreen(it) } }
            entry<AlertsRoute> { AlertsScreen(it.focus) }
            entry<SettingsRoute> { SettingsScreen() }
            entry<MovementEditRoute> { MovementEditScreen(it.id, it.kind) }
            entry<ScheduledListRoute> { ScheduledListScreen() }
            entry<ScheduledFormRoute> { ScheduledFormScreen(it.id, it.kind) }
            entry<LoanDetailRoute> { LoanDetailScreen(it.id) }
            entry<LoanFormRoute> { LoanFormScreen(it.id) }
            entry<SalaryRoute> { SalaryScreen(it.month) }
            entry<GoalRoute> { GoalScreen() }
            entry<MistakeWallRoute> { MistakeWallScreen() }
            entry<CategoriesRoute> { CategoriesScreen() }
            entry<BackupRoute> { BackupScreen() }
            entry<UpdatesRoute> { UpdatesScreen() }
        },
    )
}

/** Intestazione con campanella e impostazioni, barra inferiore con le cinque voci. */
@Composable
private fun TabScaffold(tab: Tab, content: @Composable (PaddingValues) -> Unit) {
    val nav = LocalNav.current
    val alertCount by rememberLive { overview.alerts().size }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tab.title, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { nav.go(AlertsRoute()) }) {
                        BadgedBox(badge = {
                            val count = alertCount ?: 0
                            if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) }
                        }) {
                            AppIcon(R.drawable.ic_bell, "Centro Avvisi", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    IconButton(onClick = { nav.go(SettingsRoute) }) {
                        AppIcon(R.drawable.ic_settings, "Impostazioni", tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
            )
        },
        bottomBar = { BottomBar(tab) },
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        content = content,
    )
}

@Composable
private fun BottomBar(current: Tab) {
    val nav = LocalNav.current
    NavigationBar {
        BarItem(current == Tab.DASHBOARD, "Dashboard", R.drawable.ic_home) { nav.tab(Tab.DASHBOARD) }
        BarItem(current == Tab.MOVEMENTS, "Movimenti", R.drawable.ic_list) { nav.tab(Tab.MOVEMENTS) }
        NavigationBarItem(
            selected = false,
            onClick = { nav.quickAdd() },
            icon = {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(R.drawable.ic_add, "Nuova spesa rapida", tint = MaterialTheme.colorScheme.onPrimary)
                }
            },
            label = { BarLabel("+ Rapido") },
        )
        BarItem(current == Tab.DEBTS, "Debiti & Fondo", R.drawable.ic_bank) { nav.tab(Tab.DEBTS) }
        BarItem(current == Tab.REALITY, "Dura Realtà", R.drawable.ic_flame) { nav.tab(Tab.REALITY) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarItem(selected: Boolean, label: String, icon: Int, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { AppIcon(icon, null, tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) },
        label = { BarLabel(label) },
        colors = NavigationBarItemDefaults.colors(
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@Composable
private fun BarLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = TextAlign.Center)
}
