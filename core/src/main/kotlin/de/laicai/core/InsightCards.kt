package de.laicai.core

import kotlinx.serialization.Serializable

/** What a card in Insights can show, in the order they are offered. */
enum class CardKind {
    RING, NET, AVERAGE, PER_DAY, PACE, USUAL, CATEGORY, SHOPS, BIGGEST, IN_OUT, REGULAR, PAID_BACK, MONTHS, INCOME, ACCOUNTS;

    /** Only useful more than once if each one can show something else. */
    val repeats: Boolean get() = this == CATEGORY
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
    /** For [CardKind.SHOPS]: the whole year instead of one month. */
    val year: Boolean = false,
    /** Only its name and its main number show. */
    val collapsed: Boolean = false,
) {
    val kind: CardKind? get() = CardKind.entries.find { it.name == type }

    companion object {
        val MONTHS = listOf(3, 6, 12)

        fun of(kind: CardKind) = InsightCard(kind.name, category = Category.EATING_OUT.takeIf { kind == CardKind.CATEGORY })

        /** What Insights shows until you choose. */
        val START = listOf(CardKind.RING, CardKind.NET, CardKind.AVERAGE, CardKind.PER_DAY, CardKind.PACE, CardKind.USUAL, CardKind.MONTHS, CardKind.INCOME, CardKind.ACCOUNTS).map(::of)
    }
}

/** The chosen cards, without any that this version doesn't know. */
val Ledger.cards: List<InsightCard> get() = (insightCards ?: InsightCard.START).filter { it.kind != null }

/** Your own selection, or none again if it is the one the app starts with. */
fun Ledger.withCards(cards: List<InsightCard>): Ledger = copy(insightCards = cards.takeIf { it != InsightCard.START })
