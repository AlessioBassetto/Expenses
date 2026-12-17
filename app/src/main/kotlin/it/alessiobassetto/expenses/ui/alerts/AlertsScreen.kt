package it.alessiobassetto.expenses.ui.alerts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.engine.alerts.Alert
import it.alessiobassetto.expenses.engine.alerts.AlertEngine
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.alerts.Commitment
import it.alessiobassetto.expenses.engine.alerts.Coverage
import it.alessiobassetto.expenses.engine.alerts.CoverageStatus
import it.alessiobassetto.expenses.engine.alerts.MonthForecast
import it.alessiobassetto.expenses.engine.alerts.Urgency
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.text.Countdown
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.ConfirmDialog
import it.alessiobassetto.expenses.ui.common.DatePickerDialogFor
import it.alessiobassetto.expenses.ui.common.Dot
import it.alessiobassetto.expenses.ui.common.EmptyState
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.MoneyText
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.NavRow
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.paymentInstant
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.nav.ScheduledListRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import it.alessiobassetto.expenses.ui.theme.urgencyColor
import java.time.LocalDate
import java.time.YearMonth

/** Avviso o pagamento in arrivo: tutto ciò che serve per agire. */
private data class Item(
    val kind: AlertKind,
    val sourceId: Long,
    val title: String,
    val amount: Money?,
    val isEstimate: Boolean,
    val dueDate: LocalDate,
    val effectiveDate: LocalDate,
    val urgency: Urgency?,
) {
    val key: String get() = DeepLinks.alertKey(kind, sourceId, dueDate)
    val isPostponed: Boolean get() = effectiveDate != dueDate
    val source: OccurrenceSource?
        get() = when (kind) {
            AlertKind.SUBSCRIPTION, AlertKind.PLANNED_PAYMENT -> OccurrenceSource.Scheduled(sourceId)
            AlertKind.LOAN_INSTALLMENT -> OccurrenceSource.Loan(sourceId)
            else -> null
        }
}

private fun Alert.item() = Item(kind, sourceId, title, amount, isEstimate, dueDate, effectiveDate, urgency)
private fun Commitment.item() = Item(kind, sourceId, title, amount, isEstimate, dueDate, effectiveDate, null)

private data class AlertsData(
    val today: LocalDate,
    val alerts: List<Item>,
    val upcoming: List<Item>,
    val coverage: Coverage,
    val forecast: List<MonthForecast>,
)

private enum class Action { PAY, POSTPONE, SKIP, REOPEN, REPAY, MOVE_TARGET }

