package de.laicai.core

import java.time.YearMonth

enum class EntryKind { SPENDING, INCOME, TRANSFER }

data class Payback(val tx: Tx, val amount: Long)

/** A transaction as you see it: a bill shows only your share, a payback only what isn't merged. */
data class Entry(
    val tx: Tx,
    val kind: EntryKind,
    val title: String,
    /** Signed like the bank does it: negative for spending. */
    val net: Long,
    val category: Category,
    val fixed: Boolean,
    val paybacks: List<Payback> = emptyList(),
) {
    val month: YearMonth get() = YearMonth.from(tx.date)
}

data class MonthSummary(
    val month: YearMonth,
    val limit: Long?,
    val spent: Long,
    val fixed: Long,
    val received: Long,
    val byCategory: List<Pair<Category, Long>>,
) {
    val left: Long? get() = limit?.minus(spent)
}

/** Read-only view with everything the screens need, computed once per ledger. */
class Overview(val ledger: Ledger) {
    private val txById = ledger.txs.associateBy { it.id }
    private val byBill = ledger.allocations.groupBy { it.billId }
    private val byPayback = ledger.allocations.groupBy { it.paybackId }
    private val kinds = ledger.accounts.associate { it.id to it.kind }
    private val hiddenByPair = ledger.pairs.flatMapTo(HashSet()) { p ->
        val other = txById[p.otherId]
        if (other != null && kinds[other.accountId] != AccountKind.PAYPAL) listOf(p.bankId, p.otherId) else listOf(p.bankId)
    }

    val entries: List<Entry> = ledger.txs.map(::entry)
    private val entryById = entries.associateBy { it.tx.id }

    /** The normal list: no own transfers, and no paybacks that are fully merged into bills. */
    val visible: List<Entry> = entries.filter { it.kind != EntryKind.TRANSFER && !(it.kind == EntryKind.INCOME && it.net == 0L) }

    fun entry(id: String): Entry? = entryById[id]
    fun pairOf(id: String): TransferPair? = ledger.pairs.find { it.bankId == id || it.otherId == id }

    fun isTransfer(tx: Tx) = tx.role == TxRole.INTERNAL || tx.id in hiddenByPair || tx.id in ledger.ownTransfers

    fun summary(month: YearMonth): MonthSummary {
        val inMonth = visible.filter { it.month == month }
        val spending = inMonth.filter { it.kind == EntryKind.SPENDING }
        return MonthSummary(
            month = month,
            limit = ledger.monthlyLimit,
            spent = spending.filterNot { it.fixed }.sumOf { -it.net },
            fixed = spending.filter { it.fixed }.sumOf { -it.net },
            received = inMonth.filter { it.kind == EntryKind.INCOME }.sumOf { it.net },
            byCategory = spending.groupBy { it.category }.mapValues { (_, e) -> e.sumOf { -it.net } }
                .filterValues { it > 0 }.toList().sortedByDescending { it.second },
        )
    }

    private fun entry(tx: Tx): Entry {
        val (key, title, guess) = read(tx)
        val merged = if (tx.amount < 0) byBill[tx.id].orEmpty() else byPayback[tx.id].orEmpty()
        val sum = merged.sumOf { it.amount }
        return Entry(
            tx = tx,
            kind = if (isTransfer(tx)) EntryKind.TRANSFER else if (tx.amount < 0) EntryKind.SPENDING else EntryKind.INCOME,
            title = title,
            net = if (tx.amount < 0) tx.amount + sum else tx.amount - sum,
            category = ledger.txCategory[tx.id] ?: ledger.merchantCategory[key] ?: guess,
            fixed = ledger.txFixed[tx.id] ?: ledger.merchantFixed[key] ?: false,
            paybacks = if (tx.amount < 0) merged.mapNotNull { a -> txById[a.paybackId]?.let { Payback(it, a.amount) } } else emptyList(),
        )
    }

    private data class Reading(val key: String, val title: String, val guess: Category)

    private companion object {
        /** Reading names is the slow part, and a transaction's text never changes. */
        val readings = java.util.concurrent.ConcurrentHashMap<Tx, Reading>()
        fun read(tx: Tx) = readings.getOrPut(tx) { Reading(Merchants.key(tx), Merchants.displayName(tx), Categorizer.guess(tx)) }
    }
}
