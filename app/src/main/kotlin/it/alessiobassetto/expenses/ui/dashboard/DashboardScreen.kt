package it.alessiobassetto.expenses.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.engine.alerts.Alert
import it.alessiobassetto.expenses.engine.alerts.AlertKind
import it.alessiobassetto.expenses.engine.alerts.CoverageStatus
import it.alessiobassetto.expenses.engine.budget.HomeSnapshot
import it.alessiobassetto.expenses.engine.goal.GoalPlan
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.text.Countdown
import it.alessiobassetto.expenses.ui.common.AmountDialog
import it.alessiobassetto.expenses.ui.common.Dot
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.MoneyText
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.NavRow
import it.alessiobassetto.expenses.ui.common.Progress
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.AlertsRoute
import it.alessiobassetto.expenses.ui.nav.DebtsRoute
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import it.alessiobassetto.expenses.ui.nav.GoalRoute
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.MistakeWallRoute
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.nav.ScheduledListRoute
import it.alessiobassetto.expenses.ui.nav.Tab
import it.alessiobassetto.expenses.ui.theme.AppTheme
import it.alessiobassetto.expenses.ui.theme.healthColor
import it.alessiobassetto.expenses.ui.theme.urgencyColor
import java.time.YearMonth

private data class DashboardData(
    val home: HomeSnapshot,
    val alerts: List<Alert>,
    val goal: GoalPlan?,
    val goalName: String?,
    val fixedPlanned: Money,
    val fixedDone: Boolean,
)

