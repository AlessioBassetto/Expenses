@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate

@Serializable
@Entity(tableName = "savings_goals")
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "target_cents") val targetCents: Long,
    @ColumnInfo(name = "target_date") val targetDate: LocalDate? = null,
    /** Tetto mensile opzionale per le spese non essenziali. */
    @ColumnInfo(name = "non_essential_monthly_cap_cents") val nonEssentialMonthlyCapCents: Long? = null,
    @ColumnInfo(name = "start_date") val startDate: LocalDate,
    @ColumnInfo(name = "is_active") val isActive: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = Instant.EPOCH,
)
