package it.alessiobassetto.expenses.ui.reality

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.reality.MistakeFilter
import it.alessiobassetto.expenses.engine.reality.MistakeWall
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.ChoiceChips
import it.alessiobassetto.expenses.ui.common.EmptyState
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.LabelValue
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.MovementEditRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDate

private enum class Period(val label: String) { MONTH("Questo mese"), THREE_MONTHS("3 mesi"), YEAR("12 mesi"), ALL("Sempre") }

private data class WallData(val wall: MistakeWall, val categories: List<CategoryEntity>, val today: LocalDate)

/** Tutte le spese evitabili, con la nota originale ben in vista. */
@Composable
fun MistakeWallScreen() {
    val nav = LocalNav.current
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }

    val data by rememberLive(period, categoryId, query) {
        val today = today()
        val from = when (period) {
            Period.MONTH -> today.withDayOfMonth(1)
            Period.THREE_MONTHS -> today.minusMonths(3).plusDays(1)
            Period.YEAR -> today.minusYears(1).plusDays(1)
            Period.ALL -> null
        }
        WallData(
            reality.mistakeWall(MistakeFilter(categoryId = categoryId, query = query.trim(), from = from, to = today)),
            categories.getAll().filter { !it.isArchived }.sortedBy { it.sortOrder },
            today,
        )
    }

    SubScreen(title = "Muro degli Errori", onBack = nav::back) { padding ->
        ScreenList(padding) {
            item { ChoiceChips(Period.entries, period, { it.label }, { period = it }) }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cerca nelle note (es. snack, delivery)") },
                    leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { AppIcon(R.drawable.ic_close, "Cancella") } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val d = data
            if (d == null) {
                item { Loading() }
                return@ScreenList
            }
            item {
                ChoiceChips(
                    d.categories,
                    d.categories.firstOrNull { it.id == categoryId },
                    { "${CategoryIcons.emoji(it)} ${it.name.substringBefore(" & ")}" },
                    { categoryId = it.id },
                    allowDeselect = true,
                    onDeselect = { categoryId = null },
                )
            }
            item {
                SectionCard(accent = AppTheme.colors.debt) {
                    Text(
                        Fmt.money(d.wall.total),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (d.wall.total.isPositive) AppTheme.colors.debt else AppTheme.colors.saving,
                    )
                    Muted(Fmt.count(d.wall.count, "spesa evitabile", "spese evitabili"))
                    if (d.wall.byCategory.isNotEmpty()) Spacer(Modifier.height(6.dp))
                    d.wall.byCategory.take(4).forEach { rank ->
                        LabelValue("${CategoryIcons.emoji(rank.key?.iconKey ?: "")} ${rank.name} (${rank.count})", Fmt.money(rank.total))
                    }
                }
            }
            if (d.wall.items.isEmpty()) {
                item { EmptyState("Nessun errore qui. Continua così 💪") }
            }
            items(d.wall.items, key = { it.id }) { e ->
                SectionCard(onClick = { nav.go(MovementEditRoute(e.id, MovementKind.EXPENSE)) }) {
                    Text(
                        e.note.ifBlank { "(nessuna nota)" },
                        style = MaterialTheme.typography.titleMedium,
                        fontStyle = if (e.note.isBlank()) FontStyle.Italic else FontStyle.Normal,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Muted("${Fmt.relativeDay(e.date, d.today)} · ${CategoryIcons.emoji(d.categories.firstOrNull { it.id == e.categoryId })} ${e.categoryName}", Modifier.weight(1f))
                        Text("−" + Fmt.money(e.amount), color = AppTheme.colors.debt, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
