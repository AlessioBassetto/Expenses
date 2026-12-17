package it.alessiobassetto.expenses.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.SavingsGoalEntity
import it.alessiobassetto.expenses.engine.goal.GoalPlan
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.ChoiceChips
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
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate

private data class GoalData(
    val goal: SavingsGoalEntity?,
    val plan: GoalPlan?,
    val nonEssentialThisMonth: Money,
    val fixedMonthly: Money,
    val today: LocalDate,
)

/** Tetto / obiettivo di risparmio: quota fissa già inclusa, avanzamento al netto dei prestiti interni. */
@Composable
fun GoalScreen() {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive {
        val today = today()
        val essential = categories.getAll().associate { it.id to it.isEssential }
        val spent = database.movementDao().spendingBetween(today.withDayOfMonth(1), today)
            .filter { essential[it.categoryId] == false }
            .sumOf { it.amountCents }
        GoalData(savingsGoals.getActive(), overview.goalPlan(today), Money(spent), salary.standardFixedSavings(), today)
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmArchive by rememberSaveable { mutableStateOf(false) }

    SubScreen(
        title = "Obiettivo di risparmio",
        onBack = { if (editing && data?.goal != null) editing = false else nav.back() },
        actions = {
            if (data?.goal != null && !editing) {
                IconButton(onClick = { editing = true }) { AppIcon(R.drawable.ic_edit, "Modifica", tint = MaterialTheme.colorScheme.onSurface) }
            }
        },
    ) { padding ->
        ScreenList(padding) {
            val d = data
            if (d == null) {
                item { Loading() }
                return@ScreenList
            }
            if (d.goal == null || editing) {
                item {
                    GoalForm(d.goal, d.today, onCancel = if (d.goal != null) ({ editing = false }) else null) { goal ->
                        actions.run(done = "Obiettivo salvato", onSuccess = { editing = false }) {
                            if (goal.id == 0L) savingsGoals.setActiveGoal(goal) else savingsGoals.update(goal)
                        }
                    }
                }
                return@ScreenList
            }
            val goal = d.goal
            val plan = d.plan
            if (plan != null) {
                item { ProgressCard(goal, plan) }
                item { PaceCard(goal, plan, d.fixedMonthly) { nav.go(SalaryRoute()) } }
            }
            goal.nonEssentialMonthlyCapCents?.let { cap ->
                item {
                    val over = d.nonEssentialThisMonth.cents > cap
                    val color = when {
                        over -> AppTheme.colors.debt
                        d.nonEssentialThisMonth.cents * 10 >= cap * 8 -> AppTheme.colors.warning
                        else -> AppTheme.colors.saving
                    }
                    SectionCard(title = "Tetto spese non essenziali del mese", accent = color) {
                        Progress(if (cap > 0) d.nonEssentialThisMonth.cents.toFloat() / cap else 1f, color)
                        Spacer(Modifier.height(4.dp))
                        Text("${Fmt.money(d.nonEssentialThisMonth)} su ${Fmt.money(cap)}", color = color, fontWeight = FontWeight.SemiBold)
                        Muted(
                            if (over) "Sforato di ${Fmt.money(d.nonEssentialThisMonth.cents - cap)}"
                            else "Restano ${Fmt.money(cap - d.nonEssentialThisMonth.cents)} per svago, uscite, imprevisti e abbonamenti",
                        )
                    }
                }
            }
            item {
                OutlinedButton(onClick = { confirmArchive = true }, modifier = Modifier.fillMaxWidth()) { Text("Chiudi questo obiettivo") }
            }
        }
    }

    val goal = data?.goal
    if (confirmArchive && goal != null) {
        ConfirmDialog(
            title = "Chiudere l'obiettivo?",
            text = "\"${goal.name}\" resta nello storico ma non viene più seguito. Il Fondo non cambia.",
            confirmLabel = "Chiudi",
            onConfirm = { actions.run(done = "Obiettivo chiuso") { savingsGoals.update(goal.copy(isActive = false)) } },
            onDismiss = { confirmArchive = false },
        )
    }
}

@Composable
private fun ProgressCard(goal: SavingsGoalEntity, plan: GoalPlan) {
    val color = if (plan.reached) AppTheme.colors.saving else MaterialTheme.colorScheme.primary
    SectionCard(title = goal.name, accent = color) {
        Text(Fmt.money(plan.saved), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = color)
        Muted("su ${Fmt.money(plan.target)} · ${Fmt.percent(plan.progressBps)}")
        Spacer(Modifier.height(6.dp))
        Progress(plan.progressBps / 10_000f, color)
        if (plan.toRestore.isPositive) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Avanzamento reale, al netto dei ${Fmt.money(plan.toRestore)} che ti devi ancora: reintegrandoli saresti al ${Fmt.percent(plan.progressIfRestoredBps)}.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppTheme.colors.warning,
            )
        }
        Spacer(Modifier.height(6.dp))
        if (plan.reached) {
            Text("Obiettivo raggiunto 🎉", color = AppTheme.colors.saving, fontWeight = FontWeight.Bold)
        } else {
            LabelValue("Mancano", Fmt.money(plan.remaining), emphasize = true)
        }
        goal.targetDate?.let { LabelValue("Scadenza", Fmt.date(it), valueColor = if (plan.isPastDue) AppTheme.colors.debt else Color.Unspecified) }
    }
}

