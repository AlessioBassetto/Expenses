package it.alessiobassetto.expenses.widget

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent

/** Base comune: i dati si caricano prima del primo disegno, poi si seguono le modifiche. */
abstract class ExpensesWidget(private val extended: Boolean) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.appContainer
        val initial = WidgetData.load(container)
        provideContent {
            val state by remember { WidgetData.flow(container) }.collectAsState(initial)
            WidgetBody(state, extended)
        }
    }
}

/** Widget compatto 4×2: disponibile reale, al giorno, prossima scadenza, + Spesa. */
class CompactWidget : ExpensesWidget(extended = false)

/** Widget esteso 4×3: in più soldi prenotati, Fondo, debiti e le prossime scadenze. */
class ExtendedWidget : ExpensesWidget(extended = true)

class CompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CompactWidget()
}

class ExtendedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ExtendedWidget()
}
