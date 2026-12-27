package de.laicai.core

import kotlinx.serialization.Serializable

/** One category's part of a split purchase. Only the size of [share] compared with the others matters. */
@Serializable
data class SplitPart(val category: Category, val share: Long)

/**
 * Spreads one purchase over several categories. The parts are kept as shares and not as fixed
 * amounts, so they still add up when a payback or a merge changes what the purchase costs you.
 */
object Splitting {
    const val MAX_PARTS = 6

    /** [amounts] in cents, as they are now. Fewer than two parts means no split. */
    fun set(ledger: Ledger, txId: String, amounts: List<Pair<Category, Long>>): Ledger {
        require(amounts.all { it.second > 0 }) { "Every part needs an amount" }
        require(amounts.map { it.first }.toSet().size == amounts.size) { "Every part needs its own category" }
        if (amounts.size < 2) return remove(ledger, txId)
        return ledger.copy(splits = ledger.splits + (txId to amounts.map { (category, cents) -> SplitPart(category, cents) }))
    }

    /** The purchase goes back to the one category it had before. */
    fun remove(ledger: Ledger, txId: String): Ledger = ledger.copy(splits = ledger.splits - txId)

    /** The categories a purchase is split into now, with their shares. Empty when it isn't split. */
    internal fun shares(ledger: Ledger, txId: String): List<Pair<Category, Long>> {
        val parts = ledger.splits[txId] ?: return emptyList()
        // After a category was deleted, two parts can end up in the same one.
        return parts.filter { it.share > 0 }.groupBy { ledger.current(it.category) }.map { (c, p) -> c to p.sumOf { it.share } }
    }

    /** Divides [total] cents by [shares]. The result always adds up to [total]; leftover cents go where rounding took the most. */
    fun divide(total: Long, shares: List<Long>): List<Long> {
        val sum = shares.sumOf { it.toBigInteger() }
        require(total >= 0 && shares.all { it >= 0 } && sum.signum() > 0) { "Nothing to divide by" }
        val exact = shares.map { (it.toBigInteger() * total.toBigInteger()).divideAndRemainder(sum) }
        val cents = exact.map { it[0].toLong() }.toMutableList()
        val left = (total - cents.sum()).toInt()
        exact.indices.sortedByDescending { exact[it][1] }.take(left).forEach { cents[it]++ }
        return cents
    }

    fun evenly(total: Long, parts: Int): List<Long> = divide(total, List(parts) { 1L })
}
