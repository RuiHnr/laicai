package de.laicai.core

import java.time.YearMonth

/** How much time the numbers cover. Saved by name with a card, so never rename one. */
enum class Span { MONTH, YEAR, ALL }

/** One month, the year [month] is in, or everything there is. */
data class Period(val month: YearMonth, val span: Span = Span.MONTH) {
    operator fun contains(m: YearMonth): Boolean = when (span) {
        Span.MONTH -> m == month
        Span.YEAR -> m.year == month.year
        Span.ALL -> true
    }

    /** The one before, or null if this is everything. */
    val previous: Period? get() = when (span) {
        Span.MONTH -> copy(month = month.minusMonths(1))
        Span.YEAR -> copy(month = month.minusYears(1))
        Span.ALL -> null
    }

    /** The one after, or null if it would begin after [now]. */
    fun next(now: YearMonth): Period? = when (span) {
        Span.MONTH -> copy(month = month.plusMonths(1)).takeIf { month < now }
        Span.YEAR -> copy(month = minOf(month.plusYears(1), now)).takeIf { month.year < now.year }
        Span.ALL -> null
    }

    /** The last month in it that has begun by [now]. */
    fun last(now: YearMonth): YearMonth = when (span) {
        Span.MONTH -> month
        Span.YEAR -> minOf(YearMonth.of(month.year, 12), now)
        Span.ALL -> now
    }
}
