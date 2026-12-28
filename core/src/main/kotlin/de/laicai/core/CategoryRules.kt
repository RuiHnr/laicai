package de.laicai.core

import kotlinx.serialization.Serializable

/** Sorts every transaction that fits its conditions into [category]. */
@Serializable
data class CategoryRule(
    val id: String,
    /** Blocks joined by "or", each a list joined by "and", like [RulePart.where]. */
    val where: List<List<Condition>>,
    /** Also says whether the rule is for spending or for received money. Null until one is chosen. */
    val category: Category? = null,
    /** Transactions this rule leaves alone. */
    val skip: Set<String> = emptySet(),
) {
    val isComplete: Boolean get() = category != null && where.isComplete
}

/**
 * Decides categories by conditions. Nothing is written to the transactions: the [Overview] asks the
 * rules every time, so changing or deleting one also changes everything it sorted before.
 *
 * What you chose for one transaction comes first, then the highest rule that fits, then what you
 * chose for a whole shop, and last what the app guesses.
 */
object CategoryRules {
    /** What a rule does, for looking at it before it is saved. */
    data class Effect(
        /** Entries that get another category than without the rule, newest first, those in [CategoryRule.skip] included. */
        val sorted: List<Sorted>,
        /** Fitting ones you sorted by hand into another category, or split. */
        val byHand: Int = 0,
        /** Fitting ones a rule higher up sorts into another category. */
        val higher: Int = 0,
    )

    /** [before] is the category without the rule. */
    data class Sorted(val entry: Entry, val before: Category)

    fun blank(ledger: Ledger): CategoryRule = CategoryRule(freeId(ledger), listOf(listOf(Condition())))

    /** Starts with everything of the same name, in the category it has now. */
    fun from(ledger: Ledger, entry: Entry): CategoryRule =
        CategoryRule(freeId(ledger), listOf(listOf(Condition(Condition.Field.NAME, text = ledger.titleOf(entry.tx)))), entry.category)

    /** Adds a rule at the top, so that it applies right away. A changed one keeps its place. */
    fun save(ledger: Ledger, rule: CategoryRule): Ledger = ledger.copy(
        categoryRules = if (ledger.categoryRules.any { it.id == rule.id }) ledger.categoryRules.map { if (it.id == rule.id) rule else it } else listOf(rule) + ledger.categoryRules,
    )

    fun delete(ledger: Ledger, id: String): Ledger = ledger.copy(categoryRules = ledger.categoryRules.filterNot { it.id == id })

    /** Puts the rules in the order of [ids], the most important one first. */
    fun order(ledger: Ledger, ids: List<String>): Ledger = ledger.copy(categoryRules = ledger.categoryRules.sortedBy { rule -> ids.indexOf(rule.id).let { if (it < 0) ids.size else it } })

    /** The highest rule that fits [tx], whatever you chose for it by hand. */
    internal fun fitting(ledger: Ledger, tx: Tx, income: Boolean): CategoryRule? {
        // A bill that brought in more than it cost says nothing about where money comes from.
        if (ledger.categoryRules.isEmpty() || (income && tx.direction <= 0)) return null
        return ledger.categoryRules.find { it.category?.isIncome == income && tx.id !in it.skip && it.where.match(ledger, tx) }
    }

    /** The rule that decided this entry's category, or null. */
    fun of(ledger: Ledger, entry: Entry): CategoryRule? = if (entry.kind == EntryKind.TRANSFER || isByHand(ledger, entry)) null else fitting(ledger, entry.tx, entry.kind == EntryKind.INCOME)

    /** Whether a choice for the whole shop decided this entry's category. */
    internal fun isByShop(ledger: Ledger, e: Entry): Boolean {
        val income = e.kind == EntryKind.INCOME
        if (e.kind == EntryKind.TRANSFER || (income && e.tx.direction <= 0) || isByHand(ledger, e)) return false
        return (if (income) ledger.merchantIncome else ledger.merchantCategory).containsKey(Merchants.key(e.tx)) && fitting(ledger, e.tx, income) == null
    }

    private fun isByHand(ledger: Ledger, e: Entry) = e.split.isNotEmpty() || (if (e.kind == EntryKind.INCOME) ledger.txIncome else ledger.txCategory).containsKey(e.tx.id)

    /** How many entries fit the conditions, in the direction of the category if there is one yet. */
    fun count(view: Overview, rule: CategoryRule): Int = view.visible.count { fits(view.ledger, rule, it) }

    private fun fits(ledger: Ledger, rule: CategoryRule, e: Entry): Boolean {
        val right = when (rule.category?.isIncome) { null -> true; true -> e.kind == EntryKind.INCOME && e.tx.direction > 0; false -> e.kind == EntryKind.SPENDING }
        return right && rule.where.match(ledger, e.tx)
    }

    /** What [rule] does. It doesn't have to be in the ledger. */
    fun effect(ledger: Ledger, rule: CategoryRule): Effect {
        if (!rule.isComplete) return Effect(emptyList())
        val to = ledger.current(rule.category!!)
        val without = Overview(delete(ledger, rule.id))
        val with = save(ledger, rule.copy(skip = emptySet()))
        val sorted = mutableListOf<Sorted>()
        var byHand = 0
        var higher = 0
        for (e in without.visible) {
            if (!fits(ledger, rule, e) || (e.split.isEmpty() && e.category == to)) continue
            if (isByHand(ledger, e)) byHand++
            else if (fitting(with, e.tx, e.kind == EntryKind.INCOME)?.id != rule.id) higher++
            else sorted += Sorted(e, e.category)
        }
        return Effect(sorted.sortedByDescending { it.entry.tx.date }, byHand, higher)
    }

    private fun freeId(ledger: Ledger): String {
        val used = ledger.categoryRules.map { it.id }.toSet()
        return generateSequence(1) { it + 1 }.map { "$ID$it" }.first { it !in used }
    }

    /** What ids start with, so that they differ from those of a [MergeRule]. */
    const val ID = "sort"
}
