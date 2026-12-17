package it.alessiobassetto.expenses.ui.movements

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.CategoryGrid
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.ConfirmDialog
import it.alessiobassetto.expenses.ui.common.DateField
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.common.TimePickerDialogFor
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private data class EditData(
    val movement: MovementEntity?,
    val categories: List<CategoryEntity>,
    val link: String?,
    val missing: Boolean,
)

/** Nuova spesa o entrata (con tutti i campi), oppure modifica e cancellazione di un movimento esistente. */
@Composable
fun MovementEditScreen(id: Long?, initialKind: MovementKind) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive(id) {
        val m = id?.let { ledger.get(it) }
        val link = m?.let {
            when {
                it.externalLoanId != null -> externalLoans.get(it.externalLoanId)?.loan?.let { l -> "Pagamento del finanziamento \"${l.name}\"" }
                it.scheduledPaymentId != null -> scheduledPayments.get(it.scheduledPaymentId)?.let { s -> "Pagamento della scadenza \"${s.name}\"" }
                it.internalLoanId != null -> internalLoans.get(it.internalLoanId)?.loan?.let { l ->
                    "Collegato al prestito dal Fondo" + if (l.reason.isNotBlank()) " \"${l.reason}\"" else ""
                }
                else -> null
            }
        }
        EditData(m, categories.getAll().filter { !it.isArchived || it.id == m?.categoryId }.sortedBy { it.sortOrder }, link, id != null && m == null)
    }

    var initialized by rememberSaveable { mutableStateOf(id == null) }
    var kind by rememberSaveable { mutableStateOf(if (initialKind == MovementKind.INCOME) MovementKind.INCOME else MovementKind.EXPENSE) }
    var amount by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var avoidable by rememberSaveable { mutableStateOf(false) }
    var method by rememberSaveable { mutableStateOf<PaymentMethod?>(null) }
    var incomeType by rememberSaveable { mutableStateOf(IncomeType.OTHER) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var time by rememberSaveable { mutableStateOf(LocalTime.now().withSecond(0).withNano(0)) }
    var note by rememberSaveable { mutableStateOf("") }
    var fromFund by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(data) {
        val m = data?.movement
        if (!initialized && m != null) {
            kind = m.kind
            amount = Fmt.moneyInput(Money(m.amountCents))
            categoryId = m.categoryId
            avoidable = m.isAvoidable
            method = m.paymentMethod
            m.incomeType?.let { incomeType = it }
            val local = LocalDateTime.ofInstant(m.occurredAt, ZoneId.systemDefault())
            date = local.toLocalDate()
            time = local.toLocalTime().withSecond(0).withNano(0)
            note = m.note
            initialized = true
        }
    }

    val existing = data?.movement
    val title = when {
        id == null -> "Nuovo movimento"
        existing == null -> "Movimento"
        else -> "Modifica: " + describe(existing, data?.categories?.firstOrNull { it.id == existing.categoryId })
    }

    SubScreen(
        title = title,
        onBack = nav::back,
        actions = {
            if (existing != null) {
                IconButton(onClick = { confirmDelete = true }) { AppIcon(R.drawable.ic_delete, "Elimina", tint = AppTheme.colors.debt) }
            }
        },
    ) { padding ->
        val d = data
        ScreenList(padding) {
            if (d == null || !initialized) {
                item { if (d?.missing == true) Muted("Movimento non trovato: forse è stato eliminato.") else Loading() }
                return@ScreenList
            }
            if (id == null) {
                item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(MovementKind.EXPENSE to "Spesa", MovementKind.INCOME to "Entrata").forEachIndexed { i, (k, label) ->
                            SegmentedButton(
                                selected = kind == k,
                                onClick = { kind = k },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(label) }
                        }
                    }
                }
            }
            d.link?.let { item { SectionCard { Muted(it) } } }
            item { AmountField(amount, { amount = it }, "Importo") }

            when (kind) {
                MovementKind.EXPENSE -> {
                    item {
                        Text("Categoria", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        CategoryGrid(d.categories, categoryId, onPick = { categoryId = it.id }, tileHeight = 60.dp)
                    }
                    item {
                        SwitchRow(
                            "Spesa evitabile / errore",
                            avoidable,
                            { avoidable = it },
                            subtitle = "Impulso, snack inutile, acquisto di cui ti penti: finisce nel Muro degli Errori",
                        )
                    }
                    item {
                        Text("Metodo di pagamento (facoltativo)", style = MaterialTheme.typography.titleSmall)
                        ChoiceChips(PaymentMethod.entries, method, Fmt::paymentMethod, { method = it }, allowDeselect = true, onDeselect = { method = null })
                    }
                    if (id == null) {
                        item {
                            SwitchRow(
                                "Pagata con il Fondo Risparmio",
                                fromFund,
                                { fromFund = it },
                                subtitle = "I soldi escono dal Fondo e diventano un prestito a te stesso da reintegrare",
                            )
                        }
                    }
                }
                MovementKind.INCOME -> item {
                    if (id == null) {
                        Text("Tipo di entrata", style = MaterialTheme.typography.titleSmall)
                        ChoiceChips(IncomeType.entries.filter { it != IncomeType.SALARY }, incomeType, Fmt::incomeType, { incomeType = it })
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { nav.go(SalaryRoute()) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text("Per lo stipendio usa la schermata Stipendio: scala da sola la quota fissa")
                        }
                    } else {
                        Muted("Tipo: ${Fmt.incomeType(incomeType)}" + (existing?.salaryYearMonth?.let { " di ${Fmt.month(it)}" } ?: ""))
                    }
                }
                else -> item { Muted(existing?.let { describe(it, null) } ?: "") }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("Data", date, { it?.let { date = it } }, Modifier.weight(1f))
                    OutlinedTextField(
                        value = Fmt.time(LocalDateTime.of(date, time)),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Ora") },
                        modifier = Modifier.weight(0.6f).clickable { pickTime = true },
                        enabled = false,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                    )
                }
            }
            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    placeholder = { Text("Dettagli: cosa, dove, perché") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
            item {
                val parsed = parseAmount(amount)
                val valid = parsed != null && parsed.isPositive && (kind != MovementKind.EXPENSE || categoryId != null)
                Button(
                    onClick = {
                        val money = parsed ?: return@Button
                        val at = LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant()
                        val trimmed = note.trim()
                        if (existing == null) {
                            actions.run(done = if (kind == MovementKind.EXPENSE) "Spesa salvata" else "Entrata salvata", onSuccess = nav::back) {
                                if (kind == MovementKind.EXPENSE) {
                                    val cat = categoryId ?: return@run
                                    if (fromFund) {
                                        ledger.payWithSavingsFund(money, cat, trimmed, avoidable, method, at)
                                    } else {
                                        ledger.addExpense(money, cat, trimmed, avoidable, method, at)
                                    }
                                } else {
                                    ledger.addIncome(money, incomeType, note = trimmed, occurredAt = at)
                                }
                            }
                        } else {
                            val updated = existing.copy(
                                amountCents = money.cents,
                                categoryId = if (existing.kind == MovementKind.EXPENSE) categoryId else existing.categoryId,
                                isAvoidable = existing.kind == MovementKind.EXPENSE && avoidable,
                                paymentMethod = if (existing.kind == MovementKind.EXPENSE) method else existing.paymentMethod,
                                note = trimmed,
                                occurredAt = at,
                            )
                            actions.run(done = "Movimento aggiornato", onSuccess = nav::back) { ledger.update(updated) }
                        }
                    },
                    enabled = valid,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(if (existing == null) "Salva" else "Salva modifiche") }
            }
        }
    }

    if (pickTime) {
        TimePickerDialogFor(time, onDismiss = { pickTime = false }) { time = it; pickTime = false }
    }
    if (confirmDelete && existing != null) {
        val consequence = when {
            existing.scheduledPaymentId != null || existing.externalLoanId != null -> " La scadenza collegata tornerà da pagare."
            existing.internalLoanId != null -> " Il prestito dal Fondo collegato verrà aggiornato."
            else -> ""
        }
        ConfirmDialog(
            title = "Eliminare il movimento?",
            text = "${Fmt.money(Money(existing.amountCents))} del ${Fmt.date(existing.localDate)}.$consequence Non si può annullare.",
            confirmLabel = "Elimina",
            destructive = true,
            onConfirm = { actions.run(done = "Movimento eliminato", onSuccess = nav::back) { ledger.delete(existing.id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}
