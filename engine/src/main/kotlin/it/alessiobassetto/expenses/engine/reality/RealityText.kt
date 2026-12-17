package it.alessiobassetto.expenses.engine.reality

import it.alessiobassetto.expenses.engine.money.ItalianFormat

/** Frasi di Dura Realtà: italiano schietto, numeri veri. */
object RealityText {

    /** 25 → "2,5". */
    fun tenths(value: Int): String = "${value / 10},${Math.abs(value % 10)}"

    /** "3,50 €/giorno in bar = 1.277,50 € buttati l'anno". */
    fun micro(item: MicroExpense): String =
        "${item.perDay}/giorno in ${item.label.lowercase()} = ${item.perYear} buttati l'anno"

    fun microSummary(report: MicroReport): String? =
        if (report.items.isEmpty()) {
            null
        } else {
            "Le micro-spese sotto ${report.threshold} ti costano ${report.totalPerYear} l'anno."
        }

    fun salaryDays(burned: SalaryDaysBurned): String {
        if (burned.totalTenths == 0) return "Questo mese non hai bruciato giorni di stipendio in errori e abbonamenti inutili."
        val parts = buildList {
            if (burned.avoidableTenths > 0) add("${tenths(burned.avoidableTenths)} in spese evitabili")
            if (burned.subscriptionTenths > 0) add("${tenths(burned.subscriptionTenths)} in abbonamenti da disdire")
        }
        return "Questo mese hai lavorato ${days(burned.totalTenths)} solo per pagare errori e abbonamenti inutili (${parts.joinToString(" e ")})."
    }

    fun lever(lever: Lever): String {
        val head = when (lever.kind) {
            LeverKind.CANCEL_SUBSCRIPTIONS -> "Disdici ${lever.detail}"
            LeverKind.CUT_AVOIDABLE -> "Elimina le spese evitabili"
            LeverKind.HALVE_OUT_FUN -> "Dimezza ${lever.detail}"
        }
        val debt = lever.monthsEarlier?.let { " e azzeri i debiti ${RealityEngine.months(it)} prima" } ?: ""
        return "$head: recuperi ${lever.yearly} l'anno$debt."
    }

    fun rank(rank: CategoryRank): String =
        "${rank.name}: ${rank.total} (${ItalianFormat.percentBps(rank.shareBps)} del totale)"

    private fun days(tenths: Int): String = if (tenths == 10) "1 giorno" else "${tenths(tenths)} giorni"
}