@Composable
fun AlertsScreen(focus: String?) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive {
        val today = today()
        val sources = overview.alertSources(today)
        val alerts = AlertEngine.alerts(today, overview.defaultLeadDays(), sources).map { it.item() }
        val keys = alerts.map { it.key }.toSet()
        val upcoming = AlertEngine.commitments(sources, today.plusDays(30)).map { it.item() }.filter { it.key !in keys }
        AlertsData(today, alerts, upcoming, overview.coverage(today), overview.forecast(today))
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var action by rememberSaveable { mutableStateOf<Action?>(null) }
    var focusHandled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(data, focus) {
        val d = data ?: return@LaunchedEffect
        if (focus != null && !focusHandled) {
            focusHandled = true
            if ((d.alerts + d.upcoming).any { it.key == focus }) selectedKey = focus
        }
    }

    val all = data?.let { it.alerts + it.upcoming }.orEmpty()
    val selected = all.firstOrNull { it.key == selectedKey }

    SubScreen(title = "Centro Avvisi", onBack = nav::back) { padding ->
        ScreenList(padding) {
            val d = data
            if (d == null) {
                item { Loading() }
                return@ScreenList
            }
            item { CoverageSummary(d.coverage) }
            val groups = listOf(
                Urgency.RED to "Scaduti e in scadenza oggi",
                Urgency.STRONG_AMBER to "Entro 3 giorni",
                Urgency.AMBER to "Entro il preavviso",
            )
            if (d.alerts.isEmpty()) {
                item { EmptyState("Nessun pagamento scaduto o entro il preavviso ✓") }
            }
            groups.forEach { (urgency, label) ->
                val list = d.alerts.filter { it.urgency == urgency }
                if (list.isNotEmpty()) {
                    item(key = "g$urgency") { SectionTitle("$label (${list.size})") }
                    list.forEach { a -> item(key = a.key) { ItemCard(a, d.today) { selectedKey = a.key } } }
                }
            }
            if (d.upcoming.isNotEmpty()) {
                item { SectionTitle("Più avanti, entro 30 giorni") }
                d.upcoming.forEach { c -> item(key = "u" + c.key) { ItemCard(c, d.today) { selectedKey = c.key } } }
            }
            item { SectionTitle("Previsione uscite programmate") }
            item { ForecastCard(d.forecast) }
            item {
                SectionCard {
                    NavRow("Scadenze e abbonamenti", "Aggiungi o modifica le scadenze e il loro preavviso", "🗓️") { nav.go(ScheduledListRoute) }
                }
            }
        }
    }

    if (selected != null && action == null) {
        ActionSheet(selected, onDismiss = { selectedKey = null }) { chosen ->
            if (chosen == null) {
                if (selected.kind == AlertKind.SALARY) {
                    nav.go(SalaryRoute(YearMonth.of((selected.sourceId / 100).toInt(), (selected.sourceId % 100).toInt()).toString()))
                }
                selectedKey = null
            } else {
                action = chosen
            }
        }
    }
    if (selected != null && action != null) {
        val close = { action = null; selectedKey = null }
        val source = selected.source
        when (action) {
            Action.PAY -> if (source != null) {
                PayDialog(selected.title, selected.dueDate, selected.amount, selected.isEstimate, onDismiss = close) { amount, date, method ->
                    actions.run(done = "Segnato come pagato: ${selected.title}") {
                        occurrences.markPaid(source, selected.dueDate, amount, paymentInstant(date), method)
                    }
                }
            }
            Action.POSTPONE -> if (source != null) {
                DatePickerDialogFor(maxOf(selected.effectiveDate, LocalDate.now()).plusDays(7), onDismiss = close) { to ->
                    close()
                    actions.run(done = "Posticipato al ${Fmt.date(to)}") { occurrences.postpone(source, selected.dueDate, to) }
                }
            }
            Action.SKIP -> if (source != null) {
                ConfirmDialog(
                    title = "Saltare questo giro?",
                    text = "\"${selected.title}\" del ${Fmt.date(selected.dueDate)} si chiude senza registrare spese. Le prossime ricorrenze restano.",
                    confirmLabel = "Salta",
                    onConfirm = { actions.run(done = "Saltato questo giro") { occurrences.skip(source, selected.dueDate) } },
                    onDismiss = close,
                )
            }
            Action.REOPEN -> if (source != null) {
                ConfirmDialog(
                    title = "Ripristinare la data originale?",
                    text = "La scadenza torna al ${Fmt.date(selected.dueDate)}.",
                    confirmLabel = "Ripristina",
                    onConfirm = { actions.run(done = "Data originale ripristinata") { occurrences.reopen(source, selected.dueDate) } },
                    onDismiss = close,
                )
            }
            Action.REPAY -> AmountDialog(
                title = "Reintegra al Fondo",
                message = selected.title,
                confirmLabel = "Reintegra",
                initial = selected.amount,
                noteLabel = "Nota (facoltativa)",
                onDismiss = close,
            ) { amount, note -> actions.run(done = "Reintegrati ${Fmt.money(amount)}") { ledger.repayInternalLoan(selected.sourceId, amount, note) } }
            Action.MOVE_TARGET -> DatePickerDialogFor(selected.dueDate.plusDays(30), onDismiss = close) { to ->
                close()
                actions.run(done = "Rientro spostato al ${Fmt.date(to)}") {
                    val loan = internalLoans.get(selected.sourceId) ?: return@run
                    internalLoans.updateDetails(selected.sourceId, loan.loan.reason, to)
                }
            }
            null -> {}
        }
    }
}

