package it.alessiobassetto.expenses.ui.movements

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.data.db.entity.MovementEntity
import it.alessiobassetto.expenses.data.repository.MovementFilter
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.AvoidableTag
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.EmptyState
import it.alessiobassetto.expenses.ui.common.Fmt
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.nav.MovementEditRoute
import it.alessiobassetto.expenses.ui.theme.AppTheme
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

private data class MovementsData(val items: List<MovementEntity>, val categories: Map<Long, CategoryEntity>, val today: java.time.LocalDate)

private enum class KindFilter(val label: String, val kind: MovementKind?) {
    ALL("Tutti", null),
    EXPENSES("Spese", MovementKind.EXPENSE),
    INCOME("Entrate", MovementKind.INCOME),
    FUND("Fondo", MovementKind.TRANSFER),
    ADJUST("Rettifiche", MovementKind.ADJUSTMENT),
}

@Composable
fun MovementsScreen(padding: PaddingValues) {
    val nav = LocalNav.current
    var monthText by rememberSaveable { mutableStateOf<String?>(YearMonth.now().toString()) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var kindFilter by rememberSaveable { mutableStateOf(KindFilter.ALL) }
    var avoidableOnly by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val month = monthText?.let(YearMonth::parse)
    val filter = MovementFilter(
        from = month?.atDay(1),
        to = month?.atEndOfMonth(),
        kind = if (avoidableOnly) MovementKind.EXPENSE else kindFilter.kind,
        categoryId = categoryId,
        avoidableOnly = avoidableOnly,
        noteQuery = query.trim().takeIf { it.isNotEmpty() },
    )
    val data by rememberLive(filter) {
        MovementsData(ledger.search(filter), categories.getAll().associateBy { it.id }, today())
    }

    Box(Modifier.fillMaxSize()) {
        ScreenList(padding) {
            item {
                MonthSelector(month, onChange = { monthText = it?.toString() })
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cerca nelle note") },
                    leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { AppIcon(R.drawable.ic_close, "Cancella ricerca") }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = avoidableOnly,
                        onClick = { avoidableOnly = !avoidableOnly },
                        label = { Text("Solo evitabili") },
                    )
                    CategoryFilterChip(data?.categories?.values?.filter { !it.isArchived }?.sortedBy { it.sortOrder }.orEmpty(), categoryId) {
                        categoryId = it
                    }
                    KindFilter.entries.forEach { k ->
                        FilterChip(
                            selected = kindFilter == k && !avoidableOnly,
                            onClick = { kindFilter = k; avoidableOnly = false },
                            label = { Text(k.label) },
                        )
                    }
                }
            }
            val d = data
            if (d == null) {
                item { Loading() }
                return@ScreenList
            }
            item { Totals(d.items) }
            if (d.items.isEmpty()) {
                item { EmptyState("Nessun movimento con questi filtri") }
            }
            d.items.groupBy { it.localDate }.toSortedMap(compareByDescending { it }).forEach { (date, list) ->
                item(key = "h$date") {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Fmt.relativeDay(date, d.today), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        val spent = list.filter { it.kind == MovementKind.EXPENSE }.sumOf { it.amountCents }
                        if (spent > 0) Muted("Speso ${Fmt.money(spent)}")
                    }
                }
                items(list, key = { it.id }) { m ->
                    MovementRow(m, d.categories[m.categoryId]) { nav.go(MovementEditRoute(m.id, m.kind)) }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { nav.go(MovementEditRoute(null, MovementKind.EXPENSE)) },
            icon = { AppIcon(R.drawable.ic_add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
            text = { Text("Movimento") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        )
    }
}

@Composable
fun MonthSelector(month: YearMonth?, onChange: (YearMonth?) -> Unit, allowAll: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange((month ?: YearMonth.now()).minusMonths(1)) }) { AppIcon(R.drawable.ic_chevron_left, "Mese precedente") }
        Text(
            month?.let(Fmt::monthTitle) ?: "Tutti i mesi",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        IconButton(onClick = { onChange((month ?: YearMonth.now()).plusMonths(1)) }) { AppIcon(R.drawable.ic_chevron_right, "Mese successivo") }
        if (allowAll) {
            FilterChip(selected = month == null, onClick = { onChange(if (month == null) YearMonth.now() else null) }, label = { Text("Tutti") })
        }
    }
}

@Composable
private fun CategoryFilterChip(categories: List<CategoryEntity>, selected: Long?, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = categories.firstOrNull { it.id == selected }
    Box {
        FilterChip(
            selected = current != null,
            onClick = { open = true },
            label = { Text(current?.let { "${CategoryIcons.emoji(it)} ${it.name}" } ?: "Categoria") },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Tutte le categorie") }, onClick = { onSelect(null); open = false })
            categories.forEach { c ->
                DropdownMenuItem(text = { Text("${CategoryIcons.emoji(c)}  ${c.name}") }, onClick = { onSelect(c.id); open = false })
            }
        }
    }
}

@Composable
private fun Totals(items: List<MovementEntity>) {
    val expenses = items.filter { it.kind == MovementKind.EXPENSE }.sumOf { it.amountCents }
    val income = items.filter { it.kind == MovementKind.INCOME }.sumOf { it.amountCents }
    val avoidable = items.filter { it.kind == MovementKind.EXPENSE && it.isAvoidable }.sumOf { it.amountCents }
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Muted("Uscite")
                Text(Fmt.money(expenses), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f)) {
                Muted("Entrate")
                Text(Fmt.money(income), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = AppTheme.colors.saving)
            }
            Column(Modifier.weight(1f)) {
                Muted("Evitabili")
                Text(Fmt.money(avoidable), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = if (avoidable > 0) AppTheme.colors.debt else Color.Unspecified)
            }
        }
        Muted(Fmt.count(items.size, "movimento", "movimenti"))
    }
}

