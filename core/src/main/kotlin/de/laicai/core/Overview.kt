package de.laicai.core

import java.time.YearMonth

/** A bill with paybacks larger than itself is INCOME too, although its [Tx.amount] is negative. */
enum class EntryKind {
    SPENDING, INCOME, TRANSFER;

    companion object {
        /** A bill counts as income once you got back more than it cost. Not for transfers. */
        internal fun of(tx: Tx, net: Long) = if (tx.direction < 0 && net <= 0) SPENDING else INCOME
    }
}

/** One side of a merge. For merged rows, [tx] is the one that leads. */
data class Payback(val tx: Tx, val amount: Long)

/**
 * A transaction as you see it: a bill shows only your share, a payback only what isn't merged, and
 * merged rows show as one.
 */
data class Entry(
    /** For merged rows, the one that leads. Use [gross] for the amount, not this row's own. */
    val tx: Tx,
    val kind: EntryKind,
    val title: String,
    /** Signed like the bank does it: negative for spending. Positive for a bill you got back more for than it cost. */
    val net: Long,
    /**
     * The exact one, which can be a subcategory; its [Category.top] is the main category. Received
     * money has a category for income. Of a split purchase, the largest part's; see [categories].
     */
    val category: Category,
    val fixed: Boolean,
    /** With the main category in front of a subcategory. Of a split purchase, all names. */
    val categoryName: String,
    val paybacks: List<Payback> = emptyList(),
    /** Total before any payback is taken off, signed like [net]. */
    val gross: Long = tx.amount,
    /** The rows shown as this one, lead first. Empty when it is a single transaction. */
    val parts: List<Entry> = emptyList(),
    /** Set on a row that is shown inside another one: the id of the entry to open instead. */
    val partOf: String? = null,
    /** The categories a split purchase counts toward, each with its cents of [net], as positive numbers. Empty when it isn't split. */
    val split: List<Pair<Category, Long>> = emptyList(),
) {
    /** What counts toward which category, as positive numbers: the [split], or everything toward the one category. */
    val slices: List<Pair<Category, Long>> get() = split.ifEmpty { listOf(category to if (kind == EntryKind.SPENDING) -net else net) }
    val categories: List<Category> get() = slices.map { it.first }
    /** Every bank row behind this entry, for searching and filtering. */
    val txs: List<Tx> get() = if (parts.isEmpty()) listOf(tx) else parts.map { it.tx }
    val month: YearMonth get() = YearMonth.from(tx.date)
    /** See [Tx.needsEuros]. Such a row is never merged. */
    val needsEuros: Boolean get() = tx.needsEuros
    /** Everything a search looks through. */
    internal val searched: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        "$title ${parts.joinToString(" ") { it.title }} $categoryName ${txs.joinToString(" ") { "${it.name} ${it.purpose}" }}".lowercase()
    }

    /** What of this entry belongs to [accounts]: all of it, its merged rows from there, or nothing. An empty set means every account. */
    fun within(accounts: Set<String>): Entry? {
        if (accounts.isEmpty()) return this
        val rows = parts.ifEmpty { listOf(this) }
        val own = rows.filter { it.tx.accountId in accounts }
        if (own.size == rows.size) return this
        if (own.isEmpty()) return null
        val part = own.sumOf { it.net }
        val partKind = if (kind == EntryKind.TRANSFER) kind else EntryKind.of(tx, part)
        if (partKind != kind) {
            // Without the other rows, spending can turn out to be income, or the other way round.
            val other = own.find { it.kind == partKind }?.category ?: if (partKind == EntryKind.INCOME) Category.MONEY_BACK else Category.OTHER
            return copy(kind = partKind, net = part, category = other, split = emptyList())
        }
        val shares = split.map { it.second }
        val divided = if (shares.sum() > 0) Splitting.divide(maxOf(-part, 0), shares) else shares
        return copy(net = part, split = split.map { it.first }.zip(divided))
    }
}

