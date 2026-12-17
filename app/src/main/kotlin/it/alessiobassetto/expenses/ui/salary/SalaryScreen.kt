package it.alessiobassetto.expenses.ui.salary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.db.entity.SalaryMonthEntity
import it.alessiobassetto.expenses.data.repository.SalaryEntry
import it.alessiobassetto.expenses.domain.DebtPlanProposal
import it.alessiobassetto.expenses.engine.model.AllocationScenario
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.salary.AllocationPlan
import it.alessiobassetto.expenses.engine.salary.SalaryCascade
import it.alessiobassetto.expenses.engine.salary.Sustainability
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.AmountField
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.DatePickerDialogFor
import it.alessiobassetto.expenses.ui.common.Divider
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.parseAmount
import it.alessiobassetto.expenses.ui.common.paymentInstant
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.movements.MonthSelector
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate
import java.time.YearMonth

private data class SalaryState(
    val month: YearMonth,
    val today: LocalDate,
    val payday: LocalDate,
    val standardPayday: LocalDate,
    val entries: List<MovementEntity>,
    val standardFixed: Money,
    val fixedForMonth: Money,
    val fixedTransferred: Money?,
    val monthRow: SalaryMonthEntity?,
    val plan: DebtPlanProposal?,
) {
    val recorded: Boolean get() = entries.any { it.incomeType == IncomeType.SALARY }
}

private val EXTRA_TYPES = listOf(IncomeType.OVERTIME, IncomeType.THIRTEENTH, IncomeType.FOURTEENTH, IncomeType.BONUS, IncomeType.REFUND, IncomeType.OTHER)

private val AmountsSaver = listSaver<SnapshotStateMap<IncomeType, String>, String>(
    save = { map -> map.flatMap { listOf(it.key.name, it.value) } },
    restore = { list -> mutableStateMapOf(*list.chunked(2).map { IncomeType.valueOf(it[0]) to it[1] }.toTypedArray()) },
)

private enum class SalaryDialog { STANDARD_FIXED, MONTH_FIXED, PAYDAY, EXTRA }

