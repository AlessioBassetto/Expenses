@file:UseSerializers(LocalDateIsoSerializer::class, InstantIsoSerializer::class, YearMonthIsoSerializer::class)

package it.alessiobassetto.expenses.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import it.alessiobassetto.expenses.data.db.InstantIsoSerializer
import it.alessiobassetto.expenses.data.db.LocalDateIsoSerializer
import it.alessiobassetto.expenses.data.db.YearMonthIsoSerializer
import it.alessiobassetto.expenses.engine.model.AllocationScenario
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Dati per mese di stipendio: correzione del giorno di paga, rettifica della quota fissa
 * di risparmio e piano extra recupero debiti scelto.
 * Gli importi effettivi sono movimenti con salary_year_month: le entrate (stipendio ed extra)
 * e il trasferimento della quota fissa verso il Fondo.
 */
@Serializable
@Entity(tableName = "salary_months")
data class SalaryMonthEntity(
    @PrimaryKey @ColumnInfo(name = "year_month") val yearMonth: YearMonth,
    @ColumnInfo(name = "payday_override") val paydayOverride: LocalDate? = null,
    /** Null = quota fissa standard; 0 = sospesa questo mese; altro valore = quota rettificata. */
    @ColumnInfo(name = "fixed_savings_override_cents") val fixedSavingsOverrideCents: Long? = null,
    @ColumnInfo(name = "planned_scenario") val plannedScenario: AllocationScenario? = null,
    @ColumnInfo(name = "planned_internal_repay_cents") val plannedInternalRepayCents: Long? = null,
    @ColumnInfo(name = "planned_external_extra_cents") val plannedExternalExtraCents: Long? = null,
    @ColumnInfo(name = "planned_savings_cents") val plannedSavingsCents: Long? = null,
    @ColumnInfo(name = "plan_confirmed_at") val planConfirmedAt: Instant? = null,
)
