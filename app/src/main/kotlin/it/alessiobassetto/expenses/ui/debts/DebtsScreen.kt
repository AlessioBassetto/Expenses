package it.alessiobassetto.expenses.ui.debts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.data.db.entity.InternalLoanWithRepayments
import it.alessiobassetto.expenses.domain.LoanView
import it.alessiobassetto.expenses.engine.model.InternalLoanStatus
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.DateField
import it.alessiobassetto.expenses.ui.common.Divider
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.NavRow
import it.alessiobassetto.expenses.ui.common.Progress
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LoanDetailRoute
import it.alessiobassetto.expenses.ui.nav.LoanFormRoute
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.nav.ScheduledListRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate
import java.time.YearMonth

private data class DebtsData(
    val available: Money,
    val savings: Money,
    val internal: List<InternalLoanWithRepayments>,
    val loans: List<LoanView>,
    val fixedMonthly: Money,
    val fixedThisMonth: Money?,
    val today: LocalDate,
) {
    val internalDebt: Money get() = internal.fold(Money.ZERO) { acc, l -> acc + l.remaining }
    val externalDebt: Money get() = loans.fold(Money.ZERO) { acc, l -> acc + l.summary.residualPrincipal }
}

private sealed interface FundDialog {
    data object Deposit : FundDialog
    data object Borrow : FundDialog
    data object AlignFund : FundDialog
    data class Repay(val loanId: Long, val remaining: Long, val reason: String) : FundDialog
    data class EditLoan(val loanId: Long, val reason: String, val target: LocalDate?) : FundDialog
}

