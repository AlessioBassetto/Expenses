package it.alessiobassetto.expenses.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import it.alessiobassetto.expenses.data.prefs.ThemeMode
import it.alessiobassetto.expenses.engine.alerts.Urgency
import it.alessiobassetto.expenses.engine.budget.Health
import it.alessiobassetto.expenses.engine.reality.Tone

/** Palette semantica: verde = risparmio/rientro, ambra = attenzione, rosso = debito/scaduto/errore. */
@Immutable
data class SemanticColors(
    val saving: Color,
    val warning: Color,
    val strongWarning: Color,
    val debt: Color,
    val muted: Color,
)

private val DarkSemantic = SemanticColors(
    saving = Color(0xFF5BD16A),
    warning = Color(0xFFFFCA28),
    strongWarning = Color(0xFFFF9100),
    debt = Color(0xFFFF5F57),
    muted = Color(0xFF9AA4AD),
)

private val LightSemantic = SemanticColors(
    saving = Color(0xFF1B7F2A),
    warning = Color(0xFF9A6A00),
    strongWarning = Color(0xFFC25100),
    debt = Color(0xFFC62828),
    muted = Color(0xFF5B656E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF66D17A),
    onPrimary = Color(0xFF00330F),
    primaryContainer = Color(0xFF1E4D2B),
    onPrimaryContainer = Color(0xFFC4F2CC),
    secondary = Color(0xFFFFCA28),
    onSecondary = Color(0xFF3A2C00),
    // Chip, segmenti e voce attiva della barra: verde tenue, non il viola predefinito.
    secondaryContainer = Color(0xFF1E4D2B),
    onSecondaryContainer = Color(0xFFC4F2CC),
    error = Color(0xFFFF5F57),
    background = Color(0xFF0E1215),
    onBackground = Color(0xFFE8EAEC),
    surface = Color(0xFF0E1215),
    onSurface = Color(0xFFE8EAEC),
    surfaceVariant = Color(0xFF222A31),
    onSurfaceVariant = Color(0xFFB9C2CA),
    surfaceContainerLowest = Color(0xFF0A0D10),
    surfaceContainerLow = Color(0xFF141A1F),
    surfaceContainer = Color(0xFF182026),
    surfaceContainerHigh = Color(0xFF1E272E),
    surfaceContainerHighest = Color(0xFF263038),
    outline = Color(0xFF55606A),
    outlineVariant = Color(0xFF2E3840),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B7F2A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC4F2CC),
    onPrimaryContainer = Color(0xFF002109),
    secondary = Color(0xFF9A6A00),
    secondaryContainer = Color(0xFFC4F2CC),
    onSecondaryContainer = Color(0xFF002109),
    error = Color(0xFFC62828),
    background = Color(0xFFF7F8F9),
    surface = Color(0xFFF7F8F9),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F2F4),
    surfaceContainerHigh = Color(0xFFE8EBEE),
)

private val LocalSemanticColors = staticCompositionLocalOf { DarkSemantic }

object AppTheme {
    val colors: SemanticColors
        @Composable @ReadOnlyComposable get() = LocalSemanticColors.current
}

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

/** Tema scuro predefinito, chiaro o di sistema a scelta nelle impostazioni. */
@Composable
fun ExpensesTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val dark = isDarkTheme(mode)
    CompositionLocalProvider(LocalSemanticColors provides if (dark) DarkSemantic else LightSemantic) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}

@Composable
@ReadOnlyComposable
fun urgencyColor(urgency: Urgency): Color = when (urgency) {
    Urgency.RED -> AppTheme.colors.debt
    Urgency.STRONG_AMBER -> AppTheme.colors.strongWarning
    Urgency.AMBER -> AppTheme.colors.warning
}

@Composable
@ReadOnlyComposable
fun healthColor(health: Health): Color = when (health) {
    Health.GREEN -> AppTheme.colors.saving
    Health.AMBER -> AppTheme.colors.warning
    Health.RED -> AppTheme.colors.debt
}

@Composable
@ReadOnlyComposable
fun toneColor(tone: Tone): Color = when (tone) {
    Tone.GOOD -> AppTheme.colors.saving
    Tone.WARNING -> AppTheme.colors.warning
    Tone.BAD -> AppTheme.colors.debt
}
