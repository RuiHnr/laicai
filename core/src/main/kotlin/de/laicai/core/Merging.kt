package de.laicai.core

/**
 * Merges transactions into one. Rows in the same direction form a [TxGroup]; money going the other
 * way is taken off as an [Allocation]. Every function returns a new ledger and never gives out more of a
 * payback than there is. A bill can get back more than it cost, and then shows as money received.
 *
 * Allocations always name single rows, also inside a group, so taking a group apart needs no repair.
 */
object Merging {
    /**
     * Merges any transactions into the one with [leadId]. The rows going the same way as the lead
     * become one group. Paybacks are taken off a bill in full, even when that is more than it cost;
     * a leading payback is spread over the bills as far as they go. Rows that are already merged
     * bring everything they are merged with.
     */
    fun combine(ledger: Ledger, leadId: String, otherIds: Collection<String>, name: String? = null): Ledger {
        val byId = ledger.txs.associateBy { it.id }
        val transfers = Transfers(ledger, byId)
        /** Money between your own accounts and deleted rows aren't counted, so they can't be merged into anything. */
        fun row(id: String) = byId[id]?.takeIf { it.id !in ledger.deleted && it.amount != 0L && it !in transfers }
        val lead = row(leadId) ?: return ledger
        val others = (otherIds.toSet() - leadId).mapNotNull(::row)
        val (same, opposite) = others.partition { (it.amount < 0) == (lead.amount < 0) }

        var next = if (same.isNotEmpty()) join(ledger, leadId, same.map { it.id }, name) else if (name != null) rename(ledger, leadId, name) else ledger
        for (o in opposite) {
            next = if (lead.amount < 0) merge(next, o.id, leadId, Long.MAX_VALUE) else merge(next, leadId, o.id)
        }
        return next
    }

    /**
     * The one of [entries] that the others are best merged into: the largest bill, because friends pay
     * back the one who paid it, or without any bill the largest payment. Null when they can't be merged.
     */
    fun leadOf(entries: List<Entry>): Entry? {
        if (entries.size < 2 || entries.any { it.kind == EntryKind.TRANSFER || it.partOf != null || it.tx.amount == 0L }) return null
        // A payback that is used up already has nothing left to give.
        if (entries.any { it.tx.amount > 0 && it.net == 0L }) return null
        val (bills, received) = entries.partition { it.tx.amount < 0 }
        return bills.minByOrNull { it.gross } ?: received.maxByOrNull { it.gross }
    }

    /** Puts rows of the same direction, with the groups they are in, into the group of [leadId]. */
    internal fun join(ledger: Ledger, leadId: String, otherIds: List<String>, name: String? = null): Ledger {
        val ids = (listOf(leadId) + (listOf(leadId) + otherIds).flatMap { members(ledger, it) }).distinct()
        val old = ledger.groups.filter { g -> g.txIds.any { it in ids } }
        val title = name ?: old.find { leadId in it.txIds }?.name
        return ledger.copy(groups = ledger.groups - old.toSet() + TxGroup(ids, clean(title)))
    }

    /**
     * Merges a payback into a bill; either can be a group. An earlier merge of the same two is
     * replaced, so [amount] is the new total between them. It can be more than the bill has left.
     * Without it, as much as fits is merged.
     */
    fun merge(ledger: Ledger, paybackId: String, billId: String, amount: Long? = null): Ledger {
        val paybacks = rows(ledger, paybackId).ifEmpty { return ledger }
        val bills = rows(ledger, billId).ifEmpty { return ledger }
        require(paybacks.all { it.amount > 0 }) { "A payback is money you received" }
        require(bills.all { it.amount < 0 }) { "A bill is money you spent" }
        val rest = unmerge(ledger, paybackId, billId)
        var open = amount ?: Long.MAX_VALUE
        val added = mutableListOf<Allocation>()
        val left = paybacks.associateTo(HashMap()) { it.id to unassigned(rest, it) }
        val taken = bills.associateTo(HashMap()) { it.id to 0L }
        for (a in rest.allocations) taken[a.billId]?.let { taken[a.billId] = it + a.amount }
        for (p in paybacks) for (b in bills) {
            val cents = minOf(open, left.getValue(p.id), -b.amount - taken.getValue(b.id))
            if (cents <= 0) continue
            added += Allocation(p.id, b.id, cents)
            open -= cents
            left[p.id] = left.getValue(p.id) - cents
            taken[b.id] = taken.getValue(b.id) + cents
        }
        if (amount != null) for (p in paybacks) {
            val cents = minOf(open, left.getValue(p.id))
            if (cents <= 0) continue
            val at = added.indexOfFirst { it.paybackId == p.id && it.billId == bills[0].id }
            if (at < 0) added += Allocation(p.id, bills[0].id, cents) else added[at] = added[at].copy(amount = added[at].amount + cents)
            open -= cents
        }
        if (added.isEmpty()) return rest
        return rest.copy(allocations = rest.allocations + added, dismissed = rest.dismissed - paybacks.map { it.id }.toSet())
    }

