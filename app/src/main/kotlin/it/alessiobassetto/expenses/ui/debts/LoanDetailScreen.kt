package it.alessiobassetto.expenses.ui.debts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.repository.OccurrenceSource
import it.alessiobassetto.expenses.domain.LoanView
import it.alessiobassetto.expenses.engine.debt.Amortization
import it.alessiobassetto.expenses.engine.debt.EarlyRepayment
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.LoanStatus
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.alerts.PayDialog
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.ConfirmDialog
import it.alessiobassetto.expenses.ui.common.DateField
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.Progress
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.paymentInstant
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LoanFormRoute
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate

private data class LoanDetail(val view: LoanView?)

private enum class LoanDialog { PAY, EXTRA, STATEMENT, CLOSE, DELETE }

@Composable
fun LoanDetailScreen(id: Long) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive(id) { LoanDetail(overview.loan(id)) }
    var dialog by rememberSaveable { mutableStateOf<LoanDialog?>(null) }
    var menu by remember { mutableStateOf(false) }
    val view = data?.view

    SubScreen(
        title = view?.loan?.name ?: "Finanziamento",
        onBack = nav::back,
        actions = {
            if (view != null) {
                IconButton(onClick = { nav.go(LoanFormRoute(id)) }) { AppIcon(R.drawable.ic_edit, "Modifica", tint = MaterialTheme.colorScheme.onSurface) }
                IconButton(onClick = { menu = true }) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Aggiorna residuo da estratto conto") }, onClick = { menu = false; dialog = LoanDialog.STATEMENT })
                    if (view.loan.status == LoanStatus.ACTIVE) {
                        DropdownMenuItem(text = { Text("Segna come estinto") }, onClick = { menu = false; dialog = LoanDialog.CLOSE })
                    }
                    DropdownMenuItem(text = { Text("Elimina", color = AppTheme.colors.debt) }, onClick = { menu = false; dialog = LoanDialog.DELETE })
                }
            }
        },
    ) { padding ->
        ScreenList(padding) {
            if (data == null) {
                item { Loading() }
                return@ScreenList
            }
            if (view == null) {
                item { Muted("Finanziamento non trovato: forse è stato eliminato.") }
                return@ScreenList
            }
            val loan = view.loan
            val s = view.summary
            item {
                SectionCard(accent = AppTheme.colors.debt) {
                    if (loan.lender.isNotBlank()) Muted(loan.lender)
                    if (loan.status == LoanStatus.CLOSED) Text("Estinto ✓", color = AppTheme.colors.saving, fontWeight = FontWeight.Bold)
                    Progress(s.paidInstallments.toFloat() / loan.totalInstallments, AppTheme.colors.saving)
                    Spacer(Modifier.height(4.dp))
                    Text("${s.paidInstallments} rate pagate su ${loan.totalInstallments} · ne restano ${s.remainingInstallments}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Muted("Quota capitale residua")
                    Text(Fmt.money(s.residualPrincipal), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = AppTheme.colors.debt)
                    LabelValue("Costo residuo totale (rate rimanenti)", Fmt.money(s.residualTotalCost))
                    LabelValue("Di cui interessi", Fmt.money(s.residualInterest))
                    s.nextDueDate?.let { LabelValue("Prossima rata", "${Fmt.date(it)} · ${Fmt.money(loan.installmentCents)}") }
                    s.estimatedPayoffDate?.let { LabelValue("Estinzione stimata", Fmt.date(it)) }
                }
            }
            item {
                SectionCard(title = "Condizioni") {
                    LabelValue("Importo finanziato", Fmt.money(loan.principalCents))
                    LabelValue("Rata mensile", Fmt.money(loan.installmentCents))
                    loan.tanBps?.let { LabelValue("TAN", Fmt.percent(it)) }
                    loan.taegBps?.let { LabelValue("TAEG", Fmt.percent(it)) }
                    if (s.rateIsImplicit) {
                        LabelValue("Tasso stimato dalle rate", Fmt.percent(Amortization.tanBps(s.monthlyRate)))
                        Muted("Senza TAN, il tasso è ricavato da importo, rata e numero di rate.")
                    }
                    LabelValue("Prima rata", Fmt.date(loan.firstDueDate))
                    LabelValue("Penale estinzione anticipata", Fmt.percent(loan.earlyRepaymentFeeBps))
                    loan.residualOverrideCents?.let { cents ->
                        LabelValue("Residuo da estratto conto", "${Fmt.money(cents)} al ${loan.residualOverrideDate?.let(Fmt::date) ?: "—"}")
                    }
                    if (loan.autoPost) Muted("Le rate si registrano da sole alla scadenza.")
                    if (loan.note.isNotBlank()) Muted(loan.note)
                }
            }
            if (loan.status == LoanStatus.ACTIVE && s.remainingInstallments > 0) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { dialog = LoanDialog.PAY }, modifier = Modifier.weight(1f), enabled = s.nextDueDate != null) { Text("Paga rata") }
                        OutlinedButton(onClick = { dialog = LoanDialog.EXTRA }, modifier = Modifier.weight(1f)) { Text("Versamento extra") }
                    }
                }
                item { Simulator(view) }
            }
        }
    }

    val v = view ?: return
    when (dialog) {
        null -> {}
        LoanDialog.PAY -> {
            val due = v.summary.nextDueDate
            if (due != null) {
                PayDialog("Rata ${v.loan.name}", due, Money(v.loan.installmentCents), false, onDismiss = { dialog = null }) { amount, date, method ->
                    actions.run(done = "Rata pagata") {
                        occurrences.markPaid(OccurrenceSource.Loan(id), due, amount, paymentInstant(date), method)
                    }
                }
            }
        }
        LoanDialog.EXTRA -> AmountDialog(
            title = "Versamento extra",
            message = "Riduce il capitale residuo di \"${v.loan.name}\". Usa il simulatore per vedere quanto risparmi.",
            confirmLabel = "Registra",
            noteLabel = "Nota (facoltativa)",
            onDismiss = { dialog = null },
        ) { amount, note ->
            actions.run(done = "Versamento extra registrato") {
                ledger.recordLoanPayment(id, amount, LoanPaymentType.EXTRA, note.ifBlank { "Extra ${v.loan.name}" })
            }
        }
        LoanDialog.STATEMENT -> StatementDialog(onDismiss = { dialog = null }) { amount, date ->
            actions.run(done = "Residuo aggiornato") { externalLoans.setResidualFromStatement(id, amount, date) }
        }
        LoanDialog.CLOSE -> ConfirmDialog(
            title = "Segnare come estinto?",
            text = "Il finanziamento esce da avvisi, impegni e debito totale. Puoi riattivarlo modificandolo.",
            confirmLabel = "Estinto",
            onConfirm = { actions.run(done = "Finanziamento estinto", onSuccess = nav::back) { externalLoans.setStatus(id, LoanStatus.CLOSED) } },
            onDismiss = { dialog = null },
        )
        LoanDialog.DELETE -> ConfirmDialog(
            title = "Eliminare il finanziamento?",
            text = "Si cancellano la scheda e lo stato delle rate. I movimenti già registrati restano in Movimenti. Non si può annullare.",
            confirmLabel = "Elimina",
            destructive = true,
            onConfirm = { actions.run(done = "Finanziamento eliminato", onSuccess = nav::back) { externalLoans.delete(id) } },
            onDismiss = { dialog = null },
        )
    }
}

