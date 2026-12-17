package it.alessiobassetto.expenses.ui.quickadd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.alessiobassetto.expenses.ExpensesApp
import it.alessiobassetto.expenses.security.BiometricUnlock
import it.alessiobassetto.expenses.ui.AppProviders
import it.alessiobassetto.expenses.ui.lock.LockScreen
import it.alessiobassetto.expenses.ui.setSecureScreen

/**
 * Activity leggera per registrare una spesa in pochi secondi. Si apre dalla scorciatoia
 * sull'icona, dal pulsante "+ Spesa" dei widget e dalla voce centrale "+ Rapido".
 * Con il blocco attivo chiede lo sblocco, a meno che sia abilitato "Inserimento rapido senza sblocco".
 */
class QuickAddActivity : ComponentActivity() {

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

        setContent {
            val settings by container.prefs.settings.collectAsStateWithLifecycle(initialValue = null)
            val locked by container.appLock.locked.collectAsStateWithLifecycle()
            val current = settings
            if (current != null) {
                LaunchedEffect(current.secureScreen) { setSecureScreen(current.secureScreen) }
                AppProviders(container, current) {
                    if (locked && current.lockEnabled && !current.quickAddWithoutUnlock) {
                        LockScreen(current, container.appLock, biometricAvailable, biometric::launch, biometricError.value)
                    } else {
                        QuickAddScreen(onClose = ::finish)
                    }
                }
            }
        }
    }
}
