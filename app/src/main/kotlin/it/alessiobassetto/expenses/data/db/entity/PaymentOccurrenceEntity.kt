@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.engine.model.OccurrenceStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate

/**
 * Una ricorrenza già chiusa (pagata, saltata o posticipata) di una scadenza o della rata di
 * un finanziamento. Le ricorrenze ancora aperte non sono qui: le calcola il motore dalla regola.
 *
 * Gli indici unici impediscono di chiudere due volte la stessa ricorrenza (anche se l'addebito
 * automatico gira due volte). Cancellando il movimento che l'ha pagata la riga sparisce
 * e la ricorrenza torna aperta.
 */
@Serializable
@Entity(
    tableName = "payment_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = ScheduledPaymentEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduled_payment_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExternalLoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["external_loan_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MovementEntity::class,
            parentColumns = ["id"],
            childColumns = ["movement_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["scheduled_payment_id", "due_date"], unique = true),
        Index(value = ["external_loan_id", "due_date"], unique = true),
        Index(value = ["movement_id"], unique = true),
    ],
)
data class PaymentOccurrenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Esattamente uno tra [scheduledPaymentId] ed [externalLoanId]. */
    @ColumnInfo(name = "scheduled_payment_id") val scheduledPaymentId: Long? = null,
    @ColumnInfo(name = "external_loan_id") val externalLoanId: Long? = null,
    /** Data originale della ricorrenza, anche se poi è stata posticipata. */
    @ColumnInfo(name = "due_date") val dueDate: LocalDate,
    val status: OccurrenceStatus,
    /** Nuova data, se la ricorrenza è stata posticipata. */
    @ColumnInfo(name = "postponed_to") val postponedTo: LocalDate? = null,
    /** Movimento creato da "Segna come pagato" (importo effettivo compreso). */
    @ColumnInfo(name = "movement_id") val movementId: Long? = null,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Instant = Instant.EPOCH,
)
