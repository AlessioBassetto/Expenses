package it.alessiobassetto.expenses.engine.debt

import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.money.sumOfMoney
import it.alessiobassetto.expenses.engine.schedule.RecurrenceRule
import java.math.BigDecimal
import java.time.LocalDate

/** Condizioni del contratto di finanziamento. */
data class LoanTerms(
    val principal: Money,
    val installment: Money,
    val totalInstallments: Int,
    /** TAN in punti base; se manca si ricava il tasso implicito da importo, rata e numero di rate. */
    val tanBps: Int?,
    /** Date delle rate: mensili da firstDueDate, una per ogni rata. */
    val schedule: RecurrenceRule,
    val earlyRepaymentFeeBps: Int = 100,
)

/** Cosa è già stato pagato. */
data class LoanProgress(
    val paidInstallments: Int,
    /** Versamenti extra da togliere dal capitale: tutti, o con l'estratto conto solo quelli successivi alla sua data. */
    val extraPaid: Money = Money.ZERO,
    /** Debito residuo letto dall'estratto conto, con la sua data: ha la precedenza sulla stima. */
    val statementResidual: Money? = null,
    val statementDate: LocalDate? = null,
)

data class LoanSummary(
    val monthlyRate: BigDecimal,
    val rateIsImplicit: Boolean,
    val paidInstallments: Int,
    val remainingInstallments: Int,
    /** Quota capitale residua: quanto serve oggi per chiudere il debito (penale esclusa). */
    val residualPrincipal: Money,
    /** Costo residuo totale: quanto pagherai ancora continuando con le rate. */
    val residualTotalCost: Money,
    /** Interessi ancora da pagare = costo residuo − capitale residuo. */
    val residualInterest: Money,
    val nextDueDate: LocalDate?,
    val estimatedPayoffDate: LocalDate?,
)

object LoanAnalyzer {

    /** Tasso mensile e se è implicito (ricavato) invece che dichiarato. */
    fun monthlyRate(terms: LoanTerms): Pair<BigDecimal, Boolean> =
        if (terms.tanBps != null) {
            Amortization.monthlyRate(terms.tanBps) to false
        } else {
            Amortization.implicitMonthlyRate(terms.principal, terms.installment, terms.totalInstallments) to true
        }

    fun summarize(terms: LoanTerms, progress: LoanProgress): LoanSummary {
        val (rate, implicit) = monthlyRate(terms)
        val paid = progress.paidInstallments.coerceIn(0, terms.totalInstallments)
        val contractualRemaining = terms.totalInstallments - paid

        val estimated = if (progress.statementResidual != null && progress.statementDate != null) {
            val paidAfterStatement = (0 until paid).count { terms.schedule.occurrence(it) > progress.statementDate }
            Amortization.residual(progress.statementResidual, rate, terms.installment, paidAfterStatement)
        } else {
            Amortization.residual(terms.principal, rate, terms.installment, paid)
        }
        val residual = (estimated - progress.extraPaid).let { if (it.isNegative) Money.ZERO else it }

        val adjusted = progress.extraPaid.isPositive || progress.statementResidual != null
        val (remaining, cost) = when {
            residual.isZero -> 0 to Money.ZERO
            !adjusted -> contractualRemaining to terms.installment * contractualRemaining
            else -> Amortization.simulate(residual, rate, terms.installment)
                ?.let { it.months to it.totalPaid }
                ?: (contractualRemaining to terms.installment * contractualRemaining)
        }
        val interest = (cost - residual).let { if (it.isNegative) Money.ZERO else it }
        return LoanSummary(
            monthlyRate = rate,
            rateIsImplicit = implicit,
            paidInstallments = paid,
            remainingInstallments = remaining,
            residualPrincipal = residual,
            residualTotalCost = cost,
            residualInterest = interest,
            nextDueDate = if (remaining > 0) terms.schedule.occurrence(paid) else null,
            estimatedPayoffDate = if (remaining > 0) terms.schedule.occurrence(paid + remaining - 1) else null,
        )
    }
}