@Composable
fun DashboardScreen(padding: PaddingValues) {
    val nav = LocalNav.current
    val actions = rememberActions()
    val data by rememberLive {
        val today = today()
        val month = YearMonth.from(today)
        DashboardData(
            home = overview.home(today),
            alerts = overview.alerts(today),
            goal = overview.goalPlan(today),
            goalName = savingsGoals.getActive()?.name,
            fixedPlanned = salary.fixedSavingsFor(month),
            fixedDone = salary.fixedSavingsMovement(month) != null,
        )
    }
    var aligning by remember { mutableStateOf(false) }

    ScreenList(padding) {
        val d = data
        if (d == null) {
            item { Loading() }
            return@ScreenList
        }
        val home = d.home
        val salaryAlert = d.alerts.firstOrNull { it.kind == AlertKind.SALARY }
        if (salaryAlert != null) {
            item { SalaryBanner(salaryAlert) }
        }
        item { AlertsCard(d.alerts.filter { it.kind != AlertKind.SALARY }, home) }
        item { BudgetCard(home, onAlign = { aligning = true }) }
        item { CoverageCard(home) }
        item {
            SectionCard(title = "Questo mese (${Fmt.month(YearMonth.from(home.today))})") {
                LabelValue("Speso", Fmt.money(home.spentThisMonth), emphasize = true)
                Row(
                    Modifier.fillMaxWidth().clickable { nav.go(MistakeWallRoute) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Errori (spese evitabili)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    MoneyText(
                        home.mistakesThisMonth,
                        color = if (home.mistakesThisMonth.isPositive) AppTheme.colors.debt else AppTheme.colors.saving,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("  ›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            SectionCard(title = "Fondo Risparmio", onClick = { nav.tab(Tab.DEBTS) }) {
                LabelValue("Saldo del Fondo", Fmt.money(home.savingsBalance), valueColor = AppTheme.colors.saving, emphasize = true)
                if (home.internalDebt.isPositive) {
                    LabelValue("Prestiti a te stesso da reintegrare", Fmt.money(home.internalDebt), valueColor = AppTheme.colors.warning)
                    LabelValue("Fondo dopo i reintegri", Fmt.money(home.savingsBalance + home.internalDebt))
                }
                LabelValue(
                    "Quota fissa del mese",
                    when {
                        d.fixedDone -> "${Fmt.money(home.fixedSavingsThisMonth)} ✓"
                        d.fixedPlanned.isPositive -> "${Fmt.money(d.fixedPlanned)} (allo stipendio)"
                        else -> "non impostata"
                    },
                )
            }
        }
        item {
            SectionCard(title = "Debito totale residuo", onClick = { nav.go(DebtsRoute) }) {
                val total = home.totalDebt
                Text(
                    if (total.isPositive) Fmt.money(total) else "Nessun debito 🎉",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (total.isPositive) AppTheme.colors.debt else AppTheme.colors.saving,
                )
                if (total.isPositive) {
                    Spacer(Modifier.height(4.dp))
                    LabelValue("Finanziamenti esterni (capitale)", Fmt.money(home.externalDebt))
                    LabelValue("Verso il Fondo Risparmio", Fmt.money(home.internalDebt))
                }
            }
        }
        item { GoalCard(d.goal, d.goalName) }
        item {
            SectionCard {
                NavRow("Stipendio e quota fissa", "Cascata, sostenibilità e piano debiti", "💶") { nav.go(SalaryRoute()) }
                NavRow("Scadenze e abbonamenti", "Ogni addebito futuro in un posto solo", "🗓️") { nav.go(ScheduledListRoute) }
                NavRow("Obiettivo di risparmio", null, "🎯") { nav.go(GoalRoute) }
            }
        }
    }

    if (aligning && data != null) {
        AmountDialog(
            title = "Allinea il saldo disponibile",
            message = "Scrivi quanto hai davvero adesso (conto + contanti, Fondo escluso). L'app registra la differenza come rettifica.",
            confirmLabel = "Allinea",
            initial = data!!.home.budget.available.takeIf { !it.isNegative },
            allowZero = true,
            onDismiss = { aligning = false },
        ) { amount, _ ->
            actions.run(done = "Saldo allineato") { ledger.alignBalance(Pot.AVAILABLE, amount) }
        }
    }
}

@Composable
private fun SalaryBanner(alert: Alert) {
    val nav = LocalNav.current
    val month = YearMonth.of((alert.sourceId / 100).toInt(), (alert.sourceId % 100).toInt())
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (alert.daysUntil == 0L) "💶 Oggi è giorno di paga" else "💶 Stipendio da inserire",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "Inserisci lo stipendio di ${Fmt.month(month)}: la quota fissa va subito nel Fondo e vedi quanto ti resta per vivere.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { nav.go(SalaryRoute(month.toString())) }) { Text("Inserisci stipendio") }
        }
    }
}

@Composable
private fun AlertsCard(alerts: List<Alert>, home: HomeSnapshot) {
    val nav = LocalNav.current
    val worst = alerts.minByOrNull { it.urgency }
    SectionCard(
        title = "Pagamenti in arrivo e scaduti",
        accent = worst?.let { urgencyColor(it.urgency) },
        onClick = { nav.go(AlertsRoute()) },
    ) {
        if (alerts.isEmpty()) {
            Text("Nessuna scadenza entro il preavviso ✓", color = AppTheme.colors.saving, style = MaterialTheme.typography.bodyLarge)
        } else {
            alerts.take(4).forEach { alert ->
                AlertRow(alert, home) {
                    nav.go(AlertsRoute(DeepLinks.alertKey(alert.kind, alert.sourceId, alert.dueDate)))
                }
            }
            if (alerts.size > 4) Muted("e altri ${alerts.size - 4}…")
            TextButton(onClick = { nav.go(AlertsRoute()) }, contentPadding = PaddingValues(0.dp)) {
                Text("Apri il Centro Avvisi (${alerts.size})")
            }
        }
    }
}

@Composable
fun AlertRow(alert: Alert, home: HomeSnapshot?, onClick: () -> Unit) {
    val color = urgencyColor(alert.urgency)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(color)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(alert.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                Countdown.label(alert.daysUntil).replaceFirstChar { it.uppercase() } + " · " + Fmt.date(alert.effectiveDate),
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
        }
        alert.amount?.let {
            Text(
                (if (alert.isEstimate) "~" else "") + Fmt.money(it),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun BudgetCard(home: HomeSnapshot, onAlign: () -> Unit) {
    val b = home.budget
    val color = healthColor(b.health)
    SectionCard(title = "Disponibile reale fino allo stipendio", accent = color) {
        Text(
            Fmt.money(b.realRemaining),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(
            "${Fmt.money(b.dailySpendable)} al giorno · ${Fmt.days(b.daysLeft.toLong())} allo stipendio",
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
        Spacer(Modifier.height(8.dp))
        LabelValue("Saldo disponibile ora", Fmt.money(b.available))
        LabelValue("Impegni da pagare entro il ${Fmt.date(b.period.endInclusive)}", if (b.committed.isPositive) "−" + Fmt.money(b.committed) else Fmt.money(b.committed))
        Muted("Periodo di stipendio: ${Fmt.date(b.period.start)} – ${Fmt.date(b.period.endInclusive)}")
        TextButton(onClick = onAlign, contentPadding = PaddingValues(0.dp)) { Text("Allinea saldo") }
    }
}

@Composable
private fun CoverageCard(home: HomeSnapshot) {
    val c = home.coverage
    val color = when (c.status) {
        CoverageStatus.OK -> AppTheme.colors.saving
        CoverageStatus.SHORT_WITHIN_30_DAYS -> AppTheme.colors.warning
        CoverageStatus.SHORT_WITHIN_7_DAYS -> AppTheme.colors.debt
    }
    SectionCard(title = "Soldi già prenotati", accent = color) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Muted("Prossimi 7 giorni")
                MoneyText(c.booked7, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f)) {
                Muted("Prossimi 30 giorni")
                MoneyText(c.booked30, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when (c.status) {
                CoverageStatus.OK -> "Coperti dal saldo attuale ✓"
                CoverageStatus.SHORT_WITHIN_7_DAYS -> "Il saldo non basta per i prossimi 7 giorni: mancano ${Fmt.money(c.shortfall7)}"
                CoverageStatus.SHORT_WITHIN_30_DAYS -> "Il saldo non basta per i prossimi 30 giorni: mancano ${Fmt.money(c.shortfall30)}"
            },
            color = color,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun GoalCard(plan: GoalPlan?, name: String?) {
    val nav = LocalNav.current
    SectionCard(title = "Obiettivo di risparmio", onClick = { nav.go(GoalRoute) }) {
        if (plan == null) {
            Text("Nessun obiettivo impostato. Toccami per fissarne uno.", style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        Text(name ?: "Obiettivo", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Progress(plan.progressBps / 10_000f, if (plan.reached) AppTheme.colors.saving else MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(
            "${Fmt.money(plan.saved)} di ${Fmt.money(plan.target)} (${Fmt.percent(plan.progressBps)})",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (plan.toRestore.isPositive) {
            Muted("Già al netto dei ${Fmt.money(plan.toRestore)} presi in prestito: reintegrandoli saresti al ${Fmt.percent(plan.progressIfRestoredBps)}")
        }
        when {
            plan.reached -> Text("Obiettivo raggiunto 🎉", color = AppTheme.colors.saving)
            plan.fixedIsEnough == true -> Text("La sola quota fissa basta ✓", color = AppTheme.colors.saving)
            plan.fixedIsEnough == false -> Text(
                "Servono ${Fmt.money(plan.extraPerMonth)} in più al mese",
                color = AppTheme.colors.warning,
            )
            else -> {}
        }
    }
}
