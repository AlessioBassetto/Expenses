package it.alessiobassetto.expenses.ui.quickadd

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.money.AmountInput
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.CategoryGrid
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.DatePickerDialogFor
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Keypad
import it.alessiobassetto.expenses.ui.common.KeypadKey
import it.alessiobassetto.expenses.ui.common.LocalContainer
import it.alessiobassetto.expenses.ui.common.LocalSnackbar
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.TimePickerDialogFor
import it.alessiobassetto.expenses.ui.common.errorText
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private data class Saved(val amount: Money, val category: CategoryEntity, val note: String, val movementIds: List<Long>)

@Composable
fun QuickAddScreen(onClose: () -> Unit) {
    val container = LocalContainer.current
    val categories by rememberLive { categories.getAll().filter { !it.isArchived }.sortedBy { it.sortOrder } }

    var cents by rememberSaveable { mutableLongStateOf(0L) }
    var avoidable by rememberSaveable { mutableStateOf(false) }
    var method by rememberSaveable { mutableStateOf<PaymentMethod?>(null) }
    var fromFund by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var customDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var customTime by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Saved?>(null) }
    val focus = LocalFocusManager.current

    fun reset() {
        cents = 0; avoidable = false; method = null; fromFund = false; note = ""
        customDate = null; customTime = null; error = null; saved = null
    }

    fun save(category: CategoryEntity) {
        if (saving) return
        if (cents <= 0) {
            error = "Scrivi prima l'importo"
            return
        }
        saving = true
        focus.clearFocus()
        error = null
        val amount = Money(cents)
        val trimmed = note.trim()
        val at = customDate?.let { LocalDateTime.of(it, customTime ?: LocalTime.now()).atZone(ZoneId.systemDefault()).toInstant() }
            ?: Instant.now(container.clock)
        val useFund = fromFund
        val isAvoidable = avoidable
        val payment = method
        // Ambito dell'app: il salvataggio finisce anche se l'activity si chiude.
        container.appScope.launch {
            try {
                val ids = if (useFund) {
                    val r = container.ledger.payWithSavingsFund(amount, category.id, trimmed, isAvoidable, payment, at)
                    listOf(r.expenseId, r.transferId)
                } else {
                    listOf(container.ledger.addExpense(amount, category.id, trimmed, isAvoidable, payment, at))
                }
                saved = Saved(amount, category, trimmed, ids)
            } catch (e: Exception) {
                error = errorText(e)
            } finally {
                saving = false
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(LocalSnackbar.current) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { AppIcon(R.drawable.ic_close, "Chiudi", tint = MaterialTheme.colorScheme.onSurface) }
                    Text("Nuova spesa", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    AssistChip(
                        onClick = { pickDate = true },
                        label = {
                            Text(
                                customDate?.let { d -> Fmt.relativeDay(d, LocalDate.now()) + (customTime?.let { " " + Fmt.time(LocalDateTime.of(d, it)) } ?: "") }
                                    ?: "Adesso",
                            )
                        },
                        leadingIcon = { AppIcon(R.drawable.ic_calendar, null) },
                    )
                }

                Text(
                    Fmt.money(Money(cents)),
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    color = if (cents == 0L) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    maxLines = 1,
                )
                error?.let { Text(it, color = AppTheme.colors.debt, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End) }

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = avoidable,
                        onClick = { avoidable = !avoidable },
                        label = { Text("Evitabile / errore") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppTheme.colors.debt.copy(alpha = 0.25f),
                            selectedLabelColor = AppTheme.colors.debt,
                        ),
                    )
                    PaymentMethod.entries.forEach { m ->
                        FilterChip(selected = method == m, onClick = { method = if (method == m) null else m }, label = { Text(Fmt.paymentMethod(m)) })
                    }
                    FilterChip(selected = fromFund, onClick = { fromFund = !fromFund }, label = { Text("Dal Fondo") })
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("Note (cosa, dove, perché)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (fromFund) Muted("Pagata dal Fondo Risparmio: diventa un prestito a te stesso da reintegrare.")

                Spacer(Modifier.weight(1f))
                Muted("Tocca una categoria per salvare", Modifier.padding(vertical = 6.dp))
                CategoryGrid(categories.orEmpty(), null, onPick = ::save, tileHeight = 62.dp, enabled = !saving && saved == null)
                Spacer(Modifier.height(10.dp))
                Keypad(
                    onKey = { key ->
                        error = null
                        val input = AmountInput(cents)
                        cents = when (key) {
                            is KeypadKey.Digit -> input.appendDigit(key.value).cents
                            KeypadKey.DoubleZero -> input.appendDoubleZero().cents
                            KeypadKey.Backspace -> input.backspace().cents
                            KeypadKey.Confirm -> cents
                        }
                    },
                    keyHeight = 54.dp,
                )
            }

            saved?.let { s -> SavedOverlay(s, onUndo = {
                val ids = s.movementIds
                container.appScope.launch {
                    try {
                        ids.forEach { container.ledger.delete(it) }
                        container.messages.show("Spesa annullata")
                    } catch (e: Exception) {
                        container.messages.show(errorText(e))
                    }
                }
                reset()
            }, onAnother = ::reset, onClose = onClose) }
        }
    }

    if (pickDate) {
        DatePickerDialogFor(customDate ?: LocalDate.now(), onDismiss = { pickDate = false }) {
            customDate = it
            pickDate = false
            pickTime = true
        }
    }
    if (pickTime) {
        TimePickerDialogFor(customTime ?: LocalTime.now().withSecond(0).withNano(0), onDismiss = { pickTime = false }) {
            customTime = it
            pickTime = false
        }
    }
}

@Composable
private fun SavedOverlay(saved: Saved, onUndo: () -> Unit, onAnother: () -> Unit, onClose: () -> Unit) {
    LaunchedEffect(saved) {
        delay(2_500)
        onClose()
    }
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = null, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("✓ Spesa salvata", style = MaterialTheme.typography.titleLarge, color = AppTheme.colors.saving, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "${Fmt.money(saved.amount)} · ${CategoryIcons.emoji(saved.category)} ${saved.category.name}",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (saved.note.isNotBlank()) Muted(saved.note)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onUndo) { Text("Annulla", color = AppTheme.colors.debt) }
                    OutlinedButton(onClick = onAnother) { Text("Altra spesa") }
                    Button(onClick = onClose) { Text("Fatto") }
                }
            }
        }
    }
}
