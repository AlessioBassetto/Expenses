package it.alessiobassetto.expenses.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import it.alessiobassetto.expenses.AppContainer
import it.alessiobassetto.expenses.ExpensesApp
import it.alessiobassetto.expenses.data.prefs.DeviceSettings
import it.alessiobassetto.expenses.data.prefs.ThemeMode
import it.alessiobassetto.expenses.engine.alerts.Commitment
import it.alessiobassetto.expenses.engine.alerts.CoverageStatus
import it.alessiobassetto.expenses.engine.budget.Health
import it.alessiobassetto.expenses.engine.budget.HomeSnapshot
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.text.Countdown
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.nav.DeepLinks
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import androidx.glance.color.ColorProvider as DayNight

internal val Context.appContainer: AppContainer get() = (applicationContext as ExpensesApp).container

/** Cosa mostra il widget. [snapshot] è null se il database non risponde: il widget resta comunque utilizzabile. */
internal data class WidgetState(val snapshot: HomeSnapshot?, val hidden: Boolean, val theme: ThemeMode)

internal object WidgetData {

    suspend fun load(container: AppContainer, settings: DeviceSettings? = null): WidgetState {
        val s = settings ?: container.prefs.current()
        val snapshot = runCatching { container.overview.home() }.getOrNull()
        return WidgetState(snapshot, s.widgetAmountsHidden, s.themeMode)
    }

    /** Si aggiorna da solo a ogni modifica dei dati o delle impostazioni finché il widget è in primo piano. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun flow(container: AppContainer): Flow<WidgetState> =
        combine(container.dataChanges, container.prefs.settings) { _, s -> s }.mapLatest { load(container, it) }
}

/** Palette del widget: segue il tema scelto nell'app (scuro di default). */
private class Palette(private val theme: ThemeMode) {
    private fun pick(light: Long, dark: Long): ColorProvider = when (theme) {
        ThemeMode.DARK -> ColorProvider(Color(dark))
        ThemeMode.LIGHT -> ColorProvider(Color(light))
        ThemeMode.SYSTEM -> DayNight(day = Color(light), night = Color(dark))
    }

    val background = pick(0xFFFFFFFF, 0xFF141A1F)
    val surface = pick(0xFFF0F2F4, 0xFF222A31)
    val text = pick(0xFF161B1F, 0xFFE8EAEC)
    val muted = pick(0xFF5B656E, 0xFF9AA4AD)
    val saving = pick(0xFF1B7F2A, 0xFF5BD16A)
    val warning = pick(0xFF9A6A00, 0xFFFFCA28)
    val strongWarning = pick(0xFFC25100, 0xFFFF9100)
    val debt = pick(0xFFC62828, 0xFFFF5F57)
    val primary = pick(0xFF1B7F2A, 0xFF66D17A)
    val onPrimary = pick(0xFFFFFFFF, 0xFF00330F)