/** Simulatore di estinzione anticipata / versamento extra, calcolato al volo dal motore. */
@Composable
private fun Simulator(view: LoanView) {
    var oneOff by rememberSaveable { mutableStateOf("") }
    var monthly by rememberSaveable { mutableStateOf("") }
    val one = parseAmount(oneOff)?.takeIf { !it.isNegative } ?: Money.ZERO
    val extra = parseAmount(monthly)?.takeIf { !it.isNegative } ?: Money.ZERO
    val result = remember(view, one, extra) {
        EarlyRepayment.simulate(
            residual = view.summary.residualPrincipal,
            monthlyRate = view.summary.monthlyRate,
            installment = Money(view.loan.installmentCents),
            oneOff = one,
            monthlyExtra = extra,
            feeBps = view.loan.earlyRepaymentFeeBps,
        )
    }
    SectionCard(title = "Simulatore estinzione anticipata") {
        AmountField(oneOff, { oneOff = it }, "Versamento unico subito", allowZero = true)
        AmountField(monthly, { monthly = it }, "Extra ogni mese", allowZero = true)
        Spacer(Modifier.height(4.dp))
        when {
            result == null -> Text("La rata attuale non copre gli interessi: controlla i dati del finanziamento.", color = AppTheme.colors.debt)
            one.isZero && extra.isZero -> Muted("Scrivi un importo per vedere quanti mesi e quanti interessi risparmi.")
            else -> Column {
                LabelValue("Mesi che restano", "${result.baseMonths} → ${result.newMonths}")
                LabelValue(
                    "Mesi risparmiati",
                    Fmt.duration(result.monthsSaved),
                    valueColor = if (result.monthsSaved > 0) AppTheme.colors.saving else androidx.compose.ui.graphics.Color.Unspecified,
                    emphasize = true,
                )
                LabelValue("Interessi", "${Fmt.money(result.baseInterest)} → ${Fmt.money(result.newInterest)}")
                LabelValue("Interessi risparmiati", Fmt.money(result.interestSaved), valueColor = AppTheme.colors.saving)
                if (result.fee.isPositive) LabelValue("Penale stimata", "−" + Fmt.money(result.fee), valueColor = AppTheme.colors.warning)
                LabelValue(
                    "Risparmio netto",
                    Fmt.money(result.netSaving),
                    valueColor = if (result.netSaving.isPositive) AppTheme.colors.saving else AppTheme.colors.debt,
                    emphasize = true,
                )
            }
        }
    }
}

@Composable
private fun StatementDialog(onDismiss: () -> Unit, onConfirm: (Money, LocalDate) -> Unit) {
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    val parsed = parseAmount(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Residuo da estratto conto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("Il debito residuo indicato dalla banca sostituisce la stima calcolata.")
                AmountField(amount, { amount = it }, "Capitale residuo", allowZero = true)
                DateField("Alla data", date, { it?.let { d -> date = d } })
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null && !parsed.isNegative, onClick = { parsed?.let { onConfirm(it, date) }; onDismiss() }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