/** Stipendio del mese: inserimento con cascata, avviso di sostenibilità, quota fissa e piano extra recupero debiti. */
@Composable
fun SalaryScreen(monthArg: String?) {
    val nav = LocalNav.current
    val actions = rememberActions()
    var monthText by rememberSaveable { mutableStateOf(monthArg) }
    var nominal by rememberSaveable { mutableStateOf("") }
    val extras = rememberSaveable(saver = AmountsSaver) { mutableStateMapOf() }
    var confirmedUnsustainable by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<SalaryDialog?>(null) }

    val state by rememberLive(monthText) {
        val today = today()
        val paydays = calendar.paydays()
        val month = monthText?.let(YearMonth::parse) ?: paydays.periodContaining(today).month
        val entries = salary.salaryEntries(month)
        val recorded = entries.any { it.incomeType == IncomeType.SALARY }
        SalaryState(
            month = month,
            today = today,
            payday = paydays.payday(month),
            standardPayday = calendar.calendar().lastWorkingDay(month),
            entries = entries,
            standardFixed = salary.standardFixedSavings(),
            fixedForMonth = salary.fixedSavingsFor(month),
            fixedTransferred = salary.fixedSavingsMovement(month)?.let { Money(it.amountCents) },
            monthRow = salary.get(month),
            plan = if (recorded) overview.debtPlan(month) else null,
        )
    }
    val s = state
    val newEntries = buildList {
        parseAmount(nominal)?.takeIf { it.isPositive }?.let { add(SalaryEntry(it, IncomeType.SALARY)) }
        EXTRA_TYPES.forEach { t -> extras[t]?.let(::parseAmount)?.takeIf { it.isPositive }?.let { add(SalaryEntry(it, t)) } }
    }
    val preview by rememberLive(s?.month, newEntries) { s?.let { overview.salaryCascade(it.month, newEntries) } ?: Unit }

    SubScreen(title = "Stipendio e quota fissa", onBack = nav::back) { padding ->
        ScreenList(padding) {
            if (s == null) {
                item { Loading() }
                return@ScreenList
            }
            item {
                MonthSelector(s.month, onChange = { m ->
                    m?.let { monthText = it.toString() }
                    nominal = ""; extras.clear(); confirmedUnsustainable = false
                }, allowAll = false)
            }
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Muted("Giorno di paga (ultimo giorno lavorativo)")
                            Text("${Fmt.dayName(s.payday.dayOfWeek)} ${Fmt.date(s.payday)}", style = MaterialTheme.typography.titleMedium)
                            if (s.payday != s.standardPayday) Muted("Corretto a mano (sarebbe il ${Fmt.date(s.standardPayday)})")
                        }
                        TextButton(onClick = { dialog = SalaryDialog.PAYDAY }) { Text("Correggi") }
                    }
                    if (s.payday != s.standardPayday) {
                        TextButton(onClick = { actions.run(done = "Giorno di paga ripristinato") { salary.setPaydayOverride(s.month, null) } }) {
                            Text("Ripristina il giorno calcolato")
                        }
                    }
                }
            }
            item { FixedSavingsCard(s, onEditStandard = { dialog = SalaryDialog.STANDARD_FIXED }, onEditMonth = { dialog = SalaryDialog.MONTH_FIXED }, onReset = {
                actions.run(done = "Quota standard ripristinata") { salary.setFixedSavingsOverride(s.month, null) }
            }) }

            if (!s.recorded) {
                item { SectionTitle("Inserisci lo stipendio di ${Fmt.month(s.month)}") }
                item { AmountField(nominal, { nominal = it }, "Stipendio nominale (netto in busta)") }
                item {
                    Text("Voci extra (facoltative)", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EXTRA_TYPES.forEach { t ->
                            FilterChip(
                                selected = extras.containsKey(t),
                                onClick = { if (extras.containsKey(t)) extras.remove(t) else extras[t] = "" },
                                label = { Text(Fmt.incomeType(t)) },
                            )
                        }
                    }
                }
                EXTRA_TYPES.filter { extras.containsKey(it) }.forEach { t ->
                    item(key = "x$t") { AmountField(extras[t].orEmpty(), { extras[t] = it }, Fmt.incomeType(t)) }
                }
                val cascade = preview as? SalaryCascade
                if (cascade != null && newEntries.any { it.type == IncomeType.SALARY }) {
                    item { CascadeCard(cascade, preview = true) }
                    val sustainability = cascade.sustainability
                    if (sustainability is Sustainability.Unsustainable) {
                        item {
                            SectionCard(title = "Attenzione: non è sostenibile", accent = AppTheme.colors.debt) {
                                Text(
                                    "Quota fissa e impegni del periodo superano lo stipendio di ${Fmt.money(sustainability.shortfall)}. " +
                                        "La quota massima che ci sta è ${Fmt.money(sustainability.maxSustainableSavings)}.",
                                    color = AppTheme.colors.debt,
                                )
                                Spacer(Modifier.height(8.dp))
                                if (sustainability.maxSustainableSavings.isPositive) {
                                    OutlinedButton(onClick = {
                                        actions.run(done = "Quota di ${Fmt.month(s.month)} ridotta") { salary.setFixedSavingsOverride(s.month, sustainability.maxSustainableSavings) }
                                    }, modifier = Modifier.fillMaxWidth()) { Text("Riduci la quota a ${Fmt.money(sustainability.maxSustainableSavings)}") }
                                }
                                OutlinedButton(onClick = {
                                    actions.run(done = "Quota di ${Fmt.month(s.month)} sospesa") { salary.setFixedSavingsOverride(s.month, Money.ZERO) }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Sospendi la quota questo mese") }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = confirmedUnsustainable, onCheckedChange = { confirmedUnsustainable = it })
                                    Text("Ho capito, confermo comunque", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    item {
                        val ok = sustainability is Sustainability.Sustainable || confirmedUnsustainable
                        Button(
                            enabled = ok,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            onClick = {
                                val entries = newEntries
                                actions.run(
                                    done = "Stipendio registrato" + if (cascade.fixedSavings.isPositive) ": ${Fmt.money(cascade.fixedSavings)} nel Fondo" else "",
                                    onSuccess = { nominal = ""; extras.clear(); confirmedUnsustainable = false },
                                ) {
                                    // Inserito in ritardo: vale dal giorno di paga, così quota e saldo cadono nel periodo giusto.
                                    salary.recordSalary(s.month, entries, paymentInstant(minOf(s.payday, s.today)))
                                }
                            },
                        ) { Text("Salva stipendio") }
                    }
                }
            } else {
                item {
                    SectionCard(title = "Stipendio di ${Fmt.month(s.month)} registrato ✓", accent = AppTheme.colors.saving) {
                        s.entries.forEach { e ->
                            LabelValue(
                                Fmt.incomeType(e.incomeType ?: IncomeType.OTHER) + " · " + Fmt.date(e.localDate),
                                Fmt.money(e.amountCents),
                            )
                        }
                        TextButton(onClick = { dialog = SalaryDialog.EXTRA }) { Text("Aggiungi un extra (13ª, bonus, straordinari...)") }
                    }
                }
                s.plan?.let { plan ->
                    item { CascadeCard(plan.cascade, preview = false) }
                    item { SectionTitle("Piano extra recupero debiti") }
                    item { PlanIntro(plan) }
                    if (plan.plans.none { it.extra.isPositive }) {
                        item { Muted("Per questo mese non resta un extra da destinare: i tre scenari si attivano quando lo stipendio supera spese e impegni previsti.") }
                    }
                    plan.plans.filter { it.extra.isPositive }.forEach { p ->
                        item(key = "plan${p.scenario}") {
                            PlanCard(p, plan, chosen = s.monthRow?.plannedScenario == p.scenario) {
                                actions.run(done = "Piano \"${scenarioName(p.scenario)}\" salvato") {
                                    salary.savePlan(s.month, p.scenario, p.internalRepay, p.externalExtra, p.extraSavings)
                                }
                            }
                        }
                    }
                    item { Muted("Il piano è un promemoria: reintegri e versamenti extra li registri da Debiti & Fondo quando li fai davvero.") }
                }
            }
        }
    }

    val current = s ?: return
    when (dialog) {
        null -> {}
        SalaryDialog.STANDARD_FIXED -> AmountDialog(
            title = "Uscita fissa di risparmio",
            message = "Quanto mettere da parte ogni mese. Viene scalato dallo stipendio appena lo inserisci e va nel Fondo Risparmio.",
            confirmLabel = "Salva",
            initial = current.standardFixed,
            allowZero = true,
            onDismiss = { dialog = null },
        ) { amount, _ -> actions.run(done = "Quota fissa: ${Fmt.money(amount)} al mese") { salary.setStandardFixedSavings(amount) } }
        SalaryDialog.MONTH_FIXED -> AmountDialog(
            title = "Quota di ${Fmt.month(current.month)}",
            message = "Solo per questo mese. Con 0 la quota è sospesa." +
                if (current.fixedTransferred != null) " La quota già accantonata viene corretta." else "",
            confirmLabel = "Salva",
            initial = current.fixedForMonth,
            allowZero = true,
            onDismiss = { dialog = null },
        ) { amount, _ -> actions.run(done = "Quota del mese aggiornata") { salary.setFixedSavingsOverride(current.month, amount) } }
        SalaryDialog.PAYDAY -> DatePickerDialogFor(current.payday, onDismiss = { dialog = null }) { day ->
            dialog = null
            actions.run(done = "Giorno di paga: ${Fmt.date(day)}") { salary.setPaydayOverride(current.month, day) }
        }
        SalaryDialog.EXTRA -> ExtraDialog(onDismiss = { dialog = null }) { type, amount ->
            actions.run(done = "${Fmt.incomeType(type)} registrato") { salary.recordSalary(current.month, listOf(SalaryEntry(amount, type))) }
        }
    }
}

@Composable
private fun FixedSavingsCard(s: SalaryState, onEditStandard: () -> Unit, onEditMonth: () -> Unit, onReset: () -> Unit) {
    val override = s.monthRow?.fixedSavingsOverrideCents
    SectionCard(title = "Uscita fissa di risparmio") {
        LabelValue("Quota standard", if (s.standardFixed.isPositive) "${Fmt.money(s.standardFixed)} al mese" else "non impostata")
        LabelValue(
            "Quota di ${Fmt.month(s.month)}",
            when {
                override == 0L -> "sospesa"
                else -> Fmt.money(s.fixedForMonth)
            },
            valueColor = if (override != null) AppTheme.colors.warning else Color.Unspecified,
            emphasize = true,
        )
        s.fixedTransferred?.let { Muted("Già accantonata nel Fondo: ${Fmt.money(it)}") }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onEditStandard) { Text("Modifica standard") }
            TextButton(onClick = onEditMonth) { Text("Rettifica il mese") }
            if (override != null) TextButton(onClick = onReset) { Text("Ripristina") }
        }
    }
}

@Composable
private fun CascadeCard(c: SalaryCascade, preview: Boolean) {
    SectionCard(title = if (preview) "Prima di salvare: la cascata" else "Riepilogo a cascata", accent = MaterialTheme.colorScheme.primary) {
        LabelValue("Stipendio nominale", Fmt.money(c.nominal))
        if (c.extras.isPositive) LabelValue("+ Extra", Fmt.money(c.extras))
        LabelValue("− Uscita fissa di risparmio → Fondo", Fmt.money(c.fixedSavings), valueColor = AppTheme.colors.saving)
        Divider()
        LabelValue("= Netto dopo risparmio fisso", Fmt.money(c.netAfterSavings), emphasize = true)
        LabelValue("− Impegni fino al ${Fmt.date(c.period.endInclusive)}", Fmt.money(c.commitments), valueColor = AppTheme.colors.warning)
        Muted("Abbonamenti, rate e scadenze del periodo di stipendio")
        Divider()
        val color = if (c.livingBudget.isNegative) AppTheme.colors.debt else AppTheme.colors.saving
        Text("= Disponibile reale per vivere", style = MaterialTheme.typography.bodyMedium)
        Text(Fmt.money(c.livingBudget), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = color)
        Text("${Fmt.money(c.perDay)} al giorno · ${Fmt.money(c.perWeek)} a settimana (${Fmt.days(c.period.days.toLong())})", color = color)
    }
}

@Composable
private fun PlanIntro(plan: DebtPlanProposal) {
    SectionCard {
        if (plan.debts.isDebtFree) {
            Text("Nessun debito da recuperare: gli extra vanno tutti in risparmio aggiuntivo.", color = AppTheme.colors.saving)
        } else {
            LabelValue("Debiti da recuperare", Fmt.money(plan.debts.total), valueColor = AppTheme.colors.debt)
        }
        if (plan.periodsAnalyzed == 0) {
            Muted("Serve almeno un periodo di stipendio completo per stimare la spesa variabile: fino ad allora il piano non propone extra.")
        } else {
            LabelValue("Spesa variabile media prevista", Fmt.money(plan.expectedVariableSpending))
            Muted("Media degli ultimi ${plan.periodsAnalyzed} periodi di stipendio")
        }
    }
}

fun scenarioName(s: AllocationScenario): String = when (s) {
    AllocationScenario.AGGRESSIVE -> "Aggressivo"
    AllocationScenario.BALANCED -> "Equilibrato"
    AllocationScenario.MINIMUM -> "Minimo sostenibile"
}

@Composable
private fun PlanCard(p: AllocationPlan, plan: DebtPlanProposal, chosen: Boolean, onChoose: () -> Unit) {
    SectionCard(accent = if (chosen) AppTheme.colors.saving else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(scenarioName(p.scenario), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (chosen) Tag("Scelto", AppTheme.colors.saving)
        }
        LabelValue("Extra da destinare", Fmt.money(p.extra), emphasize = true)
        LabelValue("Reintegro al Fondo", Fmt.money(p.internalRepay))
        LabelValue("Extra sui finanziamenti", Fmt.money(p.externalExtra))
        LabelValue("Risparmio aggiuntivo", Fmt.money(p.extraSavings), valueColor = AppTheme.colors.saving)
        val months = p.monthsToDebtFree
        Text(
            when {
                plan.debts.isDebtFree -> "Nessun debito"
                months == null -> "Con questo ritmo i debiti non si azzerano"
                else -> "Debiti a zero in ${Fmt.duration(months)} di stipendi"
            },
            color = if (months != null || plan.debts.isDebtFree) AppTheme.colors.saving else AppTheme.colors.warning,
            fontWeight = FontWeight.Medium,
        )
        if (!chosen) TextButton(onClick = onChoose) { Text("Scegli questo piano") }
    }
}

@Composable
private fun ExtraDialog(onDismiss: () -> Unit, onConfirm: (IncomeType, Money) -> Unit) {
    var type by rememberSaveable { mutableStateOf(IncomeType.THIRTEENTH) }
    var amount by rememberSaveable { mutableStateOf("") }
    val parsed = parseAmount(amount)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aggiungi un extra") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChips(EXTRA_TYPES, type, Fmt::incomeType, { type = it })
                AmountField(amount, { amount = it }, "Importo")
                Muted("La quota fissa del mese non viene scalata una seconda volta.")
            }
        },
        confirmButton = {
            TextButton(enabled = parsed?.isPositive == true, onClick = { parsed?.let { onConfirm(type, it) }; onDismiss() }) { Text("Registra") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
