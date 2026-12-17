@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class, YearMonthIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.data.db.YearMonthIsoSerializer
import it.alessiobassetto.expenses.engine.ledger.MovementShape
import it.alessiobassetto.expenses.engine.model.IncomeType
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.MovementKind
import it.alessiobassetto.expenses.engine.model.PaymentMethod
import it.alessiobassetto.expenses.engine.model.Pot
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Il registro unico: ogni euro che si muove è una riga. I saldi non vengono mai salvati,
 * si calcolano sempre da qui. L'importo è sempre positivo: la direzione la danno
 * [fromPot] (da dove esce) e [toPot] (dove entra).
 */
@Serializable
@Entity(
    tableName = "movements",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = ScheduledPaymentEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduled_payment_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ExternalLoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["external_loan_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = InternalLoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["internal_loan_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("local_date"),
        Index("kind", "local_date"),
        Index("category_id", "local_date"),
        Index("is_avoidable", "local_date"),
        Index("scheduled_payment_id"),
        Index("external_loan_id"),
        Index("internal_loan_id"),
        Index("salary_year_month"),
    ],
)
data class MovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: MovementKind,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    @ColumnInfo(name = "from_pot") val fromPot: Pot? = null,
    @ColumnInfo(name = "to_pot") val toPot: Pot? = null,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "payment_method") val paymentMethod: PaymentMethod? = null,
    @ColumnInfo(name = "is_avoidable") val isAvoidable: Boolean = false,
    val note: String = "",
    /**
     * Nota normalizzata per la ricerca (minuscola, senza accenti), calcolata dal repository.
     * Dato derivato: non va nel backup e viene ricalcolato al ripristino.
     */
    @Transient
    @ColumnInfo(name = "note_search") val noteSearch: String = "",
    @ColumnInfo(name = "income_type") val incomeType: IncomeType? = null,
    @ColumnInfo(name = "salary_year_month") val salaryYearMonth: YearMonth? = null,
    @ColumnInfo(name = "scheduled_payment_id") val scheduledPaymentId: Long? = null,
    @ColumnInfo(name = "external_loan_id") val externalLoanId: Long? = null,
    @ColumnInfo(name = "loan_payment_type") val loanPaymentType: LoanPaymentType? = null,
    @ColumnInfo(name = "internal_loan_id") val internalLoanId: Long? = null,
    @ColumnInfo(name = "occurred_at") val occurredAt: Instant,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "created_at") val createdAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = Instant.EPOCH,
) {
    fun shape(): MovementShape = MovementShape(
        kind = kind,
        amountCents = amountCents,
        fromPot = fromPot,
        toPot = toPot,
        hasCategory = categoryId != null,
        isAvoidable = isAvoidable,
        incomeType = incomeType,
        hasSalaryMonth = salaryYearMonth != null,
        hasExternalLoan = externalLoanId != null,
        loanPaymentType = loanPaymentType,
        hasInternalLoan = internalLoanId != null,
        hasScheduledPayment = scheduledPaymentId != null,
    )
}
