package it.alessiobassetto.expenses.ui.debts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.LoanStatus
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.DateField
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import java.time.LocalDate

private data class LoanFormData(val loan: ExternalLoanEntity?, val debtsCategory: CategoryEntity?)

/** Percentuale scritta come "7,45" → 745 punti base. */
fun parsePercentBps(text: String): Int? = parseAmount(text)?.cents?.takeIf { it in 0..100_000 }?.toInt()

fun percentInput(bps: Int?): String = bps?.let { Fmt.moneyInput(Money(it.toLong())).ifEmpty { "0" } } ?: ""

@Composable
fun LoanFormScreen(id: Long?) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive(id) {
        LoanFormData(id?.let { externalLoans.get(it)?.loan }, runCatching { categories.byKey(CategoryKey.DEBTS) }.getOrNull())
    }

    var initialized by rememberSaveable { mutableStateOf(id == null) }
    var name by rememberSaveable { mutableStateOf("") }
    var lender by rememberSaveable { mutableStateOf("") }
    var principal by rememberSaveable { mutableStateOf("") }
    var installment by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }
    var paidBefore by rememberSaveable { mutableStateOf("0") }
    var tan by rememberSaveable { mutableStateOf("") }
    var taeg by rememberSaveable { mutableStateOf("") }
    var fee by rememberSaveable { mutableStateOf("1,00") }
    var firstDue by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var autoPost by rememberSaveable { mutableStateOf(false) }
    var active by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(data) {
        val l = data?.loan
        if (!initialized && l != null) {
            name = l.name; lender = l.lender
            principal = Fmt.moneyInput(Money(l.principalCents)); installment = Fmt.moneyInput(Money(l.installmentCents))
            total = l.totalInstallments.toString(); paidBefore = l.paidBeforeTracking.toString()
            tan = percentInput(l.tanBps); taeg = percentInput(l.taegBps); fee = percentInput(l.earlyRepaymentFeeBps)
            firstDue = l.firstDueDate; autoPost = l.autoPost; active = l.status == LoanStatus.ACTIVE; note = l.note
            initialized = true
        }
    }

    SubScreen(title = if (id == null) "Nuovo finanziamento" else "Modifica finanziamento", onBack = nav::back) { padding ->
        ScreenList(padding) {
            val d = data
            if (d == null || !initialized) {
                item { Loading() }
                return@ScreenList
            }
            item { TextInput(name, { name = it }, "Descrizione (es. Auto, Telefono)") }
            item { TextInput(lender, { lender = it }, "Finanziatore (facoltativo)") }
            item { AmountField(principal, { principal = it }, "Importo totale finanziato") }
            item { AmountField(installment, { installment = it }, "Rata mensile") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(total, { total = it.filter(Char::isDigit) }, "Rate totali", Modifier.weight(1f), keyboardType = KeyboardType.Number)
                    TextInput(
                        paidBefore,
                        { paidBefore = it.filter(Char::isDigit) },
                        "Già pagate",
                        Modifier.weight(1f),
                        keyboardType = KeyboardType.Number,
                        supporting = "prima di usare l'app",
                    )
                }
            }
            item { DateField("Data della prima rata", firstDue, { firstDue = it }, supporting = "Le rate seguono ogni mese lo stesso giorno") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(tan, { tan = it }, "TAN % (facoltativo)", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                    TextInput(taeg, { taeg = it }, "TAEG % (facoltativo)", Modifier.weight(1f), keyboardType = KeyboardType.Decimal)
                }
            }
            item { Muted("Senza TAN il tasso viene ricavato da importo, rata e numero di rate.") }
            item { TextInput(fee, { fee = it }, "Penale estinzione anticipata %", keyboardType = KeyboardType.Decimal, supporting = "Per legge al massimo 1 % (0,5 % nell'ultimo anno)") }
            item {
                SectionCard {
                    SwitchRow("Registra le rate in automatico", autoPost, { autoPost = it }, subtitle = "Alla scadenza la rata viene segnata pagata da sola (addebito diretto)")
                    if (id != null) SwitchRow("Finanziamento attivo", active, { active = it })
                }
            }
            item { TextInput(note, { note = it }, "Note", singleLine = false) }
            item {
                val p = parseAmount(principal)
                val i = parseAmount(installment)
                val n = total.toIntOrNull()
                val paid = paidBefore.toIntOrNull() ?: 0
                val tanBps = if (tan.isBlank()) null else parsePercentBps(tan)
                val taegBps = if (taeg.isBlank()) null else parsePercentBps(taeg)
                val feeBps = parsePercentBps(fee.ifBlank { "0" })
                val due = firstDue
                val valid = name.isNotBlank() && p?.isPositive == true && i?.isPositive == true && n != null && n > 0 &&
                    paid in 0..n && due != null && feeBps != null && (tan.isBlank() || tanBps != null) && (taeg.isBlank() || taegBps != null)
                Button(
                    enabled = valid && d.debtsCategory != null,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    onClick = {
                        if (!valid) return@Button
                        val base = d.loan ?: ExternalLoanEntity(
                            name = "", principalCents = 0, installmentCents = 0, totalInstallments = 1,
                            firstDueDate = due, dueDayOfMonth = due.dayOfMonth, categoryId = d.debtsCategory!!.id,
                        )
                        val loan = base.copy(
                            name = name.trim(), lender = lender.trim(), principalCents = p.cents, installmentCents = i.cents,
                            totalInstallments = n, paidBeforeTracking = paid, tanBps = tanBps, taegBps = taegBps,
                            earlyRepaymentFeeBps = feeBps, firstDueDate = due, dueDayOfMonth = due.dayOfMonth,
                            autoPost = autoPost, status = if (active) LoanStatus.ACTIVE else LoanStatus.CLOSED, note = note.trim(),
                        )
                        actions.run(done = if (id == null) "Finanziamento aggiunto" else "Finanziamento aggiornato", onSuccess = nav::back) {
                            if (id == null) externalLoans.add(loan) else externalLoans.update(loan)
                        }
                    },
                ) { Text("Salva") }
            }
        }
    }
}
