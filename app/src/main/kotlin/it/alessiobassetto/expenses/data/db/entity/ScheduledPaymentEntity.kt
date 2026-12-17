@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.model.PostingMode
import it.alessiobassetto.expenses.engine.model.ScheduleStatus
import it.alessiobassetto.expenses.engine.model.ScheduledKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate

/**
 * Abbonamenti e scadenze personalizzate (assicurazione, bollo, affitto, bollette, regali...),
 * ricorrenti o una tantum. Si salva solo la regola: le singole ricorrenze si calcolano
 * da [startDate] e dalla periodicità; quelle già chiuse stanno in payment_occurrences.
 */
@Serializable
@Entity(
    tableName = "scheduled_payments",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("category_id"), Index("status")],
)
data class ScheduledPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: ScheduledKind,
    val name: String,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    /** Importo stimato (es. bollette variabili). */
    @ColumnInfo(name = "is_estimate") val isEstimate: Boolean = false,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    /** Prima scadenza gestita dall'app; per una scadenza una tantum è la scadenza stessa. */
    @ColumnInfo(name = "start_date") val startDate: LocalDate,
    /** Null insieme a [periodCount] = una tantum. Mensile = MONTH×1, trimestrale = MONTH×3, annuale = YEAR×1. */
    @ColumnInfo(name = "period_unit") val periodUnit: PeriodUnit? = null,
    @ColumnInfo(name = "period_count") val periodCount: Int? = null,
    /** Giorno di addebito originale: gestisce il 31 nei mesi più corti. */
    @ColumnInfo(name = "anchor_day") val anchorDay: Int = startDate.dayOfMonth,
    @ColumnInfo(name = "end_date") val endDate: LocalDate? = null,
    val status: ScheduleStatus = ScheduleStatus.ACTIVE,
    /** Solo abbonamenti: "da disdire / poco usato". */
    @ColumnInfo(name = "marked_to_cancel") val markedToCancel: Boolean = false,
    @ColumnInfo(name = "posting_mode") val postingMode: PostingMode = PostingMode.REMIND,
    /** Giorni di preavviso per questa scadenza; null = preavviso predefinito delle impostazioni. */
    @ColumnInfo(name = "lead_days") val leadDays: Int? = null,
    @ColumnInfo(name = "payment_method") val paymentMethod: PaymentMethod? = null,
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = Instant.EPOCH,
) {
    val isOneOff: Boolean get() = periodUnit == null
}
