package de.laicai.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToLong

/** Spending per category next to what is usual; [more] is negative for less than usual. */
data class Unusual(val category: Category, val more: Long)

/** All purchases at one shop; [latest] stands for it. */
data class Shop(val latest: Entry, val spent: Long, val times: Int)

/** A payment that comes every month. */
data class Regular(
    val latest: Entry,
    /** Not there yet this month, so [latest] is last month's. */
    val due: Boolean,
    /** What it costs more than before, or less if negative, and since which month. Null without a recent change. */
    val change: Pair<Long, YearMonth>? = null,
) {
    val amount: Long get() = -latest.net
}

/** The month's spending day by day. All lists start with 0 before the first day. */
data class Pace(
    val soFar: List<Long>,
    /** The same for a usual month, or empty without earlier months. */
    val usual: List<Long>,
    /** What the month will probably end at, or null if there is nothing to go by. For a past month, what it ended at. */
    val end: Long?,
)

/**
 * The numbers behind the cards in Insights, for one [month] and only some [accounts], or all if
 * empty. Fixed costs are left out unless it says otherwise, as in the monthly limit.
 */
class Insights(private val overview: Overview, val month: YearMonth, private val accounts: Set<String> = emptySet(), private val today: LocalDate = LocalDate.now()) {
    private val byMonth: Map<YearMonth, List<Entry>> = if (accounts.isEmpty()) overview.byMonth else overview.visible.mapNotNull { it.within(accounts) }.groupBy { it.month }
    private val spending = byMonth.mapValues { (_, e) -> e.filter { it.kind == EntryKind.SPENDING } }
    private val daily = spending.mapValues { (_, e) -> e.filterNot { it.fixed || it.needsEuros } }
    private val current = month == YearMonth.from(today)

    /** Months are compared up to this day, so that a month that has only begun doesn't look cheap. */
    private val day = if (current) today.dayOfMonth else 31

    /** The first month with everything in it: a bank's file can begin in the middle of one. */
    private val firstFull: YearMonth? = byMonth.keys.minOrNull()?.let { first ->
        if (byMonth.getValue(first).minOf { it.tx.date.dayOfMonth } <= 5) first else first.plusMonths(1)
    }

    /** Up to [count] full months before this one, the latest first. */
    private fun before(count: Int): List<YearMonth> {
        val first = firstFull ?: return emptyList()
        return (1L..count).map { month.minusMonths(it) }.filter { it >= first }
    }

    private fun Map<YearMonth, List<Entry>>.inside(period: Period): List<Entry> = filterKeys { it in period }.values.flatten()

    /** The months in [period] that are over and complete, for an average that a few days can't make look cheap. */
    fun fullMonths(period: Period): List<YearMonth> {
        val first = firstFull ?: return emptyList()
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { it < YearMonth.from(today) }.filter { it in period }.toList()
    }

    /** What a month cost on average, or null without a full one. */
    fun average(period: Period): Long? = fullMonths(period).takeIf { it.isNotEmpty() }?.mean { spent(it) }

    private fun spent(m: YearMonth, until: Int = 31, category: Category? = null): Long = daily[m].orEmpty().filter { it.tx.date.dayOfMonth <= until }
        .sumOf { e -> if (category == null) -e.net else e.slices.filter { it.first.top == category }.sumOf { it.second } }

    private fun List<YearMonth>.mean(of: (YearMonth) -> Long): Long = if (isEmpty()) 0 else (sumOf(of).toDouble() / size).roundToLong()

    /** What an earlier month cost, or null without any. */
    fun average(months: Int): Long? = before(months).takeIf { it.isNotEmpty() }?.mean { spent(it) }

    /** How much more than usual was spent until this day of the month. */
    fun aboveAverage(months: Int): Long = spent(month) - before(months).mean { spent(it, day) }

    /** The main categories that differ most from usual, from the most above to the most below. */
    fun unusual(months: Int, count: Int = 4): List<Unusual> {
        val before = before(months)
        if (before.isEmpty()) return emptyList()
        return (before + month).flatMap { daily[it].orEmpty() }.flatMap { it.categories }.map { it.top }.distinct()
            .map { c -> Unusual(c, spent(month, category = c) - before.mean { spent(it, day, c) }) }
            .filter { abs(it.more) >= WORTH_SAYING }.sortedByDescending { abs(it.more) }.take(count).sortedByDescending { it.more }
    }

    /** Days left in this month, with today. */
    val daysLeft: Int get() = month.lengthOfMonth() - today.dayOfMonth + 1

    fun pace(): Pace {
        val length = month.lengthOfMonth()
        val soFar = (0..minOf(day, length)).map { spent(month, it) }.toMutableList()
        // A booking dated ahead belongs to the month as well.
        soFar[soFar.lastIndex] = spent(month)
        val before = before(6)
        if (before.isEmpty()) return Pace(soFar, emptyList(), if (current) null else soFar.last())
        // A shorter month's last day also stands for the days it doesn't have.
        val usual = (0..length).map { d -> before.mean { spent(it, if (d == length) 31 else d) } }
        return Pace(soFar, usual, if (current) soFar.last() + usual.last() - usual[soFar.lastIndex] else soFar.last())
    }