    /** Takes a payback out of a bill again; either can be a group. */
    fun unmerge(ledger: Ledger, paybackId: String, billId: String): Ledger {
        val paybacks = members(ledger, paybackId)
        val bills = members(ledger, billId)
        return ledger.copy(allocations = ledger.allocations.filterNot { it.paybackId in paybacks && it.billId in bills })
    }

    /** How much of a payback is merged into a bill so far; either can be a group. */
    fun merged(ledger: Ledger, paybackId: String, billId: String): Long {
        val paybacks = members(ledger, paybackId)
        val bills = members(ledger, billId)
        return ledger.allocations.filter { it.paybackId in paybacks && it.billId in bills }.sumOf { it.amount }
    }

    /** Takes one row out of its group. Paybacks stay with the row they were taken off. */
    fun takeOut(ledger: Ledger, txId: String): Ledger =
        ledger.copy(groups = ledger.groups.mapNotNull { g ->
            if (txId !in g.txIds) g else g.copy(txIds = g.txIds - txId).takeIf { it.txIds.size > 1 }
        })

    /** Shows every row of the group on its own again. */
    fun split(ledger: Ledger, txId: String): Ledger = ledger.copy(groups = ledger.groups.filterNot { txId in it.txIds })

    /** An empty name goes back to the names of the merged rows. */
    fun rename(ledger: Ledger, txId: String, name: String?): Ledger =
        ledger.copy(groups = ledger.groups.map { if (txId in it.txIds) it.copy(name = clean(name)) else it })

    /**
     * Marks a row, with its whole group, as money moved between your own accounts. Its merges are
     * set aside meanwhile, because the row no longer counts, and return as far as the payback wasn't used elsewhere.
     */
    fun setOwnTransfer(ledger: Ledger, txId: String, on: Boolean): Ledger {
        val ids = members(ledger, txId).toSet()
        fun touches(a: Allocation) = a.billId in ids || a.paybackId in ids
        if (on) {
            val (paused, active) = ledger.allocations.partition(::touches)
            return ledger.copy(ownTransfers = ledger.ownTransfers + ids, allocations = active, pausedAllocations = ledger.pausedAllocations + paused)
        }
        val marked = ledger.ownTransfers - ids
        val (back, stillPaused) = ledger.pausedAllocations.partition { touches(it) && it.billId !in marked && it.paybackId !in marked }
        val byId = ledger.txs.associateBy { it.id }
        return back.fold(ledger.copy(ownTransfers = marked, pausedAllocations = stillPaused)) { l, a ->
            val payback = byId[a.paybackId] ?: return@fold l
            if (a.billId !in byId) return@fold l
            val cents = minOf(a.amount, unassigned(l, payback))
            if (cents <= 0) l else l.copy(allocations = l.allocations + a.copy(amount = cents))
        }
    }

    /** The ids shown together with this one, lead first. Just the id itself when it isn't in a group. */
    fun members(ledger: Ledger, txId: String): List<String> = ledger.groups.find { txId in it.txIds }?.txIds ?: listOf(txId)

    /** What is left of a single bill for you after paybacks, as a positive number. Negative when you got back more. */
    fun share(ledger: Ledger, bill: Tx): Long =
        -bill.amount - ledger.allocations.filter { it.billId == bill.id }.sumOf { it.amount }

    /** The part of a single payback that isn't merged into any bill yet. */
    fun unassigned(ledger: Ledger, payback: Tx): Long =
        payback.amount - ledger.allocations.filter { it.paybackId == payback.id }.sumOf { it.amount }

    private fun rows(ledger: Ledger, id: String): List<Tx> {
        val ids = members(ledger, id).toCollection(LinkedHashSet())
        val found = ledger.txs.filter { it.id in ids }.associateBy { it.id }
        return ids.mapNotNull(found::get)
    }

    private fun clean(name: String?) = name?.trim()?.ifEmpty { null }
}
