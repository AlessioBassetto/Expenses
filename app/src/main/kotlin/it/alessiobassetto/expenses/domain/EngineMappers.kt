package it.alessiobassetto.expenses.domain

import it.alessiobassetto.expenses.data.db.dao.OccurrenceWithAmount
import it.alessiobassetto.expenses.data.db.dao.SpendingRow
import it.alessiobassetto.expenses.data.db.entity.ExternalLoanEntity
import it.alessiobassetto.expenses.data.db.entity.PaymentOccurrenceEntity
import it.alessiobassetto.expenses.data.db.entity.ScheduledPaymentEntity
import it.alessiobassetto.expenses.engine.debt.LoanTerms
import it.alessiobassetto.expenses.engine.model.PeriodUnit
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.engine.reality.SpendingEntry
import it.alessiobassetto.expenses.engine.schedule.Annualized
import it.alessiobassetto.expenses.engine.schedule.RecurrenceRule
import it.alessiobassetto.expenses.engine.schedule.ResolvedOccurrence

/*
 * Dalle righe del database ai modelli del motore. Il motore non conosce Room:
 * qui sta l'unico punto in cui le due rappresentazioni si incontrano.
 */

/** Calendario delle ricorrenze di un abbonamento o di una scadenza. */
fun ScheduledPaymentEntity.rule(): RecurrenceRule =
    RecurrenceRule(startDate, periodUnit, periodCount ?: 1, anchorDay, endDate)

/** Costo annuo di un abbonamento o di una scadenza periodica; null per una tantum. */
fun ScheduledPaymentEntity.yearlyCost(): Money? = Annualized.cost(Money(amountCents), periodUnit, periodCount ?: 1)

/** Date delle rate: mensili dalla prima, una per ogni rata del piano. */
fun ExternalLoanEntity.installmentRule(): RecurrenceRule =
    RecurrenceRule(firstDueDate, PeriodUnit.MONTH, 1, dueDayOfMonth, maxOccurrences = totalInstallments)

fun ExternalLoanEntity.terms(): LoanTerms = LoanTerms(
    principal = Money(principalCents),
    installment = Money(installmentCents),
    totalInstallments = totalInstallments,
    tanBps = tanBps,
    schedule = installmentRule(),
    earlyRepaymentFeeBps = earlyRepaymentFeeBps,
)

fun PaymentOccurrenceEntity.resolved(paidAmount: Money? = null): ResolvedOccurrence =
    ResolvedOccurrence(dueDate, status, postponedTo, paidAmount)

fun OccurrenceWithAmount.resolved(): ResolvedOccurrence = occurrence.resolved(paidAmountCents?.let(::Money))

fun SpendingRow.entry(): SpendingEntry = SpendingEntry(
    id = id,
    date = localDate,
    amount = Money(amountCents),
    categoryId = categoryId,
    categoryName = categoryName,
    categoryKey = categoryKey,
    note = note,
    isAvoidable = isAvoidable,
    scheduledPaymentId = scheduledPaymentId,
    externalLoanId = externalLoanId,
)
