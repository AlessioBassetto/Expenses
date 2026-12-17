package it.alessiobassetto.expenses

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.rememberNavBackStack
import it.alessiobassetto.expenses.security.BiometricUnlock
import it.alessiobassetto.expenses.ui.AppProviders
import it.alessiobassetto.expenses.ui.AppRoot
import it.alessiobassetto.expenses.ui.lock.LockScreen
import it.alessiobassetto.expenses.ui.nav.DashboardRoute
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.Navigator
import it.alessiobassetto.expenses.ui.nav.Route
import it.alessiobassetto.expenses.ui.setSecureScreen
import it.alessiobassetto.expenses.ui.theme.ExpensesTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Destinazione chiesta da widget o notifica, applicata alla prossima composizione. */
    private val pendingRoute = mutableStateOf<Route?>(null)
    private val biometricError = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as ExpensesApp).container
        val biometric = BiometricUnlock(
            this,
            onSuccess = { biometricError.value = null; container.appLock.unlock() },
            onError = { biometricError.value = it },
        )
        val biometricAvailable = BiometricUnlock.isAvailable(this)
        if (savedInstanceState == null) pendingRoute.value = DeepLinks.routeFor(intent)

        setContent {
            val settings by container.prefs.settings.collectAsStateWithLifecycle(initialValue = null)
            val locked by container.appLock.locked.collectAsStateWithLifecycle()
            // La pila sta sopra il blocco: dopo lo sblocco si torna dov'eri.
            val backStack = rememberNavBackStack(DashboardRoute)
            val context = LocalContext.current
            val navigator = remember(backStack) { Navigator(backStack, context) }
            val target = pendingRoute.value
            LaunchedEffect(target) {
                if (target != null) {
                    navigator.open(target)
                    pendingRoute.value = null
                }
            }

            val current = settings
            if (current == null) {
                // Impostazioni ancora in caricamento: sfondo del tema scuro predefinito, niente lampo chiaro.
                ExpensesTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) }
            } else {
                LaunchedEffect(current.secureScreen) { setSecureScreen(current.secureScreen) }
                AppProviders(container, current) {
                    if (locked && current.lockEnabled) {
                        LockScreen(current, container.appLock, biometricAvailable, biometric::launch, biometricError.value)
                    } else {
                        CompositionLocalProvider(LocalNav provides navigator) {
                            NotificationPermissionOnce(current.notificationPermissionAsked) {
                                container.appScope.launch { container.prefs.setNotificationPermissionAsked() }
                            }
                            AppRoot(backStack)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLinks.routeFor(intent)?.let { pendingRoute.value = it }
    }
}

/** Al primo avvio chiede il permesso per le notifiche (Android 13+), una volta sola. */
@androidx.compose.runtime.Composable
private fun NotificationPermissionOnce(asked: Boolean, onAsked: () -> Unit) {
    if (asked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAsked() }
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}
