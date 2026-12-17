package it.alessiobassetto.expenses.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity

fun CategoryEntity.color(): Color = Color(parseHexColor(colorHex))

/**
 * Griglia di categorie a 4 colonne: emoji grande e nome breve.
 * Con [onPick] che salva subito diventa la griglia "un tocco salva" dell'inserimento rapido.
 */
@Composable
fun CategoryGrid(
    categories: List<CategoryEntity>,
    selectedId: Long?,
    onPick: (CategoryEntity) -> Unit,
    modifier: Modifier = Modifier,
    tileHeight: Dp = 64.dp,
    enabled: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { category ->
                    CategoryTile(category, category.id == selectedId, tileHeight, enabled, Modifier.weight(1f)) { onPick(category) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CategoryTile(
    category: CategoryEntity,
    selected: Boolean,
    height: Dp,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val color = category.color()
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(height)
            .clip(shape)
            .background(if (selected) color.copy(alpha = 0.30f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) color else color.copy(alpha = 0.35f)), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(CategoryIcons.emoji(category), style = MaterialTheme.typography.titleLarge)
            Text(
                shortName(category.name),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** "Spesa & Alimentari" → "Spesa": nelle tessere conta leggere al volo. */
fun shortName(name: String): String = name.substringBefore(" & ").trim().ifEmpty { name }
