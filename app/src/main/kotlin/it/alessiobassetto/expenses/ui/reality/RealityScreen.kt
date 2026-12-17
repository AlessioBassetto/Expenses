package it.alessiobassetto.expenses.ui.reality

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.domain.RealityReport
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.reality.RealityText
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.Progress
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.movements.MonthSelector
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.MistakeWallRoute
import it.alessiobassetto.expenses.ui.nav.SalaryRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import it.alessiobassetto.expenses.ui.theme.toneColor
import java.time.YearMonth

private data class RealityData(val report: RealityReport, val mistakesCount: Int, val mistakesTotal: Money, val hasSpending: Boolean)

private val WINDOWS = listOf(30L, 90L, 180L, 365L)

@Composable
fun RealityScreen(padding: PaddingValues) {
    val nav = LocalNav.current
    var windowDays by rememberSaveable { mutableLongStateOf(90L) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthText)
    val data by rememberLive(windowDays, month) {
        val report = reality.report(windowDays = windowDays, month = month)
        val wall = reality.mistakeWall(
            it.alessiobassetto.expenses.engine.reality.MistakeFilter(from = month.atDay(1), to = month.atEndOfMonth()),
        )
        RealityData(report, wall.count, wall.total, database.movementDao().firstExpenseDate() != null)
    }

    ScreenList(padding) {
        val d = data
        if (d == null) {
            item { Loading() }
            return@ScreenList
        }
        val r = d.report
        if (!d.hasSpending) {
            item {
                SectionCard(title = "Ancora niente da giudicare") {
                    Text("Registra qualche spesa (anche da 0,01 €) e qui vedrai, senza filtri, dove vanno davvero i tuoi soldi.")
                }
            }
        }

        // Verdetto del mese
        item { MonthSelector(month, onChange = { it?.let { m -> monthText = m.toString() } }, allowAll = false) }
        item {
            val color = toneColor(r.verdict.tone)
            SectionCard(title = "Verdetto di ${Fmt.month(r.month)}", accent = color) {
                r.verdict.lines.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                }
                LabelValue("Risparmiato davvero (Fondo, netto)", Fmt.money(r.verdict.actualSaving), valueColor = color, emphasize = true)
                r.verdict.requiredSaving?.let { LabelValue("Servirebbe per l'obiettivo", Fmt.money(it)) }
                r.verdict.plannedDebtRepayment?.let { LabelValue("Rientro debiti pianificato", Fmt.money(it)) }
                LabelValue("Rientro debiti fatto", Fmt.money(r.verdict.actualDebtRepayment))
            }
        }
        item {
            SectionCard(title = "Giorni di stipendio bruciati", accent = AppTheme.colors.debt) {
                val burned = r.salaryDays
                if (burned == null) {
                    Text("Inserisci lo stipendio del mese per sapere quanti giorni di lavoro ti costano errori e abbonamenti inutili.")
                    OutlinedButton(onClick = { nav.go(SalaryRoute()) }) { Text("Inserisci stipendio") }
                } else {
                    Text(RealityText.salaryDays(burned), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    LabelValue("Una giornata di stipendio vale", Fmt.money(burned.dailyWage))
                    LabelValue("Spese evitabili del mese", Fmt.money(burned.avoidable), valueColor = AppTheme.colors.debt)
                    LabelValue("Abbonamenti da disdire (quota del mese)", Fmt.money(burned.uselessSubscriptions), valueColor = AppTheme.colors.debt)
                }
            }
        }
        item {
            SectionCard(title = "Muro degli Errori", onClick = { nav.go(MistakeWallRoute) }, accent = AppTheme.colors.debt) {
                Text(
                    if (d.mistakesCount == 0) "Nessun errore registrato a ${Fmt.month(month)} 👏"
                    else "${Fmt.count(d.mistakesCount, "errore", "errori")} a ${Fmt.month(month)}: ${Fmt.money(d.mistakesTotal)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (d.mistakesCount == 0) AppTheme.colors.saving else AppTheme.colors.debt,
                )
                Muted("Tocca per vedere tutte le spese evitabili con le loro note")
            }
        }

        // Analisi sul periodo scelto
        item {
            Column {
                Text("Periodo analizzato", style = MaterialTheme.typography.titleSmall)
                ChoiceChips(WINDOWS, windowDays, { "$it giorni" }, { windowDays = it })
                Muted("Dal ${Fmt.date(r.window.from)} al ${Fmt.date(r.window.to)} (${Fmt.days(r.window.days)})")
            }
        }
        item {
            SectionCard(title = "Dove butti davvero i soldi") {
                if (r.ranking.isEmpty()) Muted("Nessuna spesa nel periodo.")
                r.ranking.forEachIndexed { i, rank ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(24.dp))
                        Text("${CategoryIcons.emoji(rank.key?.iconKey ?: "")} ${rank.name}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(Fmt.money(rank.total), fontWeight = FontWeight.SemiBold)
                    }
                    Progress(rank.shareBps / 10_000f, if (i == 0) AppTheme.colors.debt else MaterialTheme.colorScheme.primary)
                    Muted(
                        "${Fmt.percent(rank.shareBps)} del totale · ${Fmt.count(rank.count, "spesa", "spese")}" +
                            if (rank.avoidable.isPositive) " · ${Fmt.money(rank.avoidable)} evitabili" else "",
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        if (r.reasons.isNotEmpty()) {
            item {
                SectionCard(title = "Motivi ricorrenti (dalle note)") {
                    r.reasons.forEach { reason ->
                        LabelValue(
                            "\"${reason.label}\" × ${reason.count}" + if (reason.avoidableCount > 0) " (${Fmt.count(reason.avoidableCount, "evitabile", "evitabili")})" else "",
                            Fmt.money(reason.total),
                            valueColor = if (reason.avoidable.isPositive) AppTheme.colors.debt else androidx.compose.ui.graphics.Color.Unspecified,
                        )
                    }
                }
            }
        }
        item {
            SectionCard(title = "Micro-spese: quanto costano in un anno") {
                RealityText.microSummary(r.micro)?.let {
                    Text(it, style = MaterialTheme.typography.titleSmall, color = AppTheme.colors.debt)
                    Spacer(Modifier.height(6.dp))
                }
                if (r.micro.items.isEmpty()) {
                    Muted("Nessuna piccola spesa ripetuta (sotto ${Fmt.money(r.micro.threshold)}) nel periodo.")
                }
                r.micro.items.forEach { m ->
                    Text("• " + RealityText.micro(m), style = MaterialTheme.typography.bodyLarge)
                    Muted("${m.count} volte, ${Fmt.money(m.total)} in ${Fmt.days(r.micro.windowDays)} · ${Fmt.money(m.perMonth)} al mese")
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
        item {
            SectionCard(title = "Leve di risparmio concrete", accent = AppTheme.colors.saving) {
                if (r.levers.levers.isEmpty()) {
                    Muted("Per ora nessuna leva evidente: niente abbonamenti da disdire, errori o uscite fuori casa nel periodo.")
                }
                r.levers.levers.forEach { lever ->
                    Text("• " + RealityText.lever(lever), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                }
                if (r.levers.levers.size > 1) {
                    LabelValue("Tutte insieme", "${Fmt.money(r.levers.totalYearly)} l'anno", valueColor = AppTheme.colors.saving, emphasize = true)
                    r.levers.combinedMonthsEarlier?.let { Muted("Debiti azzerati ${Fmt.months(it)} prima") }
                }
                r.levers.baseDebtFreeMonths?.let {
                    if (it > 0) Muted("Al ritmo attuale i debiti si azzerano in ${Fmt.duration(it)} di stipendi.")
                }
            }
        }
    }
}
