package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.engine.model.CategoryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "categories",
    indices = [Index(value = ["system_key"], unique = true)],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Chiave stabile delle 8 categorie predefinite; null per categorie create a mano. */
    @ColumnInfo(name = "system_key") val systemKey: CategoryKey? = null,
    val name: String,
    @ColumnInfo(name = "icon_key") val iconKey: String,
    @ColumnInfo(name = "color_hex") val colorHex: String,
    @ColumnInfo(name = "is_essential") val isEssential: Boolean,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    /** Una categoria con movimenti si archivia, non si cancella. */
    @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
)
