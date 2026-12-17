package it.alessiobassetto.expenses.ui.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.domain.yearlyCost
import it.alessiobassetto.expenses.engine.alerts.MonthForecast
import it.alessiobassetto.expenses.engine.model.ScheduleStatus
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.schedule.Annualized
import it.alessiobassetto.expenses.engine.schedule.Occurrences
import it.alessiobassetto.expenses.engine.text.Countdown
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.EmptyState
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.ScheduledFormRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate

private data class Line(val item: ScheduledPaymentEntity, val next: LocalDate?, val yearly: Money?)

private data class ListData(
    val rows: List<Line>,
    val categories: Map<Long, CategoryEntity>,
    val forecast: List<MonthForecast>,
    val today: LocalDate,
)

/** Abbonamenti e scadenze personalizzate: ogni addebito futuro in un posto solo. */
@Composable
fun ScheduledListScreen() {
    val nav = LocalNav.current
    val data by rememberLive {
        val today = today()
        val sources = overview.alertSources(today).scheduled.associateBy { it.id }
        val rows = database.scheduledPaymentDao().getAll().map { item ->
            val source = sources[item.id]
            val next = source?.let { Occurrences.open(it.rule, it.resolved, today.plusYears(3)).firstOrNull()?.effectiveDate }
            Line(item, next, item.yearlyCost())
        }
        ListData(rows, categories.getAll().associateBy { it.id }, overview.forecast(today), today)
    }
    var addMenu by remember { mutableStateOf(false) }

    SubScreen(
        title = "Scadenze e abbonamenti",
        onBack = nav::back,
        floating = {
            Box {
                ExtendedFloatingActionButton(
                    onClick = { addMenu = true },
                    icon = { AppIcon(R.drawable.ic_add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
                    text = { Text("Aggiungi") },
                )
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(text = { Text("🔁  Abbonamento") }, onClick = { addMenu = false; nav.go(ScheduledFormRoute(null, ScheduledKind.SUBSCRIPTION)) })
                    DropdownMenuItem(
                        text = { Text("🗓️  Scadenza (bollo, assicurazione, regalo...)") },
                        onClick = { addMenu = false; nav.go(ScheduledFormRoute(null, ScheduledKind.PLANNED)) },
                    )
                }
            }
        },
    ) { padding ->
        ScreenList(padding) {
            val d = data
            if (d == null) {
                item { Loading() }
                return@ScreenList
            }
            val subs = d.rows.filter { it.item.kind == ScheduledKind.SUBSCRIPTION }
            val planned = d.rows.filter { it.item.kind == ScheduledKind.PLANNED }
            val activeSubs = subs.filter { it.item.status == ScheduleStatus.ACTIVE }
            val yearly = activeSubs.mapNotNull { it.yearly }.fold(Money.ZERO) { a, b -> a + b }
            val toCancel = activeSubs.filter { it.item.markedToCancel }.mapNotNull { it.yearly }.fold(Money.ZERO) { a, b -> a + b }

            item {
                SectionCard(title = "Abbonamenti attivi") {
                    LabelValue("Al mese", Fmt.money(Annualized.monthly(yearly)), emphasize = true)
                    LabelValue("All'anno", Fmt.money(yearly))
                    if (toCancel.isPositive) {
                        LabelValue("Tagliando quelli \"da disdire\" liberi", "${Fmt.money(toCancel)}/anno", valueColor = AppTheme.colors.saving, emphasize = true)
                    }
                }
            }
            item {
                SectionCard(title = "Uscite programmate previste") {
                    d.forecast.forEach { f -> LabelValue(Fmt.monthTitle(f.month), Fmt.money(f.total)) }
                }
            }

            item { SectionTitle("Abbonamenti (${subs.size})") }
            if (subs.isEmpty()) item { EmptyState("Nessun abbonamento. Aggiungi telefono, streaming, palestra...") }
            subs.sortedWith(compareBy({ it.item.status != ScheduleStatus.ACTIVE }, { it.next ?: LocalDate.MAX })).forEach { r ->
                item(key = r.item.id) { ScheduledRow(r, d.categories[r.item.categoryId], d.today) { nav.go(ScheduledFormRoute(r.item.id, r.item.kind)) } }
            }
            item { SectionTitle("Scadenze personalizzate (${planned.size})") }
            if (planned.isEmpty()) item { EmptyState("Nessuna scadenza. Aggiungi bollo, assicurazione, affitto, regali...") }
            planned.sortedWith(compareBy({ it.item.status != ScheduleStatus.ACTIVE || it.next == null }, { it.next ?: LocalDate.MAX })).forEach { r ->
                item(key = r.item.id) { ScheduledRow(r, d.categories[r.item.categoryId], d.today) { nav.go(ScheduledFormRoute(r.item.id, r.item.kind)) } }
            }
        }
    }
}

@Composable
private fun ScheduledRow(row: Line, category: CategoryEntity?, today: LocalDate, onClick: () -> Unit) {
    val s = row.item
    val inactive = s.status != ScheduleStatus.ACTIVE
    SectionCard(onClick = onClick, accent = if (s.markedToCancel) AppTheme.colors.debt else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(CategoryIcons.emoji(category), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (inactive) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Muted(Fmt.period(s.periodUnit, s.periodCount) + (row.yearly?.let { " · ${Fmt.money(it)}/anno" } ?: ""))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                    when (s.status) {
                        ScheduleStatus.PAUSED -> Tag("In pausa", AppTheme.colors.muted)
                        ScheduleStatus.ENDED -> Tag("Terminato", AppTheme.colors.muted)
                        ScheduleStatus.ACTIVE -> row.next?.let { next ->
                            val days = Countdown.days(today, next)
                            Tag(
                                Countdown.label(days) + " · " + Fmt.date(next),
                                if (days <= 0) AppTheme.colors.debt else if (days <= 3) AppTheme.colors.strongWarning else AppTheme.colors.muted,
                            )
                        } ?: Tag("Nessuna data futura", AppTheme.colors.muted)
                    }
                    if (s.markedToCancel) Tag("Da disdire", AppTheme.colors.debt)
                    if (s.isEstimate) Tag("Stima", AppTheme.colors.warning)
                    if (s.postingMode == it.alessiobassetto.expenses.engine.model.PostingMode.AUTO_POST) Tag("Automatico", AppTheme.colors.saving)
                }
            }
            Text(Fmt.money(s.amountCents), fontWeight = FontWeight.SemiBold)
        }
    }
}