/** Descrizione di un movimento senza nota: cosa è successo, in parole. */
fun describe(m: MovementEntity, category: CategoryEntity?): String = when (m.kind) {
    MovementKind.EXPENSE -> category?.name ?: "Spesa"
    MovementKind.INCOME -> m.incomeType?.let(Fmt::incomeType) ?: "Entrata"
    MovementKind.TRANSFER -> when {
        m.internalLoanId != null && m.fromPot == Pot.SAVINGS -> "Prestito dal Fondo"
        m.internalLoanId != null -> "Reintegro al Fondo"
        m.salaryYearMonth != null && m.toPot == Pot.SAVINGS -> "Quota fissa di risparmio"
        m.toPot == Pot.SAVINGS -> "Versamento nel Fondo"
        else -> "Prelievo dal Fondo"
    }
    MovementKind.ADJUSTMENT -> if (m.toPot == Pot.SAVINGS || m.fromPot == Pot.SAVINGS) "Allineamento saldo Fondo" else "Allineamento saldo"
}

@Composable
fun MovementRow(m: MovementEntity, category: CategoryEntity?, onClick: () -> Unit) {
    val title = m.note.ifBlank { describe(m, category) }
    val emoji = when (m.kind) {
        MovementKind.EXPENSE -> CategoryIcons.emoji(category)
        MovementKind.INCOME -> "💶"
        MovementKind.TRANSFER -> "🏦"
        MovementKind.ADJUSTMENT -> "⚖️"
    }
    val (sign, color) = when (m.kind) {
        MovementKind.EXPENSE -> "−" to (if (m.isAvoidable) AppTheme.colors.debt else MaterialTheme.colorScheme.onSurface)
        MovementKind.INCOME -> "+" to AppTheme.colors.saving
        MovementKind.TRANSFER -> (if (m.toPot == Pot.SAVINGS) "→ " else "← ") to AppTheme.colors.muted
        MovementKind.ADJUSTMENT -> (if (m.toPot != null) "+" else "−") to AppTheme.colors.muted
    }
    val time = Fmt.time(LocalDateTime.ofInstant(m.occurredAt, ZoneId.systemDefault()))
    val details = buildList {
        if (m.note.isNotBlank()) add(describe(m, category))
        m.paymentMethod?.let { add(Fmt.paymentMethod(it)) }
        add(time)
    }.joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emoji, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (m.isAvoidable) AvoidableTag()
                if (m.scheduledPaymentId != null) Tag("Scadenza", AppTheme.colors.warning)
                if (m.externalLoanId != null) Tag("Rata", AppTheme.colors.warning)
                Muted(details, maxLines = 1)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(sign + Fmt.money(Money(m.amountCents)), color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
    }
}