@Composable
private fun CoverageSummary(c: Coverage) {
    val color = when (c.status) {
        CoverageStatus.OK -> AppTheme.colors.saving
        CoverageStatus.SHORT_WITHIN_30_DAYS -> AppTheme.colors.warning
        CoverageStatus.SHORT_WITHIN_7_DAYS -> AppTheme.colors.debt
    }
    SectionCard(title = "Soldi già prenotati", accent = color) {
        LabelValue("Saldo disponibile", Fmt.money(c.available), emphasize = true)
        LabelValue("Entro 7 giorni", Fmt.money(c.booked7), valueColor = if (c.shortfall7.isPositive) AppTheme.colors.debt else Color.Unspecified)
        LabelValue("Entro 30 giorni", Fmt.money(c.booked30), valueColor = if (c.shortfall30.isPositive) AppTheme.colors.warning else Color.Unspecified)
        Text(
            when (c.status) {
                CoverageStatus.OK -> "Il saldo copre tutto ✓"
                CoverageStatus.SHORT_WITHIN_7_DAYS -> "Mancano ${Fmt.money(c.shortfall7)} per i prossimi 7 giorni"
                CoverageStatus.SHORT_WITHIN_30_DAYS -> "Mancano ${Fmt.money(c.shortfall30)} per i prossimi 30 giorni"
            },
            color = color,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ItemCard(item: Item, today: LocalDate, onClick: () -> Unit) {
    val color = item.urgency?.let { urgencyColor(it) } ?: AppTheme.colors.muted
    SectionCard(accent = color, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    Countdown.label(today, item.effectiveDate).replaceFirstChar { it.uppercase() } + " · " + Fmt.date(item.effectiveDate),
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (item.isPostponed) Muted("Posticipata dal ${Fmt.date(item.dueDate)}")
            }
            Column(horizontalAlignment = Alignment.End) {
                item.amount?.let { MoneyText(it, fontWeight = FontWeight.SemiBold) }
                if (item.isEstimate) Tag("stima", AppTheme.colors.warning)
                kindLabel(item.kind)?.let { Muted(it) }
            }
        }
    }
}

private fun kindLabel(kind: AlertKind): String? = when (kind) {
    AlertKind.SUBSCRIPTION -> "Abbonamento"
    AlertKind.PLANNED_PAYMENT -> "Scadenza"
    AlertKind.LOAN_INSTALLMENT -> "Rata"
    AlertKind.INTERNAL_LOAN_REPAYMENT -> "Reintegro"
    AlertKind.SALARY -> null
}

@Composable
private fun ActionSheet(item: Item, onDismiss: () -> Unit, onChoose: (Action?) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            Muted(
                listOfNotNull(
                    item.amount?.let { (if (item.isEstimate) "circa " else "") + Fmt.money(it) },
                    "scadenza ${Fmt.date(item.effectiveDate)}",
                ).joinToString(" · "),
            )
            Spacer(Modifier.height(12.dp))
            when (item.kind) {
                AlertKind.SALARY -> SheetAction("💶  Inserisci lo stipendio") { onChoose(null) }
                AlertKind.INTERNAL_LOAN_REPAYMENT -> {
                    SheetAction("✓  Reintegra al Fondo") { onChoose(Action.REPAY) }
                    SheetAction("📅  Sposta la data di rientro") { onChoose(Action.MOVE_TARGET) }
                }
                else -> {
                    SheetAction("✓  Segna come pagato") { onChoose(Action.PAY) }
                    SheetAction("📅  Posticipa") { onChoose(Action.POSTPONE) }
                    SheetAction("⏭  Salta / ignora questo giro") { onChoose(Action.SKIP) }
                    if (item.isPostponed) SheetAction("↩  Ripristina la data originale") { onChoose(Action.REOPEN) }
                }
            }
        }
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

@Composable
private fun ForecastCard(forecast: List<MonthForecast>) {
    SectionCard {
        forecast.forEachIndexed { i, f ->
            Text(Fmt.monthTitle(f.month), style = MaterialTheme.typography.titleSmall)
            if (i == 0) {
                LabelValue("Già pagate", Fmt.money(f.paid))
                LabelValue("Ancora da pagare", Fmt.money(f.open))
            }
            LabelValue("Totale previsto", Fmt.money(f.total), emphasize = true)
            if (i < forecast.lastIndex) Spacer(Modifier.height(8.dp))
        }
        Muted("Abbonamenti, rate e scadenze registrate. Le spese quotidiane non sono incluse.")
    }
}
