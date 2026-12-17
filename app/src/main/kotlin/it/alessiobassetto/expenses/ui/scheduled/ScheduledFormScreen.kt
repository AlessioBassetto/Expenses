package it.alessiobassetto.expenses.ui.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.PostingMode
import it.alessiobassetto.expenses.engine.model.ScheduleStatus
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.Annualized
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
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate

private enum class Frequency(val label: String, val unit: PeriodUnit?, val count: Int?) {
    ONE_OFF("Una tantum", null, null),
    WEEKLY("Settimanale", PeriodUnit.WEEK, 1),
    MONTHLY("Mensile", PeriodUnit.MONTH, 1),
    BIMONTHLY("Bimestrale", PeriodUnit.MONTH, 2),
    QUARTERLY("Trimestrale", PeriodUnit.MONTH, 3),
    SEMIANNUAL("Semestrale", PeriodUnit.MONTH, 6),
    YEARLY("Annuale", PeriodUnit.YEAR, 1),
    CUSTOM("Personalizzata", null, null),
    ;

    companion object {
        fun of(unit: PeriodUnit?, count: Int?): Frequency =
            if (unit == null) ONE_OFF else entries.firstOrNull { it.unit == unit && it.count == (count ?: 1) } ?: CUSTOM
    }
}

private val UNIT_LABELS = mapOf(PeriodUnit.DAY to "giorni", PeriodUnit.WEEK to "settimane", PeriodUnit.MONTH to "mesi", PeriodUnit.YEAR to "anni")
private val LEAD_CHOICES = listOf<Int?>(null, 1, 3, 7, 14, 30)

private data class FormData(val item: ScheduledPaymentEntity?, val categories: List<CategoryEntity>, val defaultLead: Int)

