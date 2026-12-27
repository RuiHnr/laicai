package de.laicai.core

import java.time.LocalDate
import java.time.YearMonth

/** What a closer look at one month shows. For the running month, [before] only goes as far as today does in this one. */
data class MonthFacts(
    val summary: MonthSummary,
    /** What the month before had cost, or null when there was nothing. */
    val before: Long?,
    /** Whether [before] stops at the same day of the month, because this month isn't over. */
    val soFar: Boolean,
    /** What was spent on an average day. */
    val perDay: Long,
    /** Days that are left, today included, or null when the month is over. */
    val daysLeft: Int?,
    /** The most expensive ones, largest first. */
    val largest: List<Entry>,
) {
    /** What can be spent on each day that is left. Null without a limit, and when nothing is left. */
    val leftPerDay: Long? get() = daysLeft?.let { days -> summary.left?.takeIf { it > 0 }?.div(days) }
}

/** What a closer look at one category in one month shows. */
data class CategoryFacts(
    val amount: Long,
    val count: Int,
    val before: Long?,
    val soFar: Boolean,
    /** What the category costs in a usual month: the average of up to six months before this one. */
    val usual: Long?,
    val largest: List<Pair<Entry, Long>>,
)

/** Everything from one shop or person that went the same way. */
data class MerchantFacts(val count: Int, val total: Long, val average: Long, val first: LocalDate)

private const val USUAL_MONTHS = 6L
private const val LARGEST = 3

fun Overview.monthFacts(month: YearMonth, accounts: Set<String> = emptySet(), today: LocalDate = LocalDate.now()): MonthFacts {
    val running = month == YearMonth.from(today)
    val filter = EntryFilter(accounts = accounts, direction = EntryFilter.Direction.SPENT, fixed = false)
    val rows = visible.filter { it.month == month && filter.matches(it) }
    val summary = summary(month, accounts)
    val days = if (running) today.dayOfMonth else month.lengthOfMonth()
    return MonthFacts(
        summary = summary,
        before = before(month, filter, today),
        soFar = running,
        perDay = summary.spent / days,
        daysLeft = if (running) month.lengthOfMonth() - today.dayOfMonth + 1 else null,
        largest = rows.sortedBy(filter::amount).take(LARGEST),
    )
}

fun Overview.categoryFacts(category: Category, month: YearMonth, accounts: Set<String> = emptySet(), withFixed: Boolean = true, today: LocalDate = LocalDate.now()): CategoryFacts {
    val filter = EntryFilter(
        accounts = accounts, categories = setOf(category), fixed = if (withFixed || category.isIncome) null else false,
        direction = if (category.isIncome) EntryFilter.Direction.RECEIVED else EntryFilter.Direction.SPENT,
    )
    val all = visible.filter(filter::matches)
    val rows = all.filter { it.month == month }
    val start = maxOf(firstMonth ?: month, month.minusMonths(USUAL_MONTHS))
    val months = java.time.temporal.ChronoUnit.MONTHS.between(start, month)
    val earlier = all.filter { it.month >= start && it.month < month }
    return CategoryFacts(
        amount = sum(rows, filter),
        count = rows.size,
        before = before(month, filter, today),
        soFar = month == YearMonth.from(today),
        usual = if (months > 0) (sum(earlier, filter) / months).takeIf { it > 0 } else null,
        largest = rows.map { it to filter.amount(it) }.sortedByDescending { kotlin.math.abs(it.second) }.take(LARGEST),
    )
}

/** Null when it is the only one, because then there is nothing to say. */
fun Overview.merchantFacts(entry: Entry): MerchantFacts? {
    val rows = sameMerchant(entry)
    if (rows.size < 2 || entry.kind == EntryKind.TRANSFER) return null
    val total = rows.sumOf { kotlin.math.abs(it.net) }
    return MerchantFacts(rows.size, total, total / rows.size, rows.minOf { it.tx.date })
}

/** Everything from the same shop or person that went the same way, this one included. */
fun Overview.sameMerchant(entry: Entry): List<Entry> {
    val key = Overview.key(entry.tx)
    return entries.filter { it.kind == entry.kind && Overview.key(it.tx) == key }
}

/** What matched in the month before. In the running month only up to the same day, or the comparison would always look good. */
private fun Overview.before(month: YearMonth, filter: EntryFilter, today: LocalDate): Long? {
    val last = month.minusMonths(1)
    val until = if (month == YearMonth.from(today)) minOf(today.dayOfMonth, last.lengthOfMonth()) else last.lengthOfMonth()
    if ((firstMonth ?: return null) > last) return null
    return sum(visible.filter { it.month == last && it.tx.date.dayOfMonth <= until && filter.matches(it) }, filter)
}

private fun sum(entries: List<Entry>, filter: EntryFilter) = kotlin.math.abs(entries.sumOf(filter::amount))