    /** What one category or subcategory cost. With fixed costs, because all of rent is one. */
    fun inCategory(category: Category, period: Period): Long =
        spending.inside(period).sumOf { e -> e.slices.filter { it.first == category || it.first.top == category }.sumOf { it.second } }

    fun shops(period: Period = Period(month), count: Int = 5): List<Shop> = shops(daily.inside(period).map { it to -it.net }).take(count)

    /** For each main category the shop that got the most of it, the largest first. */
    fun favorites(period: Period = Period(month)): List<Pair<Category, Shop>> =
        daily.inside(period).flatMap { e -> e.slices.map { (c, cents) -> c.top to (e to cents) } }.groupBy({ it.first }, { it.second })
            .mapNotNull { (c, parts) -> shops(parts).firstOrNull()?.let { c to it } }.sortedByDescending { it.second.spent }

    /** Adds up what each purchase counts for, the most expensive shop first. */
    private fun shops(purchases: List<Pair<Entry, Long>>): List<Shop> =
        purchases.groupBy { Merchants.key(it.first.tx) }.values
            // One shop can write its name in several ways, and you can give several the same name.
            .groupBy { all -> all.maxBy { it.first.tx.date }.first.title }.values.map { it.flatten() }
            .map { all -> Shop(all.maxBy { it.first.tx.date }.first, all.sumOf { it.second }, all.distinctBy { it.first.tx.id }.size) }
            .filter { it.spent > 0 }.sortedByDescending { it.spent }

    fun biggest(period: Period = Period(month), count: Int = 3): List<Entry> = daily.inside(period).filter { it.net < 0 }.sortedBy { it.net }.take(count)

    /**
     * What others paid back on the bills of this time, and on how many. Money back from the shop itself
     * is a refund and doesn't count.
     */
    fun paidBack(period: Period = Period(month)): Pair<Long, Int> {
        val bills = byMonth.inside(period).map { e -> val shop = Merchants.key(e.tx); e.paybacks.filter { Merchants.key(it.tx) != shop }.sumOf { it.amount } }.filter { it > 0 }
        return bills.sum() to bills.size
    }

    /** Payments that come every month, the largest first, with fixed costs. */
    fun regular(): List<Regular> =
        spending.filterKeys { it <= month }.values.flatten().filter { it.net < 0 }.groupBy { Merchants.key(it.tx) }.values.flatMap(::regularAt).sortedByDescending { it.amount }

    /** The regular payments at one shop. There can be several, such as a phone and the internet. */
    private fun regularAt(entries: List<Entry>): List<Regular> {
        val rows = mutableListOf<MutableList<Entry>>()
        for (e in entries.sortedBy { it.tx.date }) {
            // One payment a month each. What you marked as fixed may vary more, such as electricity.
            val row = rows.filter { it.last().month < e.month && (alike(it.last(), e) || (e.fixed && it.last().fixed)) }.minByOrNull { abs(it.last().net - e.net) }
            if (row != null) row += e else rows += mutableListOf(e)
        }
        return rows.mapNotNull { row ->
            val last = row.last()
            val recent = if (current) month.minusMonths(1) else month
            if (last.month < recent || !(last.fixed || isMonthly(row, entries))) null else Regular(last, last.month < month, change(row))
        }
    }

    private fun alike(a: Entry, b: Entry) = abs(a.net - b.net) * 4 <= abs(a.net)

    /** At least three months in a row, always around the same day, and no other purchases like it in between. */
    private fun isMonthly(row: List<Entry>, all: List<Entry>): Boolean {
        val last = row.last()
        val latest = row.takeLast(REGULAR_MONTHS)
        if (latest.size < REGULAR_MONTHS || latest.first().month != last.month.minusMonths(REGULAR_MONTHS - 1L)) return false
        val days = latest.map { it.tx.date.dayOfMonth }
        // The 30th and the 2nd are close as well.
        val apart = days.maxOf { a -> days.maxOf { b -> abs(a - b).let { minOf(it, 30 - minOf(it, 30)) } } }
        return apart <= 5 && all.count { it.month >= latest.first().month && alike(last, it) } == latest.size
    }

    /** A new price in the last half year, if it was steady before and is steady since. */
    private fun change(row: List<Entry>): Pair<Long, YearMonth>? {
        val now = row.last().net
        val old = row.dropLastWhile { it.net == now }
        if (old.size < 2 || old[old.lastIndex - 1].net != old.last().net) return null
        val since = row[old.size].month
        return if (since <= month.minusMonths(6)) null else (old.last().net - now) to since
    }

    private companion object {
        /** Cents. Less than this isn't worth a line. */
        const val WORTH_SAYING = 300
        const val REGULAR_MONTHS = 3
    }
}