/** Abbonamento o scadenza personalizzata: titolo, importo (anche stimato), data, frequenza, categoria, preavviso, nota. */
@Composable
fun ScheduledFormScreen(id: Long?, initialKind: ScheduledKind) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive(id) {
        FormData(
            id?.let { scheduledPayments.get(it) },
            categories.getAll().filter { !it.isArchived }.sortedBy { it.sortOrder },
            overview.defaultLeadDays(),
        )
    }

    var initialized by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var estimate by rememberSaveable { mutableStateOf(false) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var start by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var frequency by rememberSaveable { mutableStateOf(if (initialKind == ScheduledKind.SUBSCRIPTION) Frequency.MONTHLY else Frequency.ONE_OFF) }
    var customCount by rememberSaveable { mutableStateOf("1") }
    var customUnit by rememberSaveable { mutableStateOf(PeriodUnit.MONTH) }
    var end by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var autoPost by rememberSaveable { mutableStateOf(false) }
    var leadDays by rememberSaveable { mutableStateOf<Int?>(null) }
    var method by rememberSaveable { mutableStateOf<PaymentMethod?>(null) }
    var status by rememberSaveable { mutableStateOf(ScheduleStatus.ACTIVE) }
    var toCancel by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(data) {
        val d = data ?: return@LaunchedEffect
        if (initialized) return@LaunchedEffect
        val s = d.item
        if (s != null) {
            kind = s.kind; name = s.name; amount = Fmt.moneyInput(Money(s.amountCents)); estimate = s.isEstimate
            categoryId = s.categoryId; start = s.startDate; frequency = Frequency.of(s.periodUnit, s.periodCount)
            customCount = (s.periodCount ?: 1).toString(); customUnit = s.periodUnit ?: PeriodUnit.MONTH
            end = s.endDate; autoPost = s.postingMode == PostingMode.AUTO_POST; leadDays = s.leadDays
            method = s.paymentMethod; status = s.status; toCancel = s.markedToCancel; note = s.note
        } else if (initialKind == ScheduledKind.SUBSCRIPTION) {
            categoryId = d.categories.firstOrNull { it.systemKey == CategoryKey.SUBSCRIPTIONS }?.id
        }
        initialized = true
    }

    val isSub = kind == ScheduledKind.SUBSCRIPTION
    SubScreen(
        title = when {
            id != null -> "Modifica"
            isSub -> "Nuovo abbonamento"
            else -> "Nuova scadenza"
        },
        onBack = nav::back,
        actions = {
            if (id != null) IconButton(onClick = { confirmDelete = true }) { AppIcon(R.drawable.ic_delete, "Elimina", tint = AppTheme.colors.debt) }
        },
    ) { padding ->
        ScreenList(padding) {
            val d = data
            if (d == null || !initialized) {
                item { Loading() }
                return@ScreenList
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(ScheduledKind.SUBSCRIPTION to "Abbonamento", ScheduledKind.PLANNED to "Scadenza").forEachIndexed { i, (k, label) ->
                        SegmentedButton(
                            selected = kind == k,
                            onClick = {
                                kind = k
                                if (k == ScheduledKind.SUBSCRIPTION && frequency == Frequency.ONE_OFF) frequency = Frequency.MONTHLY
                                if (k == ScheduledKind.PLANNED) toCancel = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
            }
            item {
                TextInput(name, { name = it }, if (isSub) "Nome (es. Netflix, palestra, telefono)" else "Titolo (es. Bollo auto, assicurazione, regalo)")
            }
            item { AmountField(amount, { amount = it }, if (estimate) "Importo stimato" else "Importo") }
            if (!isSub) item { SwitchRow("Importo stimato", estimate, { estimate = it }, subtitle = "Per bollette e spese variabili: lo correggi quando paghi") }
            item {
                DateField(
                    if (isSub) "Prossimo addebito" else "Data di scadenza",
                    start,
                    { start = it },
                    supporting = if (frequency != Frequency.ONE_OFF) "Le ricorrenze successive partono da qui" else null,
                )
            }
            item {
                Text("Frequenza", style = MaterialTheme.typography.titleSmall)
                ChoiceChips(Frequency.entries.filter { isSub.not() || it != Frequency.ONE_OFF }, frequency, { it.label }, { frequency = it })
            }
            if (frequency == Frequency.CUSTOM) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextInput(customCount, { customCount = it.filter(Char::isDigit).take(3) }, "Ogni", Modifier.weight(0.4f), keyboardType = KeyboardType.Number)
                        ChoiceChips(PeriodUnit.entries, customUnit, { UNIT_LABELS.getValue(it) }, { customUnit = it }, Modifier.weight(1f))
                    }
                }
            }
            if (frequency != Frequency.ONE_OFF) {
                item { DateField("Fine (facoltativa)", end, { end = it }, allowClear = true) }
            }
            item {
                Text("Categoria", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                CategoryGrid(d.categories, categoryId, onPick = { categoryId = it.id }, tileHeight = 60.dp)
            }
            item {
                SectionCard(title = "Avviso e pagamento") {
                    Text("Preavviso", style = MaterialTheme.typography.bodyMedium)
                    ChoiceChips(LEAD_CHOICES, leadDays, { it?.let { n -> if (n == 1) "1 giorno" else "$n giorni" } ?: "Predefinito (${d.defaultLead} gg)" }, { leadDays = it })
                    SwitchRow(
                        "Addebito automatico",
                        autoPost,
                        { autoPost = it },
                        subtitle = "Alla scadenza il movimento si registra da solo. Spento: avviso e conferma rapida.",
                    )
                    Text("Metodo di pagamento", style = MaterialTheme.typography.bodyMedium)
                    ChoiceChips(PaymentMethod.entries, method, Fmt::paymentMethod, { method = it }, allowDeselect = true, onDeselect = { method = null })
                }
            }
            if (isSub || id != null) {
                item {
                    SectionCard {
                        if (isSub) {
                            SwitchRow("Da disdire / poco usato", toCancel, { toCancel = it }, subtitle = "Finisce tra le leve di risparmio di Dura Realtà")
                        }
                        if (id != null) {
                            Text("Stato", style = MaterialTheme.typography.bodyMedium)
                            ChoiceChips(
                                ScheduleStatus.entries,
                                status,
                                { when (it) { ScheduleStatus.ACTIVE -> "Attivo"; ScheduleStatus.PAUSED -> "In pausa"; ScheduleStatus.ENDED -> "Terminato" } },
                                { status = it },
                            )
                        }
                    }
                }
            }
            item { TextInput(note, { note = it }, "Note", singleLine = false) }

            val parsed = parseAmount(amount)
            val (unit, count) = when (frequency) {
                Frequency.CUSTOM -> customUnit to customCount.toIntOrNull()
                else -> frequency.unit to frequency.count
            }
            val yearly = parsed?.takeIf { it.isPositive }?.let { Annualized.cost(it, unit, count ?: 1) }
            if (yearly != null) {
                item { Muted("Costo annualizzato: ${Fmt.money(yearly)} (${Fmt.money(Annualized.monthly(yearly))} al mese)") }
            }
            item {
                val date = start
                val valid = name.isNotBlank() && parsed?.isPositive == true && date != null && categoryId != null &&
                    (frequency != Frequency.CUSTOM || (count != null && count in 1..120))
                Button(
                    enabled = valid,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    onClick = {
                        if (!valid) return@Button
                        val base = d.item ?: ScheduledPaymentEntity(kind = kind, name = "", amountCents = 1, categoryId = categoryId!!, startDate = date)
                        val entity = base.copy(
                            kind = kind,
                            name = name.trim(),
                            amountCents = parsed.cents,
                            isEstimate = !isSub && estimate,
                            categoryId = categoryId!!,
                            startDate = date,
                            periodUnit = unit,
                            periodCount = if (unit == null) null else count,
                            anchorDay = date.dayOfMonth,
                            endDate = if (unit == null) null else end,
                            status = status,
                            markedToCancel = isSub && toCancel,
                            postingMode = if (autoPost) PostingMode.AUTO_POST else PostingMode.REMIND,
                            leadDays = leadDays,
                            paymentMethod = method,
                            note = note.trim(),
                        )
                        actions.run(done = if (id == null) "Salvato" else "Modifiche salvate", onSuccess = nav::back) {
                            if (id == null) scheduledPayments.add(entity) else scheduledPayments.update(entity)
                        }
                    },
                ) { Text("Salva") }
            }
        }
    }

    if (confirmDelete && id != null) {
        ConfirmDialog(
            title = "Eliminare \"$name\"?",
            text = "Spariscono la scadenza e le sue ricorrenze future. I pagamenti già registrati restano in Movimenti. " +
                "Per fermarla senza perdere lo storico puoi invece impostarla \"Terminato\".",
            confirmLabel = "Elimina",
            destructive = true,
            onConfirm = { actions.run(done = "Eliminato", onSuccess = nav::back) { scheduledPayments.delete(id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}