/** Effetto di un'estinzione parziale o di versamenti extra mensili. */
data class PrepaymentResult(
    val baseMonths: Int,
    val baseInterest: Money,
    val newMonths: Int,
    val newInterest: Money,
    val prepaid: Money,
    /** Penale di estinzione anticipata sul capitale rimborsato prima. */
    val fee: Money,
) {
    val monthsSaved: Int get() = baseMonths - newMonths
    val interestSaved: Money get() = baseInterest - newInterest
    val netSaving: Money get() = interestSaved - fee
}

object EarlyRepayment {

    /**
     * Quanti mesi e quanti interessi si risparmiano versando [oneOff] subito e/o [monthlyExtra] ogni mese.
     * La penale è limitata come per il credito ai consumatori: al massimo 1 % se mancano più di 12 mesi,
     * 0,5 % altrimenti. Null se la rata attuale non copre gli interessi.
     */
    fun simulate(
        residual: Money,
        monthlyRate: BigDecimal,
        installment: Money,
        oneOff: Money = Money.ZERO,
        monthlyExtra: Money = Money.ZERO,
        feeBps: Int = 100,
    ): PrepaymentResult? {
        val base = Amortization.simulate(residual, monthlyRate, installment) ?: return null
        val new = Amortization.simulate(residual, monthlyRate, installment, monthlyExtra, oneOff) ?: return null
        val cap = if (base.months > 12) 100 else 50
        val fee = new.prepaid.percentBps(minOf(feeBps, cap).coerceAtLeast(0))
        return PrepaymentResult(base.months, base.interest, new.months, new.interest, new.prepaid, fee)
    }
}

/** Debito di un finanziamento nel piano di rientro. */
data class LoanBalance(val residual: Money, val monthlyRate: BigDecimal, val installment: Money)

/** Esposizione debitoria: prestiti presi dal Fondo e finanziamenti esterni. */
data class DebtPosition(val internalDebt: Money, val loans: List<LoanBalance>) {
    val externalResidual: Money get() = loans.sumOfMoney { it.residual }
    val total: Money get() = internalDebt + externalResidual
    val isDebtFree: Boolean get() = !total.isPositive
}

object DebtPayoff {

    /**
     * In quanti mesi (stipendi) si azzerano tutti i debiti destinando ogni mese [monthlyExtra] in più:
     * prima al reintegro del Fondo, poi al finanziamento con il tasso più alto. Le rate continuano
     * normalmente. 0 se non ci sono debiti; null se non succede entro 100 anni (es. Fondo da reintegrare
     * senza nulla di extra).
     */
    fun monthsToDebtFree(position: DebtPosition, monthlyExtra: Money): Int? {
        if (position.isDebtFree) return 0
        var internal = position.internalDebt
        val residuals = position.loans.map { it.residual }.toMutableList()
        val byRate = position.loans.indices.sortedByDescending { position.loans[it].monthlyRate }
        var months = 0
        while (internal.isPositive || residuals.any { it.isPositive }) {
            if (months >= Amortization.MAX_MONTHS) return null
            var extra = monthlyExtra
            val toFund = minOf(extra, internal)
            internal -= toFund
            extra -= toFund
            position.loans.forEachIndexed { i, loan ->
                if (residuals[i].isPositive) {
                    val due = residuals[i] + Amortization.interestOn(residuals[i], loan.monthlyRate)
                    residuals[i] = due - minOf(loan.installment, due)
                }
            }
            for (i in byRate) {
                if (!extra.isPositive) break
                val part = minOf(extra, residuals[i])
                residuals[i] -= part
                extra -= part
            }
            months++
            if (months > 1 && !progressPossible(internal, monthlyExtra, position, residuals)) return null
        }
        return months
    }

    /** Il debito interno senza extra o un finanziamento con rata sotto gli interessi non si chiudono mai. */
    private fun progressPossible(internal: Money, extra: Money, position: DebtPosition, residuals: List<Money>): Boolean {
        if (internal.isPositive && !extra.isPositive) return false
        return position.loans.indices.none { i ->
            residuals[i].isPositive && !extra.isPositive &&
                position.loans[i].installment <= Amortization.interestOn(residuals[i], position.loans[i].monthlyRate)
        }
    }
}
