package it.alessiobassetto.expenses.ui.common

import android.util.Log
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.alessiobassetto.expenses.AppContainer
import it.alessiobassetto.expenses.data.backup.BackupException
import it.alessiobassetto.expenses.data.repository.InvalidDataException
import it.alessiobassetto.expenses.engine.ledger.InvalidMovementException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer non fornito") }
val LocalMessages = staticCompositionLocalOf<MessageCenter> { error("MessageCenter non fornito") }

/**
 * Valore calcolato dai dati e ricalcolato a ogni scrittura nel database, solo mentre la schermata
 * è visibile. [keys] deve contenere tutto ciò da cui dipende [compute] (mese scelto, filtri...).
 * Null finché il primo calcolo non è pronto; cambiando le chiavi resta il valore precedente fino
 * al nuovo calcolo, così i filtri non fanno lampeggiare la schermata.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun <T : Any> rememberLive(vararg keys: Any?, compute: suspend AppContainer.() -> T): State<T?> {
    val container = LocalContainer.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(compute)
    return produceState<T?>(initialValue = null, *keys) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.dataChanges
                .mapLatest {
                    try {
                        container.latest()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("Expenses", "Calcolo non riuscito", e)
                        null
                    }
                }
                .flowOn(Dispatchers.IO)
                .collect { result -> if (result != null) value = result }
        }
    }
}

data class UiMessage(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)

/** Conferme ed errori mostrati come snackbar, da qualunque schermata. */
class MessageCenter {
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    fun show(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _messages.tryEmit(UiMessage(text, actionLabel, action))
    }
}

@Composable
fun MessageHost(messages: MessageCenter, snackbar: SnackbarHostState) {
    LaunchedEffect(messages, snackbar) {
        messages.messages.collect { m ->
            val result = snackbar.showSnackbar(
                message = m.text,
                actionLabel = m.actionLabel,
                withDismissAction = m.actionLabel == null,
                duration = if (m.action != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) m.action?.invoke()
        }
    }
}

/** Esegue scritture fuori dalla UI: errori e conferme arrivano come messaggi. */
class Actions(private val container: AppContainer, private val messages: MessageCenter) {

    fun run(done: String? = null, onSuccess: () -> Unit = {}, block: suspend AppContainer.() -> Unit) {
        container.appScope.launch {
            try {
                container.block()
                withContext(Dispatchers.Main) { onSuccess() }
                done?.let { messages.show(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(errorText(e))
            }
        }
    }

    fun <T> load(block: suspend AppContainer.() -> T, onResult: (T) -> Unit) {
        container.appScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { container.block() }
                withContext(Dispatchers.Main) { onResult(result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(errorText(e))
            }
        }
    }
}

@Composable
fun rememberActions(): Actions {
    val container = LocalContainer.current
    val messages = LocalMessages.current
    return remember(container, messages) { Actions(container, messages) }
}

fun errorText(e: Throwable): String = when (e) {
    is InvalidDataException -> e.problems.joinToString("\n")
    is InvalidMovementException -> e.message ?: "Movimento non valido"
    is BackupException -> e.message ?: "Backup non valido"
    else -> e.message?.takeIf { it.isNotBlank() } ?: "Operazione non riuscita"
}
