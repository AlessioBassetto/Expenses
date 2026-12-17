package it.alessiobassetto.expenses.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R

sealed interface KeypadKey {
    data class Digit(val value: Int) : KeypadKey
    data object DoubleZero : KeypadKey
    data object Backspace : KeypadKey
    data object Confirm : KeypadKey
}

/** Tastierino numerico grande, pensato per il pollice: 1-9, poi [bottomLeft] (00 oppure OK), 0 e cancella. */
@Composable
fun Keypad(
    onKey: (KeypadKey) -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 56.dp,
    bottomLeft: KeypadKey = KeypadKey.DoubleZero,
) {
    val haptic = LocalHapticFeedback.current
    val press: (KeypadKey) -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onKey(it)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { n -> Key(Modifier.weight(1f), keyHeight, onClick = { press(KeypadKey.Digit(n)) }) { KeyText(n.toString()) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            when (bottomLeft) {
                KeypadKey.DoubleZero -> Key(Modifier.weight(1f), keyHeight, onClick = { press(KeypadKey.DoubleZero) }) { KeyText("00") }
                KeypadKey.Confirm -> Key(Modifier.weight(1f), keyHeight, onClick = { press(KeypadKey.Confirm) }) { KeyText("OK", accent = true) }
                else -> Box(Modifier.weight(1f))
            }
            Key(Modifier.weight(1f), keyHeight, onClick = { press(KeypadKey.Digit(0)) }) { KeyText("0") }
            Key(Modifier.weight(1f), keyHeight, description = "Cancella", onClick = { press(KeypadKey.Backspace) }) {
                AppIcon(R.drawable.ic_backspace, null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun Key(modifier: Modifier, height: Dp, description: String? = null, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun KeyText(label: String, accent: Boolean = false) {
    Text(
        label,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = if (accent) FontWeight.Bold else FontWeight.Medium,
        color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    )
}