@Composable
fun DebtsScreen(padding: PaddingValues) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive {
        val today = today()
        DebtsData(
            available = ledger.balance(Pot.AVAILABLE),
            savings = ledger.balance(Pot.SAVINGS),
            internal = database.internalLoanDao().getAllWithRepayments(),
            loans = overview.loans(),
            fixedMonthly = salary.standardFixedSavings(),
            fixedThisMonth = salary.fixedSavingsMovement(YearMonth.from(today))?.let { Money(it.amountCents) },
            today = today,
        )
    }
    var dialog by rememberSaveable(stateSaver = FundDialogSaver) { mutableStateOf<FundDialog?>(null) }
    var showSettled by rememberSaveable { mutableStateOf(false) }

    ScreenList(padding) {
        val d = data
        if (d == null) {
            item { Loading() }
            return@ScreenList
        }
        item {
            SectionCard(title = "Esposizione debitoria totale", accent = if ((d.internalDebt + d.externalDebt).isPositive) AppTheme.colors.debt else AppTheme.colors.saving) {
                val total = d.internalDebt + d.externalDebt
                Text(
                    Fmt.money(total),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (total.isPositive) AppTheme.colors.debt else AppTheme.colors.saving,
                )
                LabelValue("Finanziamenti esterni (capitale residuo)", Fmt.money(d.externalDebt))
                LabelValue("Prestiti dal Fondo da reintegrare", Fmt.money(d.internalDebt))
            }
        }

        item { SectionTitle("Fondo Risparmio") }
        item {
            SectionCard(accent = AppTheme.colors.saving) {
                Muted("Saldo reale del Fondo")
                Text(Fmt.money(d.savings), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = AppTheme.colors.saving)
                if (d.internalDebt.isPositive) {
                    LabelValue("Ti devi ancora", Fmt.money(d.internalDebt), valueColor = AppTheme.colors.warning)
                    LabelValue("Fondo dopo i reintegri", Fmt.money(d.savings + d.internalDebt))
                }
                LabelValue(
                    "Quota fissa mensile",
                    if (d.fixedMonthly.isPositive) Fmt.money(d.fixedMonthly) else "non impostata",
                )
                d.fixedThisMonth?.let { LabelValue("Accantonata questo mese", "${Fmt.money(it)} ✓", valueColor = AppTheme.colors.saving) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { dialog = FundDialog.Deposit }, modifier = Modifier.weight(1f)) { Text("Versa") }
                    OutlinedButton(onClick = { dialog = FundDialog.Borrow }, modifier = Modifier.weight(1f)) { Text("Preleva") }
                }
                TextButton(onClick = { dialog = FundDialog.AlignFund }, contentPadding = PaddingValues(0.dp)) { Text("Allinea saldo del Fondo") }
            }
        }

        val open = d.internal.filter { it.status != InternalLoanStatus.SETTLED }.sortedBy { it.loan.openedOn }
        val settled = d.internal.filter { it.status == InternalLoanStatus.SETTLED }.sortedByDescending { it.loan.closedOn ?: it.loan.openedOn }
        item { SectionTitle("Prestiti a te stesso") }
        if (open.isEmpty()) {
            item { SectionCard { Text("Nessun prestito dal Fondo da reintegrare ✓", color = AppTheme.colors.saving) } }
        }
        open.forEach { loan ->
            item(key = "il${loan.loan.id}") {
                InternalLoanCard(
                    loan,
                    d.today,
                    onRepay = { dialog = FundDialog.Repay(loan.loan.id, loan.remaining.cents, loan.loan.reason) },
                    onEdit = { dialog = FundDialog.EditLoan(loan.loan.id, loan.loan.reason, loan.loan.targetDate) },
                )
            }
        }
        if (settled.isNotEmpty()) {
            item {
                TextButton(onClick = { showSettled = !showSettled }) {
                    Text(if (showSettled) "Nascondi i saldati" else "Mostra i saldati (${settled.size})")
                }
            }
            if (showSettled) {
                settled.forEach { loan -> item(key = "ils${loan.loan.id}") { InternalLoanCard(loan, d.today, null, null) } }
            }
        }

        item { SectionTitle("Finanziamenti esterni") }
        if (d.loans.isEmpty()) {
            item { SectionCard { Muted("Nessun finanziamento attivo.") } }
        }
        d.loans.forEach { view -> item(key = "el${view.loan.id}") { LoanCard(view) { nav.go(LoanDetailRoute(view.loan.id)) } } }
        item {
            OutlinedButton(onClick = { nav.go(LoanFormRoute()) }, modifier = Modifier.fillMaxWidth()) { Text("Aggiungi finanziamento") }
        }
        item {
            SectionCard {
                NavRow("Stipendio e piano extra debiti", "3 scenari: Aggressivo, Equilibrato, Minimo", "💶") { nav.go(SalaryRoute()) }
                NavRow("Scadenze e abbonamenti", null, "🗓️") { nav.go(ScheduledListRoute) }
            }
        }
    }

    when (val current = dialog) {
        null -> {}
        FundDialog.Deposit -> AmountDialog(
            title = "Versa nel Fondo Risparmio",
            message = "Sposta soldi dal saldo disponibile al Fondo.",
            confirmLabel = "Versa",
            noteLabel = "Nota (facoltativa)",
            onDismiss = { dialog = null },
        ) { amount, note -> actions.run(done = "Versati ${Fmt.money(amount)} nel Fondo") { ledger.depositToSavings(amount, note) } }
        FundDialog.Borrow -> BorrowDialog(onDismiss = { dialog = null }) { amount, reason, target, definitive ->
            if (definitive) {
                actions.run(done = "Prelevati ${Fmt.money(amount)} dal Fondo") { ledger.withdrawFromSavings(amount, reason) }
            } else {
                actions.run(done = "Prestito dal Fondo registrato: da reintegrare ${Fmt.money(amount)}") {
                    ledger.borrowFromSavings(amount, reason, targetDate = target)
                }
            }
        }
        FundDialog.AlignFund -> AmountDialog(
            title = "Allinea il saldo del Fondo",
            message = "Scrivi quanto c'è davvero nel Fondo: la differenza diventa una rettifica.",
            confirmLabel = "Allinea",
            initial = data?.savings,
            allowZero = true,
            onDismiss = { dialog = null },
        ) { amount, _ -> actions.run(done = "Saldo del Fondo allineato") { ledger.alignBalance(Pot.SAVINGS, amount) } }
        is FundDialog.Repay -> AmountDialog(
            title = "Reintegra al Fondo",
            message = "Restano ${Fmt.money(current.remaining)}" + if (current.reason.isNotBlank()) " per \"${current.reason}\"." else ".",
            confirmLabel = "Reintegra",
            initial = Money(current.remaining),
            noteLabel = "Nota (facoltativa)",
            onDismiss = { dialog = null },
        ) { amount, note -> actions.run(done = "Reintegrati ${Fmt.money(amount)}") { ledger.repayInternalLoan(current.loanId, amount, note) } }
        is FundDialog.EditLoan -> EditInternalLoanDialog(current, onDismiss = { dialog = null }) { reason, target ->
            actions.run(done = "Prestito aggiornato") { internalLoans.updateDetails(current.loanId, reason, target) }
        }
    }
}

@Composable
private fun InternalLoanCard(loan: InternalLoanWithRepayments, today: LocalDate, onRepay: (() -> Unit)?, onEdit: (() -> Unit)?) {
    val (label, color) = when (loan.status) {
        InternalLoanStatus.OPEN -> "Aperto" to AppTheme.colors.debt
        InternalLoanStatus.PARTIALLY_REPAID -> "Parzialmente rientrato" to AppTheme.colors.warning
        InternalLoanStatus.SETTLED -> "Saldato" to AppTheme.colors.saving
    }
    SectionCard(accent = color) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(loan.loan.reason.ifBlank { "Prestito dal Fondo" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Tag(label, color)
        }
        Muted("Preso il ${Fmt.date(loan.loan.openedOn)}" + (loan.loan.closedOn?.let { " · saldato il ${Fmt.date(it)}" } ?: ""))
        Spacer(Modifier.height(6.dp))
        Progress(if (loan.principal.isPositive) loan.repaid.cents.toFloat() / loan.principal.cents else 0f, AppTheme.colors.saving)
        Spacer(Modifier.height(4.dp))
        LabelValue("Importo preso", Fmt.money(loan.principal))
        LabelValue("Già rientrato", Fmt.money(loan.repaid), valueColor = AppTheme.colors.saving)
        if (loan.remaining.isPositive) LabelValue("Da reintegrare", Fmt.money(loan.remaining), valueColor = AppTheme.colors.debt, emphasize = true)
        loan.loan.targetDate?.let { target ->
            val late = target < today && loan.remaining.isPositive
            LabelValue("Rientro previsto entro", Fmt.date(target), valueColor = if (late) AppTheme.colors.debt else androidx.compose.ui.graphics.Color.Unspecified)
        }
        if (onRepay != null || onEdit != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                onRepay?.let { Button(onClick = it) { Text("Reintegra") } }
                onEdit?.let { TextButton(onClick = it) { Text("Modifica") } }
            }
        }
    }
}

