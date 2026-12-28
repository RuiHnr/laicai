package de.laicai.core

import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Finds money that shows up in two of your accounts, so it is counted once. */
object Pairing {
    private val ownAccountHint = Regex("kreditkart|visa|umbuchung|ausgleich|übertrag|uebertrag", RegexOption.IGNORE_CASE)

    /** PayPal's "pay after 30 days" is collected from the bank about this much later at most. */
    private const val CREDIT_DAYS = 45L

    fun run(ledger: Ledger): Ledger {
        val kinds = ledger.accounts.associate { it.id to it.kind }
        val ibans = ledger.accounts.mapNotNull { it.iban }.toSet()
        val taken = ledger.pairs.flatMapTo(HashSet()) { listOf(it.bankId, it.otherId) }
        val payPal = ledger.txs.filter { kinds[it.accountId] == AccountKind.PAYPAL }
        val bank = ledger.txs.filter { kinds[it.accountId] != AccountKind.PAYPAL }
        val payPalBySize = payPal.groupBy { abs(it.amount) }
        val bankByAmount = bank.groupBy { it.amount }
        val byExternalId = payPal.filter { it.externalId != null }.associateBy { it.externalId }
        val funded = payPal.filter { it.role == TxRole.INTERNAL && it.amount > 0 }.mapNotNullTo(HashSet()) { it.relatedId }

        var result = ledger
        fun open(tx: Tx) = tx.id !in taken && tx.id !in ledger.noAutoPair && tx.id !in ledger.ownTransfers

        /** How a PayPal row can stand for the same money as [b], lower is surer. Null when it can't. */
        fun fit(b: Tx, p: Tx): Int? {
            val days = ChronoUnit.DAYS.between(p.date, b.date)
            val near = days in -2..10
            return when {
                p.id in taken -> null
                // Its purchase was linked before PayPal listed where the money came from.
                p.role == TxRole.INTERNAL && p.amount > 0 && purchaseOf(p, byExternalId)?.id in taken -> null
                p.role == TxRole.INTERNAL && p.amount == -b.amount ->
                    if (near) 0 else if (PayPalRows.isCredit(p) && days in 0..CREDIT_DAYS) 3 else null
                !near || p.amount != b.amount || b.amount >= 0 -> null
                p.role == TxRole.NORMAL -> if (p.externalId in funded) null else 1
                PayPalRows.isRepayment(p) -> 2
                else -> null
            }
        }

        for ((b, p) in OtherCurrencies.sure(result, bank.filter(::open), payPal.filter { it.id !in taken })) {
            result = OtherCurrencies.link(result, b, p) ?: continue
            taken += b.id
            taken += p.id
        }

        // Rows that name the same shop go first, so an equal amount elsewhere can't take their place.
        val collected = bank.filter { it.text.isPayPal && abs(it.amount) in payPalBySize }.sortedBy { it.date }
        for (sameShopOnly in listOf(true, false)) for (b in collected) {
            if (!open(b)) continue
            val match = payPalBySize.getValue(abs(b.amount)).mapNotNull { p -> fit(b, p)?.let { p to it } }
                .filter { (p, _) -> !sameShopOnly || sameShop(b, purchaseOf(p, byExternalId)) }
                .minWithOrNull(compareBy({ it.second }, { abs(ChronoUnit.DAYS.between(it.first.date, b.date)) }))?.first ?: continue
            result = moveDetails(result, b, purchaseOf(match, byExternalId)) ?: continue
            result = result.copy(pairs = result.pairs + TransferPair(b.id, match.id))
            taken += b.id
            taken += match.id
        }

        for (out in bank.filter { it.amount < 0 }.sortedBy { it.date }) {
            if (-out.amount !in bankByAmount || !open(out) || out.text.isPayPal) continue
            val hinted = out.iban in ibans || ownAccountHint.containsMatchIn(out.name + " " + out.purpose)
            if (!hinted) continue
            val match = bankByAmount.getValue(-out.amount).filter {
                it.accountId != out.accountId && open(it) &&
                    ChronoUnit.DAYS.between(out.date, it.date) in -3..5
            }.minByOrNull { abs(ChronoUnit.DAYS.between(out.date, it.date)) } ?: continue
            if (result.allocations.any { it.billId == out.id || it.paybackId == match.id }) continue
            if (result.groups.any { out.id in it.txIds || match.id in it.txIds }) continue
            result = result.copy(pairs = result.pairs + TransferPair(out.id, match.id))
            taken += out.id
            taken += match.id
        }
        return result
    }

