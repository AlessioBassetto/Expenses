package it.alessiobassetto.expenses.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/**
 * Impostazioni del solo dispositivo: aspetto, blocco, privacy del widget, notifiche, aggiornamenti.
 * Stanno in DataStore e NON finiscono nel backup (si riconfigurano sul telefono nuovo).
 */
data class DeviceSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val lockEnabled: Boolean = false,
    val useBiometric: Boolean = true,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    /** Dopo quanti secondi in background l'app si blocca di nuovo (0 = subito). */
    val lockAfterSeconds: Int = 30,
    val quickAddWithoutUnlock: Boolean = true,
    val hideWidgetAmounts: Boolean = false,
    val hideWidgetWhenLocked: Boolean = true,
    val secureScreen: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val notificationPermissionAsked: Boolean = false,
    val lastBackupAtMillis: Long? = null,
    /** Controllo settimanale degli aggiornamenti su GitHub: spento finché non lo attivi. */
    val autoUpdateCheck: Boolean = false,
    val lastUpdateCheckAtMillis: Long? = null,
    /** Ultima versione già segnalata con una notifica, per non ripeterla ogni settimana. */
    val lastNotifiedUpdate: String? = null,
) {
    val hasPin: Boolean get() = pinHash != null && pinSalt != null

    /** Il widget mostra "••• €" al posto delle cifre. */
    val widgetAmountsHidden: Boolean get() = hideWidgetAmounts || (lockEnabled && hideWidgetWhenLocked)
}

private val Context.deviceStore: DataStore<Preferences> by preferencesDataStore(name = "device_settings")

class DevicePrefs(context: Context) {

    private val store = context.applicationContext.deviceStore

    val settings: Flow<DeviceSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    suspend fun current(): DeviceSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) = set(Keys.THEME, mode.name)
    suspend fun setLockEnabled(enabled: Boolean) = set(Keys.LOCK, enabled)
    suspend fun setUseBiometric(enabled: Boolean) = set(Keys.BIOMETRIC, enabled)
    suspend fun setLockAfterSeconds(seconds: Int) = set(Keys.LOCK_AFTER, seconds)
    suspend fun setQuickAddWithoutUnlock(enabled: Boolean) = set(Keys.QUICK_ADD_UNLOCKED, enabled)
    suspend fun setHideWidgetAmounts(enabled: Boolean) = set(Keys.HIDE_WIDGET, enabled)
    suspend fun setHideWidgetWhenLocked(enabled: Boolean) = set(Keys.HIDE_WIDGET_LOCKED, enabled)
    suspend fun setSecureScreen(enabled: Boolean) = set(Keys.SECURE_SCREEN, enabled)
    suspend fun setNotificationsEnabled(enabled: Boolean) = set(Keys.NOTIFICATIONS, enabled)
    suspend fun setNotificationPermissionAsked() = set(Keys.NOTIFICATION_ASKED, true)
    suspend fun setLastBackupAt(millis: Long) = set(Keys.LAST_BACKUP, millis)
    suspend fun setAutoUpdateCheck(enabled: Boolean) = set(Keys.AUTO_UPDATE, enabled)
    suspend fun setLastUpdateCheckAt(millis: Long) = set(Keys.LAST_UPDATE_CHECK, millis)
    suspend fun setLastNotifiedUpdate(version: String) = set(Keys.LAST_NOTIFIED_UPDATE, version)

    suspend fun setPin(hash: String?, salt: String?) {
        store.edit {
            if (hash == null || salt == null) {
                it.remove(Keys.PIN_HASH)
                it.remove(Keys.PIN_SALT)
            } else {
                it[Keys.PIN_HASH] = hash
                it[Keys.PIN_SALT] = salt
            }
        }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        store.edit { it[key] = value }
    }

    private fun Preferences.toSettings() = DeviceSettings(
        themeMode = this[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
        lockEnabled = this[Keys.LOCK] ?: false,
        useBiometric = this[Keys.BIOMETRIC] ?: true,
        pinHash = this[Keys.PIN_HASH],
        pinSalt = this[Keys.PIN_SALT],
        lockAfterSeconds = this[Keys.LOCK_AFTER] ?: 30,
        quickAddWithoutUnlock = this[Keys.QUICK_ADD_UNLOCKED] ?: true,
        hideWidgetAmounts = this[Keys.HIDE_WIDGET] ?: false,
        hideWidgetWhenLocked = this[Keys.HIDE_WIDGET_LOCKED] ?: true,
        secureScreen = this[Keys.SECURE_SCREEN] ?: false,
        notificationsEnabled = this[Keys.NOTIFICATIONS] ?: true,
        notificationPermissionAsked = this[Keys.NOTIFICATION_ASKED] ?: false,
        lastBackupAtMillis = this[Keys.LAST_BACKUP],
        autoUpdateCheck = this[Keys.AUTO_UPDATE] ?: false,
        lastUpdateCheckAtMillis = this[Keys.LAST_UPDATE_CHECK],
        lastNotifiedUpdate = this[Keys.LAST_NOTIFIED_UPDATE],
    )

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val LOCK = booleanPreferencesKey("lock_enabled")
        val BIOMETRIC = booleanPreferencesKey("lock_biometric")
        val PIN_HASH = stringPreferencesKey("lock_pin_hash")
        val PIN_SALT = stringPreferencesKey("lock_pin_salt")
        val LOCK_AFTER = intPreferencesKey("lock_after_seconds")
        val QUICK_ADD_UNLOCKED = booleanPreferencesKey("quick_add_without_unlock")
        val HIDE_WIDGET = booleanPreferencesKey("widget_hide_amounts")
        val HIDE_WIDGET_LOCKED = booleanPreferencesKey("widget_hide_when_locked")
        val SECURE_SCREEN = booleanPreferencesKey("secure_screen")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_permission_asked")
        val LAST_BACKUP = longPreferencesKey("last_backup_at")
        val AUTO_UPDATE = booleanPreferencesKey("update_auto_check")
        val LAST_UPDATE_CHECK = longPreferencesKey("update_last_check_at")
        val LAST_NOTIFIED_UPDATE = stringPreferencesKey("update_last_notified")
    }
}