    fun health(h: Health) = when (h) {
        Health.GREEN -> saving
        Health.AMBER -> warning
        Health.RED -> debt
    }
}

private val HIDDEN = "•••" + ItalianFormat.NBSP + "€"

private fun amount(m: Money, hidden: Boolean) = if (hidden) HIDDEN else Fmt.money(m)

/** Contenuto comune: [extended] aggiunge soldi prenotati, Fondo, debiti e più scadenze (4×3). */
@Composable
internal fun WidgetBody(state: WidgetState, extended: Boolean) {
    val context = LocalContext.current
    val p = Palette(state.theme)
    val size = LocalSize.current
    val openDashboard = actionStartActivity(DeepLinks.main(context, DeepLinks.DASHBOARD))
    val quickAdd = actionStartActivity(DeepLinks.quickAdd(context))

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(p.background)
            .cornerRadius(20.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        val snap = state.snapshot
        if (snap == null) {
            Text("Expenses", style = TextStyle(color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Text("Tocca per aprire", style = TextStyle(color = p.muted, fontSize = 13.sp), modifier = GlanceModifier.clickable(openDashboard))
            Spacer(GlanceModifier.defaultWeight())
            AddButton(p, quickAdd)
            return@Column
        }
        val b = snap.budget

        Row(modifier = GlanceModifier.fillMaxWidth().clickable(openDashboard), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text("Disponibile reale", style = TextStyle(color = p.muted, fontSize = 12.sp))
                Text(
                    amount(b.realRemaining, state.hidden),
                    style = TextStyle(color = if (state.hidden) p.text else p.health(b.health), fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Text(
                    (if (state.hidden) HIDDEN else Fmt.money(b.dailySpendable)) + " al giorno · " + Fmt.days(b.daysLeft.toLong()) + " allo stipendio",
                    style = TextStyle(color = p.muted, fontSize = 12.sp),
                    maxLines = 1,
                )
            }
            if (snap.alertCount > 0) {
                Box(
                    modifier = GlanceModifier
                        .background(p.debt)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .clickable(actionStartActivity(DeepLinks.main(context, DeepLinks.ALERTS))),
                ) {
                    Text("🔔 ${snap.alertCount}", style = TextStyle(color = p.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold))
                }
            }
        }

        if (extended) {
            Spacer(GlanceModifier.height(6.dp))
            val c = snap.coverage
            val coverageColor = when (c.status) {
                CoverageStatus.OK -> p.muted
                CoverageStatus.SHORT_WITHIN_30_DAYS -> p.warning
                CoverageStatus.SHORT_WITHIN_7_DAYS -> p.debt
            }
            Text(
                "Già prenotati: ${amount(c.booked7, state.hidden)} in 7 gg · ${amount(c.booked30, state.hidden)} in 30 gg",
                style = TextStyle(color = coverageColor, fontSize = 12.sp),
                maxLines = 1,
            )
            Text(
                "Fondo ${amount(snap.savingsBalance, state.hidden)} · Debiti ${amount(snap.totalDebt, state.hidden)}",
                style = TextStyle(color = p.muted, fontSize = 12.sp),
                maxLines = 1,
            )
        }

        Spacer(GlanceModifier.height(6.dp))
        val rows = when {
            !extended -> 1
            size.height >= 220.dp -> 4
            else -> 3
        }
        val upcoming = snap.upcoming.take(rows)
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.Bottom) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (upcoming.isEmpty()) {
                    Text("Nessuna scadenza in vista ✓", style = TextStyle(color = p.saving, fontSize = 12.sp), maxLines = 1)
                }
                upcoming.forEach { item -> Deadline(item, snap, state.hidden, p, context) }
            }
            Spacer(GlanceModifier.width(8.dp))
            AddButton(p, quickAdd)
        }
    }
}

@Composable
private fun Deadline(item: Commitment, snap: HomeSnapshot, hidden: Boolean, p: Palette, context: Context) {
    val days = Countdown.days(snap.today, item.effectiveDate)
    val color = when {
        days <= 0 -> p.debt
        days <= 3 -> p.strongWarning
        else -> p.text
    }
    val action = actionStartActivity(
        DeepLinks.main(context, DeepLinks.ALERTS, alert = DeepLinks.alertKey(item.kind, item.sourceId, item.dueDate)),
    )
    Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp).clickable(action), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${Countdown.label(days)} · ${item.title}",
            style = TextStyle(color = color, fontSize = 12.sp, fontWeight = if (days <= 3) FontWeight.Medium else FontWeight.Normal),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        Text(
            (if (item.isEstimate && !hidden) "~" else "") + amount(item.amount, hidden),
            style = TextStyle(color = color, fontSize = 12.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun AddButton(p: Palette, action: Action) {
    Box(
        modifier = GlanceModifier
            .background(p.primary)
            .cornerRadius(16.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Text("+ Spesa", style = TextStyle(color = p.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold))
    }
}