    /**
     * Links all PayPal payments afresh. Categories and merges already sit on the PayPal side, so they
     * stay where they are. A link that isn't found again is kept, unless one of its rows is used now.
     */
    internal fun redo(ledger: Ledger): Ledger {
        val payPal = ledger.accounts.filter { it.kind == AccountKind.PAYPAL }.map { it.id }.toSet()
        val payPalTxs = ledger.txs.filter { it.accountId in payPal }.associateBy { it.id }
        val byExternalId = payPalTxs.values.filter { it.externalId != null }.associateBy { it.externalId }
        fun rows(pair: TransferPair) = listOfNotNull(pair.bankId, pair.otherId, payPalTxs[pair.otherId]?.let { purchaseOf(it, byExternalId) }?.id)
        val (old, others) = ledger.pairs.partition { it.otherId in payPalTxs }
        val fresh = run(ledger.copy(pairs = others))
        val used = fresh.pairs.flatMapTo(HashSet(), ::rows)
        return fresh.copy(pairs = fresh.pairs + old.filter { pair -> rows(pair).none { it in used } })
    }

    fun unpair(ledger: Ledger, txId: String): Ledger {
        val pair = ledger.pairs.find { it.bankId == txId || it.otherId == txId } ?: return ledger
        return OtherCurrencies.forgetBank(ledger.copy(pairs = ledger.pairs - pair, noAutoPair = ledger.noAutoPair + pair.bankId), pair.otherId)
    }

    private fun purchaseOf(tx: Tx, byExternalId: Map<String?, Tx>): Tx? =
        if (tx.role == TxRole.NORMAL) tx else tx.relatedId?.let(byExternalId::get)

    private val payPalsOwnName = setOf("paypal", "europe")

    /** Card statements run words together and cut long names short, as in "PAYPAL *KFCBERLI". */
    internal fun sameShop(bank: Tx, purchase: Tx?): Boolean {
        if (purchase == null) return false
        val name = Merchants.nameWords(purchase.name).filter { it !in payPalsOwnName }
        val shop = name.filter { it.length > 2 } + name.joinToString("")
        return (bank.text.bankWords + bank.text.purposeWords).any { w ->
            shop.any { it == w || (minOf(it.length, w.length) >= 4 && (it.startsWith(w) || w.startsWith(it))) }
        }
    }

    /**
     * Pairing hides the bank row, so merges and corrections already attached to it move to the
     * PayPal purchase. Returns null when there is nowhere to move merges to.
     */
    internal fun moveDetails(ledger: Ledger, bank: Tx, purchase: Tx?): Ledger? {
        val group = ledger.groups.find { bank.id in it.txIds }
        val merges = group != null || ledger.allocations.any { it.billId == bank.id || it.paybackId == bank.id }
        if (purchase == null || purchase.amount != bank.amount) return if (merges) null else ledger
        var next = ledger
        if (merges) {
            if (ledger.allocations.any { it.billId == purchase.id }) return null
            fun move(all: List<Allocation>) = all.map { if (it.billId == bank.id) it.copy(billId = purchase.id) else it }
            next = next.copy(allocations = move(next.allocations), pausedAllocations = move(next.pausedAllocations))
        }
        if (group != null) {
            if (ledger.groups.any { purchase.id in it.txIds }) return null
            next = next.copy(groups = next.groups.map { g -> g.copy(txIds = g.txIds.map { if (it == bank.id) purchase.id else it }) })
        }
        next.txCategory[bank.id]?.let { next = next.copy(txCategory = next.txCategory - bank.id + (purchase.id to it)) }
        next.splits[bank.id]?.let { next = next.copy(splits = next.splits - bank.id + (purchase.id to it)) }
        if (bank.id in next.deleted) next = next.copy(deleted = next.deleted - bank.id + purchase.id)
        next.txFixed[bank.id]?.let { next = next.copy(txFixed = next.txFixed - bank.id + (purchase.id to it)) }
        return next
    }
}
