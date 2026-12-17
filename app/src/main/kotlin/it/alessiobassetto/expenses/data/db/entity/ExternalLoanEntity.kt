@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.engine.model.LoanStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate

/** Finanziamento esterno (prestito, rateizzazione). Le rate pagate sono movimenti collegati. */
@Serializable
@Entity(
    tableName = "external_loans",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("category_id")],
)
data class ExternalLoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lender: String = "",
    @ColumnInfo(name = "principal_cents") val principalCents: Long,
    @ColumnInfo(name = "installment_cents") val installmentCents: Long,
    @ColumnInfo(name = "total_installments") val totalInstallments: Int,
    /** TAN in punti base (745 = 7,45 %); se manca il motore ricava il tasso implicito. */
    @ColumnInfo(name = "tan_bps") val tanBps: Int? = null,
    @ColumnInfo(name = "taeg_bps") val taegBps: Int? = null,
    @ColumnInfo(name = "first_due_date") val firstDueDate: LocalDate,
    @ColumnInfo(name = "due_day_of_month") val dueDayOfMonth: Int,
    /** Rate già pagate prima di iniziare a usare l'app. */
    @ColumnInfo(name = "paid_before_tracking") val paidBeforeTracking: Int = 0,
    /** Debito residuo letto dall'estratto conto: ha la precedenza sulla stima. */
    @ColumnInfo(name = "residual_override_cents") val residualOverrideCents: Long? = null,
    @ColumnInfo(name = "residual_override_date") val residualOverrideDate: LocalDate? = null,
    /** Penale di estinzione anticipata; per il credito ai consumatori di norma max 1 %. */
    @ColumnInfo(name = "early_repayment_fee_bps") val earlyRepaymentFeeBps: Int = 100,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "auto_post") val autoPost: Boolean = false,
    val status: LoanStatus = LoanStatus.ACTIVE,
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = Instant.EPOCH,
)

/** Finanziamento con i pagamenti registrati nell'app (risultato di query, non tabella). */
data class ExternalLoanWithPayments(
    @Embedded val loan: ExternalLoanEntity,
    @ColumnInfo(name = "tracked_installments") val trackedInstallments: Int,
    @ColumnInfo(name = "paid_installment_cents") val paidInstallmentCents: Long,
    @ColumnInfo(name = "paid_extra_cents") val paidExtraCents: Long,
) {
    val paidInstallments: Int get() = loan.paidBeforeTracking + trackedInstallments
    val remainingInstallments: Int get() = (loan.totalInstallments - paidInstallments).coerceAtLeast(0)
}