data class MonthSummary(
    val month: YearMonth,
    val limit: Long?,
    val spent: Long,
    val fixed: Long,
    val received: Long,
    /** All spending by main category, fixed costs included, largest first. */
    val byCategory: List<Pair<Category, Long>>,
    /** Adds up to [spent]: without fixed costs, largest first. */
    val spentByCategory: List<Pair<Category, Long>>,
    /** Adds up to [received]: by main category, largest first. */
    val receivedByCategory: List<Pair<Category, Long>> = emptyList(),
    /** Like [byCategory], [spentByCategory] and [receivedByCategory] together, but by exact category; see [parts]. */
    private val exact: Exact = Exact(),
    /** With more than one month, [month] is any month of it. */
    val span: Span = Span.MONTH,
) {
    val period: Period get() = Period(month, span)

    /** What is left of the income after everything spent, fixed costs included. */
    val net: Long get() = received - spent - fixed

    data class Exact(val all: List<Pair<Category, Long>> = emptyList(), val spent: List<Pair<Category, Long>> = emptyList(), val received: List<Pair<Category, Long>> = emptyList())

    val left: Long? get() = limit?.minus(spent)
    /** Nothing is left of the limit, or it is passed already. Every further euro is too much. */
    val limitReached: Boolean get() = left?.let { it <= 0 } == true && limit != 0L

    /**
     * The subcategories a main category's amount is made of, largest first. What is in none of them
     * is listed under the main category itself. Empty when nothing is in a subcategory.
     */
    fun parts(category: Category, withFixed: Boolean): List<Pair<Category, Long>> =
        (if (category.isIncome) exact.received else if (withFixed) exact.all else exact.spent)
            .filter { it.first.top == category }.takeIf { parts -> parts.any { it.first != category } }.orEmpty()
}

/** Tells which rows only move money between your own accounts. */
internal class Transfers(private val ledger: Ledger) {
    private val hiddenByPair = ledger.accounts.associate { it.id to it.kind }.let { kinds ->
        ledger.pairs.flatMapTo(HashSet()) { p ->
            val other = ledger.txById[p.otherId]
            if (other != null && kinds[other.accountId] != AccountKind.PAYPAL) listOf(p.bankId, p.otherId) else listOf(p.bankId)
        }
    }

    operator fun contains(tx: Tx) = tx.role == TxRole.INTERNAL || tx.id in hiddenByPair || tx.id in ledger.ownTransfers
}

/** Read-only view with everything the screens need, computed once per ledger. */
class Overview(val ledger: Ledger) {
    private val txById = ledger.txById
    private val byBill = ledger.allocations.groupBy { it.billId }
    private val byPayback = ledger.allocations.groupBy { it.paybackId }
    private val transfers = Transfers(ledger)
    /** Thousands of rows share a few categories. */
    private val fullNames = HashMap<Category, String>()

    private val groupOf = ledger.groups.flatMap { g -> g.txIds.map { it to g } }.toMap()

    private val all: List<Entry> = run {
        val rows = ledger.txs.map(::entry)
        if (groupOf.isEmpty()) return@run rows
        val single = rows.associateBy { it.tx.id }
        rows.map { e ->
            val tx = e.tx
            val group = groupOf[tx.id] ?: return@map e
            val parts = group.txIds.mapNotNull(single::get)
            when {
                parts.size < 2 -> e
                parts.first().tx.id == tx.id -> together(group, parts)
                else -> e.copy(partOf = parts.first().tx.id)
            }
        }
    }
    private val entryById = all.associateBy { it.tx.id }

    /** One entry per bank row, in the ledger's order. A group replaces its lead; its other rows have [Entry.partOf]. Without deleted ones. */
    val entries: List<Entry> = if (ledger.deleted.isEmpty()) all else all.filterNot(::isDeleted)

