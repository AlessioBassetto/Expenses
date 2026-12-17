package it.alessiobassetto.expenses.security

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationResult
import androidx.biometric.AuthenticationResultCallback
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.biometric.registerForAuthenticationResult

/**
 * Sblocco con impronta o volto, con ripiego sul PIN/sequenza del telefono.
 * Va creato in onCreate dell'activity, prima che diventi visibile.
 */
class BiometricUnlock(
    activity: ComponentActivity,
    private val onSuccess: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private val launcher = activity.registerForAuthenticationResult(
        object : AuthenticationResultCallback {
            override fun onAuthResult(result: AuthenticationResult) {
                when {
                    result.isSuccess() -> onSuccess()
                    result.isError() -> {
                        val error = result.error() ?: return
                        if (error.errorCode !in SILENT_ERRORS) onError(error.errString.toString())
                    }
                }
            }
        },
    )

    fun launch() {
        val request = AuthenticationRequest.Biometric.Builder(
            "Sblocca Expenses",
            AuthenticationRequest.Biometric.Fallback.DeviceCredential,
        )
            .setMinStrength(AuthenticationRequest.Biometric.Strength.Class2)
            .setSubtitle("Impronta, volto o blocco schermo del telefono")
            .build()
        launcher.launch(request)
    }

    companion object {
        private val SILENT_ERRORS = setOf(
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_CANCELED,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
        )

        /** Il telefono ha impronta/volto o almeno un blocco schermo con cui sbloccare l'app. */
        fun isAvailable(context: Context): Boolean =
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            ) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
