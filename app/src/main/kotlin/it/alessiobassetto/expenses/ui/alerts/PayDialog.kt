package it.alessiobassetto.expenses.ui.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.DateField
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.parseAmount
import java.time.LocalDate

/** "Segna come pagato": importo modificabile (le stime diventano la cifra vera), data e metodo. */
@Composable
fun PayDialog(
    title: String,
    dueDate: LocalDate,
    amount: Money?,
    isEstimate: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Money, LocalDate, PaymentMethod?) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(Fmt.moneyInput(amount)) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var method by rememberSaveable { mutableStateOf<PaymentMethod?>(null) }
    val parsed = parseAmount(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Segna come pagato") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Muted("Scadenza del ${Fmt.date(dueDate)}")
                AmountField(text, { text = it }, "Importo pagato", supporting = if (isEstimate) "Era una stima: scrivi la cifra vera" else null)
                DateField("Pagato il", date, { it?.let { d -> date = d } })
                ChoiceChips(PaymentMethod.entries, method, Fmt::paymentMethod, { method = it }, allowDeselect = true, onDeselect = { method = null })
                Muted("Crea il movimento collegato; la prossima ricorrenza compare da sola.")
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed.isPositive,
                onClick = { parsed?.let { onConfirm(it, date, method) }; onDismiss() },
            ) { Text("Pagato") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