@Composable
private fun PaceCard(goal: SavingsGoalEntity, plan: GoalPlan, fixedMonthly: Money, onSalary: () -> Unit) {
    if (plan.reached) return
    SectionCard(title = "Basta la quota fissa?") {
        if (!fixedMonthly.isPositive) {
            Text("Non hai una quota fissa di risparmio: imposta quanto mettere da parte a ogni stipendio.", color = AppTheme.colors.warning)
            OutlinedButton(onClick = onSalary) { Text("Imposta la quota fissa") }
        } else {
            LabelValue("Quota fissa", "${Fmt.money(fixedMonthly)} al mese")
        }
        when (plan.fixedIsEnough) {
            true -> {
                Text("Sì: con la sola quota fissa arrivi a ${Fmt.money(plan.projectedWithFixed ?: plan.target)} entro la scadenza ✓", color = AppTheme.colors.saving)
            }
            false -> {
                Text(
                    "No: alla scadenza arrivi a ${Fmt.money(plan.projectedWithFixed ?: Money.ZERO)}, mancano ${Fmt.money(plan.shortfall)}.",
                    color = AppTheme.colors.debt,
                )
                Spacer(Modifier.height(4.dp))
                Text("Ti servono in più:", style = MaterialTheme.typography.titleSmall)
                LabelValue("al mese", Fmt.money(plan.extraPerMonth), valueColor = AppTheme.colors.warning, emphasize = true)
                LabelValue("alla settimana", Fmt.money(plan.extraPerWeek), valueColor = AppTheme.colors.warning)
                LabelValue("al giorno", Fmt.money(plan.extraPerDay), valueColor = AppTheme.colors.warning)
                plan.remainingQuotas?.let { Muted("Quote fisse che arriveranno entro la scadenza: $it") }
            }
            null -> Muted("Senza scadenza: ecco quando ci arrivi al ritmo della quota fissa.")
        }
        plan.monthsWithFixed?.let { months ->
            Spacer(Modifier.height(4.dp))
            LabelValue(
                "Con la sola quota fissa",
                Fmt.duration(months) + (plan.estimatedDateWithFixed?.let { " (${Fmt.date(it)})" } ?: ""),
            )
        }
        if (goal.targetDate != null && plan.isPastDue) Text("La scadenza è passata: aggiorna la data o l'importo.", color = AppTheme.colors.debt)
    }
}

private enum class Horizon(val label: String, val months: Long?) { NONE("Nessuna", null), M6("6 mesi", 6), M12("12 mesi", 12), M18("18 mesi", 18), M24("24 mesi", 24), CUSTOM("Data", null) }

@Composable
private fun GoalForm(existing: SavingsGoalEntity?, today: LocalDate, onCancel: (() -> Unit)?, onSave: (SavingsGoalEntity) -> Unit) {
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "Fondo di sicurezza") }
    var target by rememberSaveable { mutableStateOf(Fmt.moneyInput(existing?.targetCents?.let(::Money))) }
    var horizon by rememberSaveable { mutableStateOf(if (existing?.targetDate != null) Horizon.CUSTOM else Horizon.NONE) }
    var date by rememberSaveable { mutableStateOf(existing?.targetDate) }
    var cap by rememberSaveable { mutableStateOf(Fmt.moneyInput(existing?.nonEssentialMonthlyCapCents?.let(::Money))) }

    SectionCard(title = if (existing == null) "Fissa un obiettivo" else "Modifica obiettivo") {
        androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput(name, { name = it }, "Nome")
            AmountField(target, { target = it }, "Quanto vuoi avere nel Fondo")
            Text("Entro quando (facoltativo)", style = MaterialTheme.typography.bodyMedium)
            ChoiceChips(Horizon.entries, horizon, { it.label }, { h ->
                horizon = h
                h.months?.let { date = today.plusMonths(it) }
                if (h == Horizon.NONE) date = null
            })
            if (horizon != Horizon.NONE) DateField("Scadenza", date, { date = it })
            AmountField(cap, { cap = it }, "Tetto mensile spese non essenziali (facoltativo)", allowZero = true)
            Muted("La quota fissa mensile è già nel calcolo: non va contata due volte.")
            val parsed = parseAmount(target)
            val capValue = if (cap.isBlank()) null else parseAmount(cap)
            val valid = name.isNotBlank() && parsed?.isPositive == true && (horizon == Horizon.NONE || (date != null && date!! > today)) &&
                (cap.isBlank() || (capValue != null && !capValue.isNegative))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onCancel?.let { OutlinedButton(onClick = it) { Text("Annulla") } }
                Button(enabled = valid, onClick = {
                    val amount = parsed ?: return@Button
                    val base = existing ?: SavingsGoalEntity(name = "", targetCents = 1, startDate = today)
                    onSave(
                        base.copy(
                            name = name.trim(),
                            targetCents = amount.cents,
                            targetDate = if (horizon == Horizon.NONE) null else date,
                            nonEssentialMonthlyCapCents = capValue?.cents,
                        ),
                    )
                }) { Text("Salva") }
            }
        }
    }
}
