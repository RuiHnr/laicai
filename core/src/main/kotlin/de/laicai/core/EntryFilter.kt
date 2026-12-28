package de.laicai.core

/** What the transactions list shows. Empty sets and nulls mean "don't care"; everything set must match. */
data class EntryFilter(
    val query: String = "",
    val accounts: Set<String> = emptySet(),
    /** A main category also stands for its subcategories. */
    val categories: Set<Category> = emptySet(),
    val direction: Direction = Direction.ALL,
    val fixed: Boolean? = null,
    val mergedOnly: Boolean = false,
    /** Cents, compared with the size of what the row shows, whichever way the money went. */
    val min: Long? = null,
    val max: Long? = null,
    /** How much time around the month in view. The list picks the rows, because only it knows that month. */
    val span: Span = Span.MONTH,
) {
    enum class Direction { ALL, SPENT, RECEIVED }

    /** How many filters of the filter sheet are on. The search and the icons above the list show themselves. */
    val hiddenCount: Int
        get() = listOf(direction != Direction.ALL, fixed != null, mergedOnly, min != null, max != null).count { it }

    val isEmpty: Boolean get() = this == EntryFilter()

    /** What a row shows, signed like [Entry.net]: only the part from the chosen accounts and, of a split purchase, in the chosen categories. */
    fun amount(e: Entry): Long {
        val own = e.within(accounts) ?: return 0
        return if (categories.isEmpty() || own.kind != EntryKind.SPENDING) own.net else -own.slices.filter { has(it.first) }.sumOf { it.second }
    }

    private fun has(category: Category) = category in categories || category.top in categories

    fun matches(e: Entry): Boolean {
        val size = kotlin.math.abs(amount(e))
        return (accounts.isEmpty() || e.txs.any { it.accountId in accounts }) &&
            // What a transfer was for doesn't count, so a category only shows spending and received money.
            (categories.isEmpty() || (e.kind != EntryKind.TRANSFER && e.categories.any(::has))) &&
            (direction == Direction.ALL || (direction == Direction.SPENT) == (if (e.kind == EntryKind.TRANSFER) e.tx.amount < 0 else e.kind == EntryKind.SPENDING)) &&
            (fixed == null || (e.kind == EntryKind.SPENDING && e.fixed == fixed)) &&
            (!mergedOnly || e.paybacks.isNotEmpty() || e.parts.isNotEmpty()) &&
            (min == null || size >= min) && (max == null || size <= max) &&
            textMatches(e)
    }

    private fun textMatches(e: Entry): Boolean {
        val words = words()
        if (words.isEmpty()) return true
        val text = "${e.title} ${e.parts.joinToString(" ") { it.title }} ${e.categoryName} ${e.txs.joinToString(" ") { "${it.name} ${it.purpose}" }}".lowercase()
        return words.all { it in text }
    }

    private fun words() = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
}

fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item
