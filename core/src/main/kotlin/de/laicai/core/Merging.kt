package de.laicai.core

/** Merges paybacks into bills. Every function returns a new ledger and never exceeds either amount. */
object Merging {
    fun merge(ledger: Ledger, paybackId: String, billId: String, amount: Long? = null): Ledger {
        val payback = ledger.txs.find { it.id == paybackId } ?: return ledger
        val bill = ledger.txs.find { it.id == billId } ?: return ledger
        require(payback.amount > 0) { "A payback is money you received" }
        require(bill.amount < 0) { "A bill is money you spent" }
        val rest = ledger.copy(allocations = ledger.allocations.filterNot { it.paybackId == paybackId && it.billId == billId })
        val possible = minOf(unassigned(rest, payback), share(rest, bill))
        val cents = minOf(amount ?: possible, possible)
        if (cents <= 0) return rest
        return rest.copy(
            allocations = rest.allocations + Allocation(paybackId, billId, cents),
            dismissed = rest.dismissed - paybackId,
        )
    }

    fun unmerge(ledger: Ledger, paybackId: String, billId: String): Ledger =
        ledger.copy(allocations = ledger.allocations.filterNot { it.paybackId == paybackId && it.billId == billId })

    /** What is left of a bill for you after paybacks, as a positive number. */
    fun share(ledger: Ledger, bill: Tx): Long =
        -bill.amount - ledger.allocations.filter { it.billId == bill.id }.sumOf { it.amount }

    /** The part of a payback that isn't merged into any bill yet. */
    fun unassigned(ledger: Ledger, payback: Tx): Long =
        payback.amount - ledger.allocations.filter { it.paybackId == payback.id }.sumOf { it.amount }
}
