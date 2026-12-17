package it.alessiobassetto.expenses.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Embedded
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import java.time.LocalDate

/** Una spesa con il nome e la chiave della sua categoria (risultato di query, non tabella). */
data class SpendingRow(
    val id: Long,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "category_name") val categoryName: String,
    @ColumnInfo(name = "category_key") val categoryKey: CategoryKey?,
    val note: String,
    @ColumnInfo(name = "is_avoidable") val isAvoidable: Boolean,
    @ColumnInfo(name = "scheduled_payment_id") val scheduledPaymentId: Long?,
    @ColumnInfo(name = "external_loan_id") val externalLoanId: Long?,
)

/** Ricorrenza chiusa con l'importo del movimento che l'ha pagata. */
data class OccurrenceWithAmount(
    @Embedded val occurrence: PaymentOccurrenceEntity,
    @ColumnInfo(name = "paid_amount_cents") val paidAmountCents: Long?,
)
