package de.laicai.core

import java.time.LocalDate
import java.time.YearMonth

/** What a closer look at one month, one year or everything shows. While it is running, [before] only goes as far as today does in this one. */
data class MonthFacts(
    val summary: MonthSummary,
    /** What the month or year before had cost, or null when there was nothing to compare with. */
    val before: Long?,
    /** Whether [before] stops at the same day, because this month or year isn't over. */
    val soFar: Boolean,
    /** What was spent on an average day, only for a month. */
    val perDay: Long?,
    /** What was spent in an average full month, only for more than one. */
    val perMonth: Long?,
    /** Days that are left, today included, only for a month that isn't over. */
    val daysLeft: Int?,
    /** The most expensive ones, largest first. */
    val largest: List<Entry>,
) {
    /** What can be spent on each day that is left. Null without a limit, and when nothing is left. */
    val leftPerDay: Long? get() = daysLeft?.let { days -> summary.left?.takeIf { it > 0 }?.div(days) }
}

/** What a closer look at one category shows. */
data class CategoryFacts(
    val amount: Long,
    val count: Int,
    val before: Long?,
    val soFar: Boolean,
    /** What the category costs in a usual month: the average of up to six months before this one. Only for a month. */
    val usual: Long?,
    val largest: List<Pair<Entry, Long>>,
)

/** Everything from one shop or person that went the same way. */
data class MerchantFacts(val count: Int, val total: Long, val average: Long, val first: LocalDate)

private const val USUAL_MONTHS = 6L
private const val LARGEST = 3

fun Overview.monthFacts(period: Period, accounts: Set<String> = emptySet(), today: LocalDate = LocalDate.now()): MonthFacts {
    val month = period.month
    val single = period.span == Span.MONTH
    val running = YearMonth.from(today) in period
    val filter = EntryFilter(accounts = accounts, direction = EntryFilter.Direction.SPENT, fixed = false)
    val rows = visible.filter { it.month in period && filter.matches(it) }
    val summary = summary(period, accounts)
    val days = if (running) today.dayOfMonth else month.lengthOfMonth()
    return MonthFacts(
        summary = summary,
        before = before(period, filter, today),
        soFar = running,
        perDay = if (single) summary.spent / days else null,
        perMonth = if (single) null else Insights(this, month, accounts, today).average(period),
        daysLeft = if (running && single) month.lengthOfMonth() - today.dayOfMonth + 1 else null,
        largest = rows.filterNot { it.needsEuros }.sortedBy(filter::amount).take(LARGEST),
    )
}

fun Overview.categoryFacts(category: Category, period: Period, accounts: Set<String> = emptySet(), withFixed: Boolean = true, today: LocalDate = LocalDate.now()): CategoryFacts {
    val month = period.month
    val filter = EntryFilter(
        accounts = accounts, categories = setOf(category), fixed = if (withFixed || category.isIncome) null else false,
        direction = if (category.isIncome) EntryFilter.Direction.RECEIVED else EntryFilter.Direction.SPENT,
    )
    val all = visible.filter(filter::matches)
    val rows = all.filter { it.month in period }
    val start = maxOf(firstMonth ?: month, month.minusMonths(USUAL_MONTHS))
    val months = java.time.temporal.ChronoUnit.MONTHS.between(start, month)
    val earlier = all.filter { it.month >= start && it.month < month }
    return CategoryFacts(
        amount = sum(rows, filter),
        // One without euros would make the average look cheap.
        count = rows.count { !it.needsEuros },
        before = before(period, filter, today),
        soFar = YearMonth.from(today) in period,
        usual = if (months > 0 && period.span == Span.MONTH) (sum(earlier, filter) / months).takeIf { it > 0 } else null,
        largest = rows.filterNot { it.needsEuros }.map { it to filter.amount(it) }.sortedByDescending { kotlin.math.abs(it.second) }.take(LARGEST),
    )
}

/** Null when it is the only one, because then there is nothing to say. */
fun Overview.merchantFacts(entry: Entry): MerchantFacts? {
    // One without euros would make the average look cheap.
    val rows = sameMerchant(entry).filterNot { it.needsEuros }
    if (rows.size < 2 || entry.kind == EntryKind.TRANSFER) return null
    val total = rows.sumOf { kotlin.math.abs(it.net) }
    return MerchantFacts(rows.size, total, total / rows.size, rows.minOf { it.tx.date })
}

/** Everything from the same shop or person that went the same way, this one included. */
fun Overview.sameMerchant(entry: Entry): List<Entry> {
    val key = Merchants.key(entry.tx)
    return entries.filter { it.kind == entry.kind && Merchants.key(it.tx) == key }
}

/** What matched in the month or year before. While this one is running only up to the same day, or the comparison would always look good. */
private fun Overview.before(period: Period, filter: EntryFilter, today: LocalDate): Long? {
    val before = period.previous ?: return null
    val start = if (before.span == Span.YEAR) YearMonth.of(before.month.year, 1) else before.month
    if ((firstMonth ?: return null) > start) return null
    val until = if (YearMonth.from(today) !in period) LocalDate.MAX else if (before.span == Span.YEAR) today.minusYears(1) else today.minusMonths(1)
    return sum(visible.filter { it.month in before && it.tx.date <= until && filter.matches(it) }, filter)
}

private fun sum(entries: List<Entry>, filter: EntryFilter) = kotlin.math.abs(entries.sumOf(filter::amount))