    /** What you deleted, to look at or bring back. */
    val deleted: List<Entry> = if (ledger.deleted.isEmpty()) emptyList() else all.filter { isDeleted(it) && it.partOf == null }

    /** The normal list: no own transfers, no rows inside a group, and no paybacks that are fully merged into bills. */
    val visible: List<Entry> = entries.filter { it.partOf == null && it.kind != EntryKind.TRANSFER && !(it.kind == EntryKind.INCOME && it.net == 0L && !it.needsEuros) }

    /** Payments in another currency that count nowhere until you say what they were in euros. */
    val withoutEuros: List<Entry> = visible.filter { it.needsEuros }

    /** Also finds deleted ones; see [isDeleted]. */
    fun entry(id: String): Entry? = entryById[id]

    fun isDeleted(e: Entry) = e.tx.id in ledger.deleted

    /** The entry this row is shown in: itself, or the group it belongs to. */
    fun shownIn(id: String): Entry? = entryById[id]?.let { e -> e.partOf?.let(entryById::get) ?: e }

    /** The bills this payback is merged into, with the amount taken off each. The opposite of [Entry.paybacks]. */
    fun mergedInto(id: String): List<Payback> {
        val ids = shownIn(id)?.txs.orEmpty().map { it.id }.toSet()
        return byShownRow(ledger.allocations.filter { it.paybackId in ids }) { it.billId }
    }
    fun pairOf(id: String): TransferPair? = ledger.pairs.find { it.bankId == id || it.otherId == id }

    fun isTransfer(tx: Tx) = tx in transfers

    internal val byMonth: Map<YearMonth, List<Entry>> = visible.groupBy { it.month }

    /** The month with the first transaction, if there is any. */
    val firstMonth: YearMonth? = byMonth.keys.minOrNull()

    /** With [accounts] set, only what they paid and received. The monthly limit is for everything together, so it is left out then. */
    fun summary(month: YearMonth, accounts: Set<String> = emptySet()): MonthSummary = summary(Period(month), accounts)

    /** The limit is monthly, so there is none for more than a month. */
    fun summary(period: Period, accounts: Set<String> = emptySet()): MonthSummary {
        val inMonth = (if (period.span == Span.MONTH) byMonth[period.month].orEmpty() else visible.filter { it.month in period }).mapNotNull { it.within(accounts) }
        val spending = inMonth.filter { it.kind == EntryKind.SPENDING }
        val income = inMonth.filter { it.kind == EntryKind.INCOME }
        val exact = MonthSummary.Exact(byCategory(spending), byCategory(spending.filterNot { it.fixed }), byCategory(income))
        return MonthSummary(
            month = period.month,
            limit = ledger.monthlyLimit.takeIf { accounts.isEmpty() && period.span == Span.MONTH },
            spent = spending.filterNot { it.fixed }.sumOf { -it.net },
            fixed = spending.filter { it.fixed }.sumOf { -it.net },
            received = income.sumOf { it.net },
            byCategory = main(exact.all),
            spentByCategory = main(exact.spent),
            receivedByCategory = main(exact.received),
            exact = exact,
            span = period.span,
        )
    }

    private fun byCategory(entries: List<Entry>) = largestFirst(entries.flatMap { it.slices })
    private fun main(exact: List<Pair<Category, Long>>) = largestFirst(exact.map { (c, cents) -> c.top to cents })
    private fun largestFirst(slices: List<Pair<Category, Long>>) = slices.groupBy({ it.first }, { it.second }).mapValues { (_, cents) -> cents.sum() }
        .filterValues { it > 0 }.toList().sortedByDescending { it.second }

