package de.laicai.core

import kotlinx.serialization.Serializable

/** What a card in Insights can show, in the order they are offered. */
enum class CardKind {
    RING, NET, AVERAGE, PER_DAY, PACE, USUAL, CATEGORY, SHOPS, FAVORITES, BIGGEST, IN_OUT, REGULAR, PAID_BACK, MONTHS, INCOME, ACCOUNTS;

    /** Only useful more than once if each one can show something else. */
    val repeats: Boolean get() = this == CATEGORY

    /** What is about the days of a month says nothing about a year. */
    fun fits(span: Span): Boolean = span == Span.MONTH || (this != PER_DAY && this != PACE && this != USUAL)

    /** Can keep a time of its own, whatever is chosen for the others. */
    val hasOwnSpan: Boolean get() = this == SHOPS || this == FAVORITES || this == BIGGEST
}

/**
 * A card in Insights. The kind is saved by its name, so that a backup from a newer version with
 * kinds this one doesn't know can still be read.
 */
@Serializable
data class InsightCard(
    val type: String,
    /** How many months "usual" looks back on, for [CardKind.AVERAGE] and [CardKind.USUAL]. */
    val months: Int = 6,
    /** For [CardKind.CATEGORY]. */
    val category: Category? = null,
    /** How 0.14.1 and before saved [Span.YEAR] for [CardKind.SHOPS]. Only read; see [ownSpan]. */
    val year: Boolean = false,
    /** Only its name and its main number show. */
    val collapsed: Boolean = false,
    /** Always this much time, for cards that [CardKind.hasOwnSpan]. Null follows what is chosen for all cards. */
    val span: Span? = null,
) {
    val kind: CardKind? get() = CardKind.entries.find { it.name == type }

    val ownSpan: Span? get() = if (kind?.hasOwnSpan != true) null else span ?: Span.YEAR.takeIf { year }

    fun withSpan(span: Span?): InsightCard = copy(span = span, year = false)

    companion object {
        val MONTHS = listOf(3, 6, 12)

        fun of(kind: CardKind) = InsightCard(kind.name, category = Category.EATING_OUT.takeIf { kind == CardKind.CATEGORY }, span = Span.ALL.takeIf { kind == CardKind.FAVORITES })

        /** What Insights shows until you choose. */
        val START = listOf(CardKind.RING, CardKind.NET, CardKind.AVERAGE, CardKind.PER_DAY, CardKind.PACE, CardKind.USUAL, CardKind.FAVORITES, CardKind.MONTHS, CardKind.INCOME, CardKind.ACCOUNTS).map(::of)
    }
}

/** The chosen cards, without any that this version doesn't know. */
val Ledger.cards: List<InsightCard> get() = (insightCards ?: InsightCard.START).filter { it.kind != null }

/** Your own selection, or none again if it is the one the app starts with. */
fun Ledger.withCards(cards: List<InsightCard>): Ledger = copy(insightCards = cards.takeIf { it != InsightCard.START })
