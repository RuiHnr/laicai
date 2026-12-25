package de.laicai.core

import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Finds money that shows up in two of your accounts, so it is counted once. */
object Pairing {
    private val ownAccountHint = Regex("kreditkart|visa|umbuchung|ausgleich|übertrag|uebertrag", RegexOption.IGNORE_CASE)

    fun run(ledger: Ledger): Ledger {
        val kinds = ledger.accounts.associate { it.id to it.kind }
        val ibans = ledger.accounts.mapNotNull { it.iban }.toSet()
        val taken = ledger.pairs.flatMapTo(HashSet()) { listOf(it.bankId, it.otherId) }
        val payPal = ledger.txs.filter { kinds[it.accountId] == AccountKind.PAYPAL }
        val bank = ledger.txs.filter { kinds[it.accountId] != AccountKind.PAYPAL }
        val byExternalId = payPal.filter { it.externalId != null }.associateBy { it.externalId }
        val funded = payPal.filter { it.role == TxRole.INTERNAL }.mapNotNullTo(HashSet()) { it.relatedId }

        var result = ledger
        fun open(tx: Tx) = tx.id !in taken && tx.id !in ledger.noAutoPair && tx.id !in ledger.ownTransfers

        for (b in bank.sortedBy { it.date }) {
            if (!open(b) || !Merchants.isPayPal(b)) continue
            val near = payPal.filter { it.id !in taken && ChronoUnit.DAYS.between(it.date, b.date) in -2..10 }
            fun best(options: List<Tx>) = options.minWithOrNull(
                compareBy({ if (sameShop(b, purchaseOf(it, byExternalId))) 0 else 1 }, { abs(ChronoUnit.DAYS.between(it.date, b.date)) }),
            )
            val match = best(near.filter { it.role == TxRole.INTERNAL && it.amount == -b.amount })
                ?: best(near.filter { it.role == TxRole.NORMAL && it.amount == b.amount && b.amount < 0 && it.externalId !in funded })
                ?: continue
            result = moveDetails(result, b, purchaseOf(match, byExternalId)) ?: continue
            result = result.copy(pairs = result.pairs + TransferPair(b.id, match.id))
            taken += b.id
            taken += match.id
        }

        for (out in bank.filter { it.amount < 0 }.sortedBy { it.date }) {
            if (!open(out) || Merchants.isPayPal(out)) continue
            val hinted = out.iban in ibans || ownAccountHint.containsMatchIn(out.name + " " + out.purpose)
            if (!hinted) continue
            val match = bank.filter {
                it.accountId != out.accountId && it.amount == -out.amount && open(it) &&
                    ChronoUnit.DAYS.between(out.date, it.date) in -3..5
            }.minByOrNull { abs(ChronoUnit.DAYS.between(out.date, it.date)) } ?: continue
            if (result.allocations.any { it.billId == out.id || it.paybackId == match.id }) continue
            result = result.copy(pairs = result.pairs + TransferPair(out.id, match.id))
            taken += out.id
            taken += match.id
        }
        return result
    }

    fun unpair(ledger: Ledger, txId: String): Ledger {
        val pair = ledger.pairs.find { it.bankId == txId || it.otherId == txId } ?: return ledger
        return ledger.copy(pairs = ledger.pairs - pair, noAutoPair = ledger.noAutoPair + pair.bankId)
    }

    private fun purchaseOf(tx: Tx, byExternalId: Map<String?, Tx>): Tx? =
        if (tx.role == TxRole.NORMAL) tx else tx.relatedId?.let(byExternalId::get)

    private fun sameShop(bank: Tx, purchase: Tx?): Boolean {
        if (purchase == null) return false
        val shop = Merchants.words(purchase.name).filter { it.length > 2 }.toSet()
        return Merchants.words(bank.name + " " + bank.purpose).any { it in shop }
    }

    /**
     * Pairing hides the bank row, so paybacks and corrections already attached to it move to the
     * PayPal purchase. Returns null when there is nowhere to move paybacks to.
     */
    private fun moveDetails(ledger: Ledger, bank: Tx, purchase: Tx?): Ledger? {
        val merges = ledger.allocations.any { it.billId == bank.id || it.paybackId == bank.id }
        if (purchase == null || purchase.amount != bank.amount) return if (merges) null else ledger
        var next = ledger
        if (merges) {
            if (ledger.allocations.any { it.billId == purchase.id }) return null
            next = next.copy(allocations = next.allocations.map { if (it.billId == bank.id) it.copy(billId = purchase.id) else it })
        }
        next.txCategory[bank.id]?.let { next = next.copy(txCategory = next.txCategory - bank.id + (purchase.id to it)) }
        next.txFixed[bank.id]?.let { next = next.copy(txFixed = next.txFixed - bank.id + (purchase.id to it)) }
        return next
    }
}
