@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.engine.ledger.InternalLoans
import it.alessiobassetto.expenses.engine.model.InternalLoanStatus
import it.alessiobassetto.expenses.engine.money.Money
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate

/**
 * Prestito preso dal Fondo Risparmio. Il prelievo e i reintegri sono trasferimenti
 * nel registro collegati tramite internal_loan_id; lo stato si calcola da quelli.
 */
@Serializable
@Entity(tableName = "internal_loans")
data class InternalLoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "opened_on") val openedOn: LocalDate,
    @ColumnInfo(name = "principal_cents") val principalCents: Long,
    val reason: String = "",
    @ColumnInfo(name = "target_date") val targetDate: LocalDate? = null,
    /** Valorizzato quando i reintegri raggiungono il capitale. */
    @ColumnInfo(name = "closed_on") val closedOn: LocalDate? = null,
    @ColumnInfo(name = "created_at") val createdAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = Instant.EPOCH,
)

/** Prestito interno con quanto è già stato reintegrato (risultato di query). */
data class InternalLoanWithRepayments(
    @Embedded val loan: InternalLoanEntity,
    @ColumnInfo(name = "repaid_cents") val repaidCents: Long,
) {
    val principal: Money get() = Money(loan.principalCents)
    val repaid: Money get() = Money(repaidCents)
    val remaining: Money get() = InternalLoans.remaining(principal, repaid)
    val status: InternalLoanStatus get() = InternalLoans.status(principal, repaid)
}
