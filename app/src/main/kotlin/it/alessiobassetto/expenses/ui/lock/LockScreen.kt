package it.alessiobassetto.expenses.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.prefs.DeviceSettings
import it.alessiobassetto.expenses.security.AppLock
import it.alessiobassetto.expenses.security.Pin
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.Keypad
import it.alessiobassetto.expenses.ui.common.KeypadKey
import it.alessiobassetto.expenses.ui.theme.AppTheme
import kotlinx.coroutines.launch

/**
 * Schermata di blocco: biometria/blocco schermo del telefono e, se impostato, il PIN dedicato.
 * Non mostra nessun importo.
 */
@Composable
fun LockScreen(
    settings: DeviceSettings,
    lock: AppLock,
    biometricAvailable: Boolean,
    onBiometric: () -> Unit,
    message: String? = null,
) {
    val scope = rememberCoroutineScope()
    var pin by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val useBiometric = settings.useBiometric && biometricAvailable

    LaunchedEffect(Unit) { if (useBiometric) onBiometric() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_lock, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(16.dp))
            Text("Expenses è bloccata", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val hint = (message ?: error) ?: if (settings.hasPin) "Inserisci il PIN" else "Sblocca per continuare"
            Text(
                hint,
                color = if (error != null || message != null) AppTheme.colors.debt else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (settings.hasPin) {
                Spacer(Modifier.height(20.dp))
                PinDots(pin.length)
                Spacer(Modifier.height(20.dp))
                Keypad(
                    onKey = { key ->
                        when (key) {
                            is KeypadKey.Digit -> if (pin.length < Pin.MAX_LENGTH) pin += key.value
                            KeypadKey.Backspace -> pin = pin.dropLast(1)
                            KeypadKey.Confirm -> if (pin.length >= Pin.MIN_LENGTH) {
                                val attempt = pin
                                pin = ""
                                scope.launch {
                                    error = if (lock.tryPin(attempt)) {
                                        null
                                    } else {
                                        val wait = lock.pinWaitSeconds()
                                        if (wait > 0) "Troppi tentativi: riprova tra $wait secondi" else "PIN errato"
                                    }
                                }
                            }
                            else -> {}
                        }
                    },
                    bottomLeft = KeypadKey.Confirm,
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                    keyHeight = 60.dp,
                )
            }
            if (useBiometric) {
                Spacer(Modifier.height(16.dp))
                if (settings.hasPin) {
                    TextButton(onClick = onBiometric) { Text("Usa impronta, volto o blocco schermo") }
                } else {
                    Button(onClick = onBiometric) { Text("Sblocca") }
                }
            } else if (!settings.hasPin) {
                // Nessun metodo disponibile (es. blocco schermo rimosso dal telefono): il blocco non può reggere.
                Spacer(Modifier.height(16.dp))
                Text(
                    "Il telefono non ha più un blocco schermo né un PIN dedicato: il blocco dell'app viene sospeso.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { lock.unlock() }) { Text("Continua") }
            }
        }
    }
}

@Composable
fun PinDots(count: Int, max: Int = Pin.MAX_LENGTH) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(maxOf(count, Pin.MIN_LENGTH).coerceAtMost(max)) { i ->
            Box(
                Modifier.size(14.dp).clip(CircleShape).background(
                    if (i < count) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                ),
            )
        }
    }
}
