package it.alessiobassetto.expenses.data.backup

import it.alessiobassetto.expenses.data.repository.DataRules
import it.alessiobassetto.expenses.engine.ledger.MovementRules
import it.alessiobassetto.expenses.engine.model.LoanPaymentType
import it.alessiobassetto.expenses.engine.model.Pot

/**
 * Controlla un backup PRIMA di toccare il database: stesse regole dei repository,
 * più l'integrità dei riferimenti tra tabelle. Se c'è anche un solo problema
 * il ripristino non parte e i dati attuali restano intatti.
 */
object BackupValidator {

    private const val MAX_REPORTED = 20

    fun validate(file: BackupFile): List<String> {
        val d = file.data
        val p = mutableListOf<String>()

        fun checkIds(table: String, ids: List<Long>) {
            ids.filter { it <= 0 }.distinct().forEach { p += "$table: identificativo non valido ($it)" }
            ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { p += "$table: identificativo #$it duplicato" }
        }
        checkIds("Categorie", d.categories.map { it.id })
        checkIds("Scadenze", d.scheduledPayments.map { it.id })
        checkIds("Finanziamenti", d.externalLoans.map { it.id })
        checkIds("Prestiti interni", d.internalLoans.map { it.id })
        checkIds("Obiettivi", d.savingsGoals.map { it.id })
        checkIds("Movimenti", d.movements.map { it.id })
        checkIds("Ricorrenze", d.paymentOccurrences.map { it.id })
        d.salaryMonths.groupingBy { it.yearMonth }.eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Mese di stipendio $it duplicato" }
        d.settings.groupingBy { it.key }.eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Impostazione \"$it\" duplicata" }
        d.categories.mapNotNull { it.systemKey }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Categoria di sistema $it duplicata" }
        if (d.savingsGoals.count { it.isActive } > 1) p += "Più di un obiettivo di risparmio attivo"

        val categoryIds = d.categories.map { it.id }.toSet()
        val scheduledIds = d.scheduledPayments.map { it.id }.toSet()
        val externalIds = d.externalLoans.map { it.id }.toSet()
        val internalIds = d.internalLoans.map { it.id }.toSet()
        val movementsById = d.movements.associateBy { it.id }

        d.categories.forEach { p += DataRules.category(it) }
        d.scheduledPayments.forEach {
            p += DataRules.scheduled(it)
            if (it.categoryId !in categoryIds) p += "Scadenza \"${it.name}\": categoria #${it.categoryId} inesistente"
        }
        d.externalLoans.forEach {
            p += DataRules.externalLoan(it)
            if (it.categoryId !in categoryIds) p += "Finanziamento \"${it.name}\": categoria #${it.categoryId} inesistente"
        }
        d.internalLoans.forEach { p += DataRules.internalLoan(it) }
        d.salaryMonths.forEach { p += DataRules.salaryMonth(it) }
        d.savingsGoals.forEach { p += DataRules.savingsGoal(it) }
        d.settings.forEach { p += DataRules.setting(it) }

        d.movements.forEach { m ->
            MovementRules.validate(m.shape()).forEach { p += "Movimento #${m.id}: ${it.message}" }
            m.categoryId?.let { if (it !in categoryIds) p += "Movimento #${m.id}: categoria #$it inesistente" }
            m.scheduledPaymentId?.let { if (it !in scheduledIds) p += "Movimento #${m.id}: scadenza #$it inesistente" }
            m.externalLoanId?.let { if (it !in externalIds) p += "Movimento #${m.id}: finanziamento #$it inesistente" }
            m.internalLoanId?.let { if (it !in internalIds) p += "Movimento #${m.id}: prestito interno #$it inesistente" }
        }

        // Al massimo una quota fissa di risparmio per mese.
        d.movements.filter { MovementRules.isFixedSavings(it.shape()) }
            .groupingBy { it.salaryYearMonth }.eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Quota fissa di risparmio di $it registrata più volte" }

        d.paymentOccurrences.forEach { o ->
            val label = "Ricorrenza #${o.id}"
            p += DataRules.occurrence(o).map { "$label: $it" }
            o.scheduledPaymentId?.let { if (it !in scheduledIds) p += "$label: scadenza #$it inesistente" }
            o.externalLoanId?.let { if (it !in externalIds) p += "$label: finanziamento #$it inesistente" }
            o.movementId?.let { id ->
                val m = movementsById[id]
                when {
                    m == null -> p += "$label: movimento #$id inesistente"
                    o.scheduledPaymentId != null && m.scheduledPaymentId != o.scheduledPaymentId ->
                        p += "$label: il movimento #$id non paga questa scadenza"
                    o.externalLoanId != null &&
                        (m.externalLoanId != o.externalLoanId || m.loanPaymentType != LoanPaymentType.INSTALLMENT) ->
                        p += "$label: il movimento #$id non è una rata di questo finanziamento"
                }
            }
        }
        d.paymentOccurrences.groupingBy { Triple(it.scheduledPaymentId, it.externalLoanId, it.dueDate) }
            .eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Ricorrenza del ${it.third} chiusa più volte" }
        d.paymentOccurrences.mapNotNull { it.movementId }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            .forEach { p += "Il movimento #$it paga più di una ricorrenza" }

        val repaidByLoan = d.movements
            .filter { it.internalLoanId != null && it.fromPot == Pot.AVAILABLE && it.toPot == Pot.SAVINGS }
            .groupBy { it.internalLoanId!! }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }
        d.internalLoans.forEach { loan ->
            if ((repaidByLoan[loan.id] ?: 0L) > loan.principalCents) {
                p += "Prestito interno #${loan.id}: reintegrato più del capitale prestato"
            }
        }

        return if (p.size > MAX_REPORTED) p.take(MAX_REPORTED) + "...e altri ${p.size - MAX_REPORTED} problemi" else p
    }
}