    /** The one category of a row that isn't split. It depends on [kind] and not on the row's sign, so both kinds always get one of their own. */
    private fun category(tx: Tx, kind: EntryKind): Category {
        val key = tx.text.shop.key
        if (kind != EntryKind.INCOME) return ledger.current(ledger.txCategory[tx.id] ?: byRule(tx, false) ?: ledger.merchantCategory[key] ?: tx.text.guess)
        return ledger.current(ledger.txIncome[tx.id] ?: byRule(tx, true) ?: ledger.merchantIncome[key]?.takeIf { tx.direction > 0 } ?: if (tx.direction > 0) tx.text.guess else Category.MONEY_BACK)
    }

    private fun byRule(tx: Tx, income: Boolean): Category? = CategoryRules.fitting(ledger, tx, income)?.category

    private fun entry(tx: Tx): Entry {
        val merged = if (tx.amount < 0) byBill[tx.id].orEmpty() else byPayback[tx.id].orEmpty()
        val sum = merged.sumOf { it.amount }
        val net = if (tx.amount < 0) tx.amount + sum else tx.amount - sum
        val kind = if (isTransfer(tx)) EntryKind.TRANSFER else EntryKind.of(tx, net)
        val shares = shares(tx, kind)
        val category = shares.maxByOrNull { it.second }?.first ?: category(tx, kind)
        return Entry(
            tx = tx,
            kind = kind,
            title = ledger.titleOf(tx),
            net = net,
            category = category,
            categoryName = categoryName(shares, category),
            fixed = ledger.txFixed[tx.id] ?: ledger.merchantFixed[tx.text.shop.key] ?: false,
            paybacks = if (tx.amount < 0) byShownRow(merged) { it.paybackId } else emptyList(),
            split = split(shares, net),
        )
    }

    /** Nothing is left to divide of a bill that brought in more than it cost. */
    private fun shares(tx: Tx, kind: EntryKind) = if (tx.amount < 0 && kind != EntryKind.INCOME) Splitting.shares(ledger, tx.id) else emptyList()

    private fun categoryName(shares: List<Pair<Category, Long>>, category: Category) =
        if (shares.isEmpty()) fullName(category) else shares.joinToString(" + ") { fullName(it.first) }

    private fun fullName(category: Category) = fullNames.getOrPut(category) { ledger.fullNameOf(category) }

    private fun split(shares: List<Pair<Category, Long>>, net: Long): List<Pair<Category, Long>> =
        if (shares.size < 2) emptyList() else shares.map { it.first }.zip(Splitting.divide(maxOf(-net, 0), shares.map { it.second }))

    private fun together(group: TxGroup, parts: List<Entry>): Entry {
        val lead = parts.first()
        val ids = parts.map { it.tx.id }
        val names = parts.map { it.title }.distinct()
        val net = parts.sumOf { it.net }
        val kind = if (lead.kind == EntryKind.TRANSFER) lead.kind else EntryKind.of(lead.tx, net)
        val shares = shares(lead.tx, kind)
        // The whole can be income while the lead alone is spending, or the other way round.
        val category = if (kind == lead.kind) lead.category else shares.maxByOrNull { it.second }?.first ?: category(lead.tx, kind)
        return lead.copy(
            title = group.name ?: when (names.size) {
                1 -> names[0]
                2 -> "${names[0]} + ${names[1]}"
                else -> "${names[0]} + ${names.size - 1} more"
            },
            kind = kind,
            category = category,
            categoryName = categoryName(shares, category),
            net = net,
            gross = parts.sumOf { it.gross },
            paybacks = if (lead.tx.amount < 0) byShownRow(ids.flatMap { byBill[it].orEmpty() }) { it.paybackId } else emptyList(),
            parts = parts,
            split = split(shares, net),
        )
    }

    /** Adds up allocations by the entry their other side is shown in, so a group appears once. */
    private fun byShownRow(allocations: List<Allocation>, other: (Allocation) -> String): List<Payback> =
        allocations.groupBy { a -> groupOf[other(a)]?.txIds?.firstOrNull(txById::containsKey) ?: other(a) }
            .mapNotNull { (id, a) -> txById[id]?.let { Payback(it, a.sumOf { x -> x.amount }) } }
}
