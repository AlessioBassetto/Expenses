package it.alessiobassetto.expenses.security

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import it.alessiobassetto.expenses.data.prefs.DevicePrefs
import it.alessiobassetto.expenses.data.prefs.DeviceSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Blocco dell'app. All'avvio è bloccata se il blocco è attivo; torna bloccata quando resta in
 * background più a lungo del tempo scelto. Osserva il ciclo di vita dell'intero processo,
 * così vale per tutte le schermate (anche l'inserimento rapido).
 */
class AppLock(private val prefs: DevicePrefs, private val scope: CoroutineScope) : DefaultLifecycleObserver {

    // Parte bloccata: conta solo se il blocco è attivo, e all'avvio a freddo deve esserlo.
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    // Copia sempre aggiornata delle impostazioni: al ritorno in primo piano si decide subito, senza
    // mostrare per un attimo i dati prima che compaia la schermata di blocco.
    @Volatile private var settings: DeviceSettings? = null

    init {
        scope.launch { prefs.settings.collect { settings = it } }
    }

    private var backgroundSince: Long? = null
    private var skipBackgroundUntil = 0L
    private var failedPinAttempts = 0
    private var pinBlockedUntil = 0L

    override fun onStop(owner: LifecycleOwner) {
        if (SystemClock.elapsedRealtime() <= skipBackgroundUntil) {
            skipBackgroundUntil = 0L
            return
        }
        backgroundSince = SystemClock.elapsedRealtime()
    }

    override fun onStart(owner: LifecycleOwner) {
        val since = backgroundSince ?: return
        backgroundSince = null
        val cached = settings
        if (cached != null) {
            if (shouldLock(cached, since)) _locked.value = true
        } else {
            scope.launch { if (shouldLock(prefs.current(), since)) _locked.value = true }
        }
    }

    private fun shouldLock(s: DeviceSettings, since: Long): Boolean =
        s.lockEnabled && SystemClock.elapsedRealtime() - since >= s.lockAfterSeconds * 1_000L

    /** Prima di aprire selettore file o impostazioni di sistema: l'uscita momentanea non blocca l'app. */
    fun allowExternalActivity() {
        // Vale solo per l'uscita che segue subito: se il selettore non si apre, il blocco torna normale.
        skipBackgroundUntil = SystemClock.elapsedRealtime() + EXTERNAL_GRACE_MILLIS
    }

    fun unlock() {
        failedPinAttempts = 0
        _locked.value = false
    }

    fun lockNow() {
        _locked.value = true
    }

    /** Attivando o disattivando il blocco dalle impostazioni l'app resta sbloccata (sei già dentro). */
    fun onLockSettingChanged() {
        _locked.value = false
    }

    /** Secondi di attesa dopo troppi PIN sbagliati (0 = si può riprovare). */
    fun pinWaitSeconds(): Long =
        ((pinBlockedUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999) / 1_000

    /** Verifica il PIN dedicato; dopo 5 errori consecutivi impone 30 secondi di attesa. */
    suspend fun tryPin(pin: String): Boolean {
        if (pinWaitSeconds() > 0) return false
        val settings = prefs.current()
        val hash = settings.pinHash
        val salt = settings.pinSalt
        // PBKDF2 è lento di proposito: fuori dal thread della UI.
        val ok = hash != null && salt != null && withContext(Dispatchers.Default) { Pin.verify(pin, hash, salt) }
        if (ok) {
            unlock()
        } else if (++failedPinAttempts >= MAX_PIN_ATTEMPTS) {
            failedPinAttempts = 0
            pinBlockedUntil = SystemClock.elapsedRealtime() + PIN_WAIT_MILLIS
        }
        return ok
    }

    private companion object {
        const val MAX_PIN_ATTEMPTS = 5
        const val PIN_WAIT_MILLIS = 30_000L
        const val EXTERNAL_GRACE_MILLIS = 10_000L
    }
}

/** PIN dedicato: mai salvato in chiaro, solo come PBKDF2-HMAC-SHA256 con sale casuale. */
object Pin {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8
    private const val ITERATIONS = 120_000

    fun isValid(pin: String): Boolean = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it.isDigit() }

    /** Restituisce (hash, sale) in Base64. */
    fun hash(pin: String): Pair<String, String> {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return encode(derive(pin, salt)) to encode(salt)
    }

    fun verify(pin: String, hash: String, salt: String): Boolean {
        val expected = runCatching { Base64.getDecoder().decode(hash) }.getOrNull() ?: return false
        val saltBytes = runCatching { Base64.getDecoder().decode(salt) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, derive(pin, saltBytes))
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}
