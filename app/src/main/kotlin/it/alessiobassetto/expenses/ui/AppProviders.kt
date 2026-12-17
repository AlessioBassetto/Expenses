package it.alessiobassetto.expenses.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import it.alessiobassetto.expenses.AppContainer
import it.alessiobassetto.expenses.data.prefs.DeviceSettings
import it.alessiobassetto.expenses.ui.common.LocalContainer
import it.alessiobassetto.expenses.ui.common.LocalMessages
import it.alessiobassetto.expenses.ui.common.LocalSnackbar
import it.alessiobassetto.expenses.ui.common.MessageHost
import it.alessiobassetto.expenses.ui.theme.ExpensesTheme

/** Tema, dipendenze e messaggi comuni a tutte le activity. */
@Composable
fun AppProviders(container: AppContainer, settings: DeviceSettings, content: @Composable () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    ExpensesTheme(settings.themeMode) {
        CompositionLocalProvider(
            LocalContainer provides container,
            LocalMessages provides container.messages,
            LocalSnackbar provides snackbar,
        ) {
            MessageHost(container.messages, snackbar)
            content()
        }
    }
}

/** "Schermo protetto": niente screenshot né anteprima nelle app recenti. */
fun Activity.setSecureScreen(enabled: Boolean) {
    if (enabled) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
