package de.laicai.core

/** Brings a ledger saved by an older version up to date. */
object Repair {
    private const val VERSION = 2

    /**
     * Version 0.2.0 and older took some of PayPal's own funding rows, such as "Allgemeine Gutschrift
     * auf Kreditkarte", for income, and could link a bank row to the wrong PayPal payment.
     */
    fun run(ledger: Ledger): Ledger {
        if (ledger.version >= VERSION) return ledger
        val payPal = ledger.accounts.filter { it.kind == AccountKind.PAYPAL }.map { it.id }.toSet()
        val wrong = ledger.txs.filter { it.accountId in payPal && it.role != PayPalRows.role(it) }.map { it.id }.toSet()
        return Pairing.redo(markInternal(ledger, wrong)).copy(version = VERSION)
    }

    /**
     * Turns rows into money between your own accounts. Merges with such a row are dropped, because
     * they took money off a bill that nobody paid back. All other merges stay.
     */
    fun markInternal(ledger: Ledger, ids: Set<String>): Ledger {
        if (ids.isEmpty()) return ledger
        fun List<Allocation>.clean() = filterNot { it.paybackId in ids || it.billId in ids }
        return ids.fold(ledger) { l, id -> Merging.takeOut(l, id) }.copy(
            txs = ledger.txs.map { if (it.id in ids) it.copy(role = TxRole.INTERNAL) else it },
            allocations = ledger.allocations.clean(),
            pausedAllocations = ledger.pausedAllocations.clean(),
            ownTransfers = ledger.ownTransfers - ids,
        )
    }
}
