package de.laicai.core

import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Payments that PayPal lists in another currency. Their euros only ever come from PayPal, from the bank
 * row that paid for them or from you. Until then they are shown, but count nowhere; see [Tx.needsEuros].
 */
object OtherCurrencies {
    /** Currencies worth about as much as a euro, where an amount far off belongs to something else. */
    private val similar = setOf("USD", "GBP", "CHF", "CAD", "AUD")

    /** Sets what a payment was in euro [cents], given without a sign. */
    fun set(ledger: Ledger, txId: String, cents: Long): Ledger {
        val tx = ledger.txById[txId]?.takeIf { it.foreign != null } ?: return ledger
        require(cents > 0) { "An amount can't be nothing" }
        // Another amount can belong to another bank row.
        val open = ledger.copy(pairs = ledger.pairs.filterNot { it.otherId == txId }, txs = ledger.txs.with(tx.inEuros(cents, EuroSource.YOU)))
        return MergeRules.applyAll(Pairing.run(open)).first
    }

    /**
     * Rows that may show what [tx] was in euros: PayPal collecting from the bank around that day, or PayPal's
     * own rows for a top-up or a currency conversion. Which one is right is for you to say.
     */
    fun options(ledger: Ledger, tx: Tx): List<Tx> {
        if (!tx.needsEuros) return emptyList()
        val payPal = ledger.payPalIds()
        val taken = ledger.pairs.flatMapTo(HashSet()) { listOf(it.bankId, it.otherId) }
        val own = ledger.txs.filter { it.accountId == tx.accountId }
        fun near(t: Tx) = abs(ChronoUnit.DAYS.between(tx.date, t.date)) <= 1
        return ledger.txs.filter { t ->
            if (t.id in ledger.deleted || t.amount == 0L || !isPlausible(tx, t.amount)) return@filter false
            if (t.accountId !in payPal) return@filter t.id !in taken && t.id !in ledger.ownTransfers && collects(t, tx)
            if (t.accountId != tx.accountId || !near(t)) return@filter false
            val isTopUp = t.role == TxRole.INTERNAL && (t.amount < 0) != (tx.direction < 0) &&
                (t.relatedId == null || t.relatedId == tx.externalId) &&
                // It paid for something in euros.
                own.none { it.role == TxRole.NORMAL && it.amount == -t.amount && near(it) }
            isTopUp || isConversion(t, tx)
        }.sortedBy { abs(ChronoUnit.DAYS.between(tx.date, it.date)) }
    }

    /** Takes the euros of a payment from one of its [options]. */
    fun takeFrom(ledger: Ledger, txId: String, optionId: String): Ledger {
        val tx = ledger.txById[txId]?.takeIf { it.needsEuros } ?: return ledger
        val option = ledger.txById[optionId] ?: return ledger
        if (option.accountId !in ledger.payPalIds()) return link(ledger, option, tx)?.let { MergeRules.applyAll(it).first } ?: ledger
        // The conversion would count the same money a second time.
        val next = if (isConversion(option, tx)) Repair.markInternal(ledger, setOf(option.id)) else ledger
        val known = next.copy(txs = next.txs.with(tx.inEuros(abs(option.amount), EuroSource.PAYPAL)))
        return MergeRules.applyAll(Pairing.run(known)).first
    }

    /** Bank rows and the payments without euros that they surely paid for: the same shop, and nothing else that either could belong to. */
    internal fun sure(ledger: Ledger, bank: List<Tx>, payPal: List<Tx>): List<Pair<Tx, Tx>> {
        val waiting = payPal.filter { it.needsEuros && it.role == TxRole.NORMAL && it.id !in ledger.ownTransfers }
        if (waiting.isEmpty()) return emptyList()
        val possible = waiting.flatMap { p -> bank.filter { b -> collects(b, p) && isPlausible(p, b.amount) && Pairing.sameShop(b, p) }.map { it to p } }
        return possible.filter { (b, p) ->
            possible.count { it.first.id == b.id } == 1 && possible.count { it.second.id == p.id } == 1 &&
                payPal.none { it.role == TxRole.NORMAL && it.amount == b.amount && collects(b, it) }
        }
    }

    /** Lets [bank] and [tx] be the same money. Null when both are merged with something already. */
    internal fun link(ledger: Ledger, bank: Tx, tx: Tx): Ledger? {
        val known = tx.inEuros(abs(bank.amount), EuroSource.BANK)
        return Pairing.moveDetails(ledger.copy(txs = ledger.txs.with(known)), bank, known)?.let { it.copy(pairs = it.pairs + TransferPair(bank.id, tx.id)) }
    }

    /** Euros that came from a bank row are gone when the two don't belong together, and merges that used them too. */
    internal fun forgetBank(ledger: Ledger, txId: String): Ledger {
        val tx = ledger.txById[txId]?.takeIf { it.foreign?.source == EuroSource.BANK } ?: return ledger
        fun List<Allocation>.clean() = filterNot { it.billId == txId || it.paybackId == txId }
        return Merging.takeOut(ledger, txId).copy(
            txs = ledger.txs.with(tx.copy(amount = 0, foreign = tx.foreign!!.copy(source = null))),
            allocations = ledger.allocations.clean(), pausedAllocations = ledger.pausedAllocations.clean(),
        )
    }

    private fun Tx.inEuros(cents: Long, source: EuroSource) = copy(amount = if (foreign!!.amount < 0) -cents else cents, foreign = foreign.copy(source = source))
    private fun List<Tx>.with(tx: Tx) = map { if (it.id == tx.id) tx else it }
    private fun Ledger.payPalIds() = accounts.filter { it.kind == AccountKind.PAYPAL }.mapTo(HashSet()) { it.id }

    /** Whether [bank] can be PayPal collecting or paying out [tx], by its text, direction and day. */
    private fun collects(bank: Tx, tx: Tx) =
        bank.amount != 0L && bank.text.isPayPal && (bank.amount < 0) == (tx.direction < 0) && ChronoUnit.DAYS.between(tx.date, bank.date) in -2..10

    private fun isConversion(t: Tx, tx: Tx) = t.role == TxRole.NORMAL && (t.amount < 0) == (tx.direction < 0) && PayPalRows.isConversion("${t.name} ${t.purpose}")

    private fun isPlausible(tx: Tx, cents: Long): Boolean {
        val foreign = tx.foreign ?: return false
        return foreign.currency !in similar || abs(cents) * 10 in abs(foreign.amount) * 4..abs(foreign.amount) * 16
    }
}
