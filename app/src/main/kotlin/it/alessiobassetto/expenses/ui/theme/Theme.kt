package it.alessiobassetto.expenses.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Palette semantica: verde = risparmio/rientro, ambra = attenzione, rosso = debito/errore. */
object SemanticColors {
    val Saving = Color(0xFF4CAF50)
    val Warning = Color(0xFFFFB300)
    val Debt = Color(0xFFEF5350)
}

private val DarkColors = darkColorScheme(
    primary = Color(0xFF66BB6A),
    onPrimary = Color(0xFF00330F),
    secondary = Color(0xFFFFCA28),
    error = SemanticColors.Debt,
    background = Color(0xFF101418),
    surface = Color(0xFF161B20),
    surfaceVariant = Color(0xFF222A31),
    onBackground = Color(0xFFE6E8EA),
    onSurface = Color(0xFFE6E8EA),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D32),
    secondary = Color(0xFFF9A825),
    error = Color(0xFFC62828),
)

/** Tema scuro predefinito; la scelta manuale chiaro/scuro arriva con le impostazioni (Fase 3). */
@Composable
fun ExpensesTheme(dark: Boolean = true || isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}
