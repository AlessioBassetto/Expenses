package it.alessiobassetto.expenses.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.R
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.ui.common.AppIcon
import it.alessiobassetto.expenses.ui.common.CategoryIcons
import it.alessiobassetto.expenses.ui.common.Loading
import it.alessiobassetto.expenses.ui.common.Muted
import it.alessiobassetto.expenses.ui.common.ScreenList
import it.alessiobassetto.expenses.ui.common.SectionCard
import it.alessiobassetto.expenses.ui.common.SectionTitle
import it.alessiobassetto.expenses.ui.common.SubScreen
import it.alessiobassetto.expenses.ui.common.SwitchRow
import it.alessiobassetto.expenses.ui.common.Tag
import it.alessiobassetto.expenses.ui.common.TextInput
import it.alessiobassetto.expenses.ui.common.color
import it.alessiobassetto.expenses.ui.common.parseHexColor
import it.alessiobassetto.expenses.ui.common.rememberActions
import it.alessiobassetto.expenses.ui.common.rememberLive
import it.alessiobassetto.expenses.ui.nav.LocalNav
import it.alessiobassetto.expenses.ui.theme.AppTheme

private val COLOR_CHOICES = listOf("#E57373", "#F06292", "#BA68C8", "#7986CB", "#4FC3F7", "#4DB6AC", "#81C784", "#DCE775", "#FFB74D", "#A1887F", "#90A4AE")

/** Le 8 categorie di base si rinominano o archiviano; se ne possono aggiungere di proprie. */
@Composable
fun CategoriesScreen() {
    val nav = LocalNav.current
    val actions = rememberActions()
    val all by rememberLive { categories.getAll().sortedBy { it.sortOrder } }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }

    SubScreen(
        title = "Categorie",
        onBack = nav::back,
        floating = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { AppIcon(R.drawable.ic_add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
                text = { Text("Nuova") },
            )
        },
    ) { padding ->
        ScreenList(padding) {
            val list = all
            if (list == null) {
                item { Loading() }
                return@ScreenList
            }
            item { Muted("\"Essenziale\" conta per il tetto delle spese non essenziali dell'obiettivo. Le categorie usate non si cancellano: si archiviano.") }
            val (active, archived) = list.partition { !it.isArchived }
            active.forEach { c -> item(key = c.id) { CategoryRow(c) { editing = c.id } } }
            if (archived.isNotEmpty()) {
                item { SectionTitle("Archiviate") }
                archived.forEach { c -> item(key = c.id) { CategoryRow(c) { editing = c.id } } }
            }
        }
    }

    val target = editing?.let { id -> all?.firstOrNull { it.id == id } }
    if (target != null) {
        CategoryDialog(
            existing = target,
            onDismiss = { editing = null },
            onArchive = { archived -> actions.run(done = if (archived) "Archiviata" else "Ripristinata") { categories.setArchived(target.id, archived) } },
        ) { name, icon, color, essential ->
            actions.run(done = "Categoria salvata") {
                categories.update(target.copy(name = name, iconKey = if (target.systemKey != null) target.iconKey else icon, colorHex = color, isEssential = essential))
            }
        }
    }
    if (creating) {
        CategoryDialog(existing = null, onDismiss = { creating = false }, onArchive = {}) { name, icon, color, essential ->
            actions.run(done = "Categoria \"$name\" creata") { categories.add(name, icon, color, essential) }
        }
    }
}

@Composable
private fun CategoryRow(c: CategoryEntity, onClick: () -> Unit) {
    SectionCard(onClick = onClick, accent = c.color()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(CategoryIcons.emoji(c), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (c.isEssential) Tag("Essenziale", AppTheme.colors.saving) else Tag("Non essenziale", AppTheme.colors.muted)
                    if (c.systemKey != null) Tag("Di base", AppTheme.colors.muted)
                }
            }
        }
    }
}

@Composable
private fun CategoryDialog(
    existing: CategoryEntity?,
    onDismiss: () -> Unit,
    onArchive: (Boolean) -> Unit,
    onSave: (name: String, icon: String, color: String, essential: Boolean) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var icon by rememberSaveable { mutableStateOf(existing?.iconKey ?: CategoryIcons.CHOICES.first()) }
    var color by rememberSaveable { mutableStateOf(existing?.colorHex ?: COLOR_CHOICES.first()) }
    var essential by rememberSaveable { mutableStateOf(existing?.isEssential ?: false) }
    val isSystem = existing?.systemKey != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nuova categoria" else "Modifica categoria") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInput(name, { name = it.take(30) }, "Nome")
                if (!isSystem) {
                    Text("Icona", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CategoryIcons.CHOICES.forEach { e ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (e == icon) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { icon = e },
                            ) { Text(e, style = MaterialTheme.typography.titleMedium) }
                        }
                    }
                }
                Text("Colore", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLOR_CHOICES.forEach { hex ->
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(parseHexColor(hex)))
                                .then(if (hex.equals(color, ignoreCase = true)) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { color = hex },
                        )
                    }
                }
                SwitchRow("Essenziale", essential, { essential = it }, subtitle = "Casa, spesa, salute: spese che non puoi evitare")
                if (existing != null) {
                    TextButton(onClick = { onArchive(!existing.isArchived); onDismiss() }) {
                        Text(if (existing.isArchived) "Ripristina categoria" else "Archivia categoria", color = if (existing.isArchived) Color.Unspecified else AppTheme.colors.debt)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), icon, color, essential); onDismiss() }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