@Composable
private fun LoanCard(view: LoanView, onClick: () -> Unit) {
    val s = view.summary
    val loan = view.loan
    SectionCard(onClick = onClick, accent = AppTheme.colors.debt) {
        Text(loan.name, style = MaterialTheme.typography.titleMedium)
        if (loan.lender.isNotBlank()) Muted(loan.lender)
        Spacer(Modifier.height(6.dp))
        Progress(s.paidInstallments.toFloat() / loan.totalInstallments, AppTheme.colors.saving)
        Muted("${s.paidInstallments} di ${loan.totalInstallments} rate pagate · rata ${Fmt.money(loan.installmentCents)}")
        Spacer(Modifier.height(4.dp))
        LabelValue("Capitale residuo", Fmt.money(s.residualPrincipal), valueColor = AppTheme.colors.debt, emphasize = true)
        LabelValue("Costo residuo totale", Fmt.money(s.residualTotalCost))
        s.nextDueDate?.let { LabelValue("Prossima rata", Fmt.date(it)) }
        s.estimatedPayoffDate?.let { LabelValue("Estinzione stimata", Fmt.date(it)) }
    }
}

@Composable
private fun BorrowDialog(onDismiss: () -> Unit, onConfirm: (Money, String, LocalDate?, Boolean) -> Unit) {
    var amount by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var definitive by rememberSaveable { mutableStateOf(false) }
    val parsed = parseAmount(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Preleva dal Fondo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (definitive) "Il prelievo esce dal Fondo e non va restituito."
                    else "Diventa un prestito a te stesso: resta in evidenza finché non lo reintegri.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                AmountField(amount, { amount = it }, "Importo")
                TextInput(reason, { reason = it }, "Motivo (es. gomme auto, imprevisto)")
                if (!definitive) DateField("Rientro previsto entro (facoltativo)", target, { target = it }, allowClear = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = definitive, onCheckedChange = { definitive = it })
                    Text("Prelievo definitivo, da non reintegrare", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed.isPositive,
                onClick = { parsed?.let { onConfirm(it, reason.trim(), target, definitive) }; onDismiss() },
            ) { Text("Preleva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun EditInternalLoanDialog(edit: FundDialog.EditLoan, onDismiss: () -> Unit, onConfirm: (String, LocalDate?) -> Unit) {
    var reason by rememberSaveable { mutableStateOf(edit.reason) }
    var target by rememberSaveable { mutableStateOf(edit.target) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifica prestito dal Fondo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(reason, { reason = it }, "Motivo")
                DateField("Rientro previsto entro", target, { target = it }, allowClear = true)
                Divider()
                Muted("L'importo si corregge dal movimento del prelievo, in Movimenti.")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(reason.trim(), target); onDismiss() }) { Text("Salva") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** I dialoghi aperti sopravvivono alla rotazione. */
private val FundDialogSaver = androidx.compose.runtime.saveable.Saver<FundDialog?, String>(
    save = { d ->
        when (d) {
            null -> ""
            FundDialog.Deposit -> "deposit"
            FundDialog.Borrow -> "borrow"
            FundDialog.AlignFund -> "align"
            is FundDialog.Repay -> "repay|${d.loanId}|${d.remaining}|${d.reason}"
            is FundDialog.EditLoan -> "edit|${d.loanId}|${d.target ?: ""}|${d.reason}"
        }
    },
    restore = { text ->
        val parts = text.split("|", limit = 4)
        when (parts[0]) {
            "deposit" -> FundDialog.Deposit
            "borrow" -> FundDialog.Borrow
            "align" -> FundDialog.AlignFund
            "repay" -> FundDialog.Repay(parts[1].toLong(), parts[2].toLong(), parts.getOrElse(3) { "" })
            "edit" -> FundDialog.EditLoan(parts[1].toLong(), parts.getOrElse(3) { "" }, parts[2].takeIf { it.isNotEmpty() }?.let(LocalDate::parse))
            else -> null
        }
    },
)
