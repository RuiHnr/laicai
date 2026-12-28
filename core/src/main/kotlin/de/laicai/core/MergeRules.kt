package de.laicai.core

import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** One of the transactions a [MergeRule] looks for, described by the one it was made from. */
@Serializable
data class RulePart(
    /** [Merchants.key] of the sender or shop. */
    val key: String,
    /** How it is called on screen. */
    val title: String,
    /** Signed like the bank does it. The direction must match; the size only helps to pick the right one. */
    val amount: Long,
    /** How many days after the first part it comes. Negative when it comes before. */
    val days: Int = 0,
    /** Tells it apart from another part with the same [key], such as rent and electricity paid to one landlord. */
    val words: Set<String> = emptySet(),
    /** Set for a payback of which only this much belongs to the bill. */
    val most: Long? = null,
    /**
     * Your own conditions, which then decide alone and [key], [days] and [words] don't matter: blocks
     * joined by "or", each a list joined by "and".
     */
    val where: List<List<Condition>>? = null,
)

/** Merges the same transactions again every time they come. The first part leads, like in a [TxGroup]. */
@Serializable
data class MergeRule(
    val id: String,
    val parts: List<RulePart>,
    val name: String? = null,
    /** Transactions you took out of a merge again, which this rule leaves alone. */
    val skip: Set<String> = emptySet(),
    /** Set for rules with conditions of their own, see [RulePart.where]. */
    val timing: Timing? = null,
) {
    /** Made in Settings from conditions, not from an earlier merge. */
    val isCustom: Boolean get() = timing != null

    /** False while conditions are missing. A single part is enough to merge everything that fits it. */
    val isComplete: Boolean
        get() = if (timing == null) parts.size >= 2
        else parts.size >= (if (timing.all) 1 else 2) && (timing.span != Timing.Span.DAYS || timing.days in 1..MAX_DAYS) &&
            parts.all { it.where.orEmpty().isComplete }

    companion object {
        const val MAX_DAYS = 366
        const val MAX_PARTS = 6
    }
}

/** What a rule would merge: [otherIds] into the entry that shows [leadId]. */
data class RuleMatch(val leadId: String, val otherIds: List<String>)

/**
 * Finds the transactions a [MergeRule] stands for and merges them. Anything merged by hand stays as
 * it is; a rule only adds what is missing.
 */
object MergeRules {
    /** Weekends, holidays and slow banks move a payment by some days. Below half a month, so that months don't mix. */
    private const val TOLERANCE = 14L

    /** Counts like this many days when the amount is off, so that among several the usual one is taken. */
    private const val OTHER_AMOUNT = 10L

    private val months = setOf(
        "januar", "februar", "märz", "maerz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember",
        "january", "february", "march", "may", "june", "july", "october", "december",
        "jan", "feb", "mär", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "okt", "oct", "nov", "dez", "dec",
    )

    /**
     * Makes a rule from transactions that are merged already. [txId] is any row of the bill's side.
     * Null when it isn't merged with anything. The rule isn't in the ledger yet.
     */
    fun from(ledger: Ledger, txId: String): MergeRule? {
        val byId = ledger.txs.associateBy { it.id }
        val group = Merging.members(ledger, txId)
        val allocated = ledger.allocations.filter { it.billId in group }.groupBy({ it.paybackId }, { it.amount })
        val rows = (group + allocated.keys).mapNotNull(byId::get)
        if (rows.size < 2) return null
        val lead = rows.first()
        val parts = rows.map { tx ->
            val rivals = rows.filter { it.id != tx.id && Merchants.key(it) == Merchants.key(tx) && (it.amount < 0) == (tx.amount < 0) }
            val merged = allocated[tx.id]?.sum()
            RulePart(
                key = Merchants.key(tx), title = ledger.titleOf(tx), amount = tx.amount,
                days = ChronoUnit.DAYS.between(lead.date, tx.date).toInt(),
                words = if (rivals.isEmpty()) emptySet() else words(tx) - rivals.flatMap(::words).toSet(),
                most = merged?.takeIf { it < tx.amount },
            )
        }
        return MergeRule(freeId(ledger), parts, ledger.groups.find { txId in it.txIds }?.name)
    }

    /** An empty rule to fill in: two transactions in the same month. */
    fun blank(ledger: Ledger): MergeRule = MergeRule(freeId(ledger), List(2) { blankPart() }, timing = Timing())
    fun blankPart(): RulePart = RulePart("", "", 0, where = listOf(listOf(Condition())))

    /** The same rule written as conditions, so that they can be changed. */
    fun asConditions(ledger: Ledger, rule: MergeRule): MergeRule {
        if (rule.isCustom) return rule
        val parts = rule.parts.map { p ->
            val rivals = rule.parts.any { it !== p && it.key == p.key && (it.amount < 0) == (p.amount < 0) }
            val conditions = listOfNotNull(
                Condition(Condition.Field.NAME, text = ledger.merchantNames[p.key] ?: p.title),
                Condition(Condition.Field.DIRECTION, text = if (p.amount < 0) Condition.SPENT else Condition.RECEIVED),
                p.words.maxByOrNull { it.length }?.takeIf { rivals }?.let { Condition(Condition.Field.PURPOSE, text = it) },
            )
            p.copy(where = listOf(conditions))
        }
        val far = rule.parts.maxOf { abs(it.days) }
        // The first and the last can be on both sides of the first of a month.
        val timing = if (rule.parts.all { it.days in 0..27 }) Timing(Timing.Span.MONTH, all = false) else Timing(Timing.Span.DAYS, far + 5, all = false)
        return rule.copy(parts = parts, timing = timing)
    }

    /** The rule that already covers everything merged into this one, if there is one. */
    fun covering(ledger: Ledger, txId: String): MergeRule? {
        if (ledger.mergeRules.isEmpty()) return null
        val parts = from(ledger, txId)?.parts ?: return null
        ledger.mergeRules.find { covers(it, parts) }?.let { return it }
        val group = Merging.members(ledger, txId)
        return ledger.mergeRules.find { it.isCustom && merged(ledger, it).any { id -> id in group } }
    }

    /** Adds a rule and merges everything it finds, except [without]. Smaller rules it makes superfluous go away. */
    fun add(ledger: Ledger, rule: MergeRule, without: Collection<String> = emptySet()): Ledger {
        val (old, others) = ledger.mergeRules.partition { it.id == rule.id || covers(rule, it.parts) }
        val added = rule.copy(skip = rule.skip + old.flatMap { it.skip } + without)
        // A changed rule keeps its place.
        val place = ledger.mergeRules.indexOfFirst { it.id == rule.id }
        val rules = if (place < 0) others + added else others.toMutableList().apply { add(minOf(place, size), added) }
        return apply(ledger.copy(mergeRules = rules), added)
    }

    /** What [rule] would still merge, newest first. It doesn't have to be in the ledger. */
    fun find(ledger: Ledger, rule: MergeRule): List<RuleMatch> {
        if (rule.isCustom) return ConditionSearch(ledger, rule).find()
        if (rule.parts.size < 2) return emptyList()
        val transfers = Transfers(ledger, ledger.txs.associateBy { it.id })
        val rows = rule.parts.indices.map { mutableListOf<Tx>() }
        for (tx in ledger.txs) {
            if (tx.amount == 0L || tx.id in rule.skip || tx.id in ledger.deleted || tx in transfers) continue
            partFor(ledger, rule, tx)?.let { rows[it] += tx }
        }
        val leads = rows[0]
        val groupOf = ledger.groups.flatMap { g -> g.txIds.map { it to g } }.toMap()
        val billsOf = ledger.allocations.groupBy({ it.paybackId }, { it.billId })
        fun members(id: String) = groupOf[id]?.txIds ?: listOf(id)

        val found = HashMap<String, MutableMap<Int, String>>()
        for (i in 1 until rule.parts.size) {
            val part = rule.parts[i]
            val payback = (part.amount < 0) != (rule.parts[0].amount < 0)
            /** The rows this one is merged with now; empty when a rule may still use it. */
            fun mergedWith(tx: Tx): List<String> = if (payback) billsOf[tx.id].orEmpty().flatMap(::members) else groupOf[tx.id]?.txIds.orEmpty()
            val done = rows[i].flatMapTo(HashSet(), ::mergedWith)
            val open = rows[i].filter { mergedWith(it).isEmpty() }
            val used = HashSet<String>()
            leads.filter { it.id !in done }.flatMap { lead ->
                open.mapNotNull { tx ->
                    val off = abs(ChronoUnit.DAYS.between(lead.date.plusDays(part.days.toLong()), tx.date))
                    val otherAmount = abs(tx.amount - part.amount) * 4 > abs(part.amount)
                    if (off > TOLERANCE) null else Triple(lead, tx, off + if (otherAmount) OTHER_AMOUNT else 0)
                }
            }.sortedBy { it.third }.forEach { (lead, tx, _) ->
                val of = found.getOrPut(lead.id) { sortedMapOf() }
                if (i !in of && used.add(tx.id)) of[i] = tx.id
            }
        }
        return leads.sortedByDescending { it.date }.mapNotNull { lead -> found[lead.id]?.values?.toList()?.ifEmpty { null }?.let { RuleMatch(lead.id, it) } }
    }

    /** Merges what every rule finds. Returns the ledger and how many merges changed. */
    fun applyAll(ledger: Ledger): Pair<Ledger, Int> = ledger.mergeRules.fold(ledger to 0) { (l, n), rule ->
        val matches = find(l, rule)
        apply(l, rule, matches) to n + matches.size
    }

    private fun apply(ledger: Ledger, rule: MergeRule, matches: List<RuleMatch> = find(ledger, rule)): Ledger {
        val byId = ledger.txs.associateBy { it.id }
        return matches.fold(ledger) { l, match ->
            val rows = (listOf(match.leadId) + match.otherIds).map(byId::getValue)
            // With conditions, a payback can come first. A bill still leads, because paybacks are taken off bills.
            val lead = rows[0].takeIf { it.amount < 0 || !rule.isCustom } ?: billOf(l, rows[0], byId) ?: rows.find { it.amount < 0 } ?: rows[0]
            val bills = Merging.members(l, lead.id).toSet()
            val already = l.allocations.filter { it.billId in bills }.map { it.paybackId }.toSet()
            val (same, paybacks) = (rows - lead).filter { it.id !in already }
                .partition { (it.amount < 0) == (lead.amount < 0) }
            // A group made by hand can be led by another row, which then keeps leading.
            val first = Merging.members(l, lead.id).first()
            val named = l.groups.find { lead.id in it.txIds }?.name ?: rule.name
            val grouped = if (same.isEmpty()) l else Merging.join(l, first, same.map { it.id }, named)
            paybacks.fold(grouped) { g, p -> Merging.merge(g, p.id, lead.id, partFor(ledger, rule, p)?.let { rule.parts[it].most } ?: Long.MAX_VALUE) }
        }
    }

    /** Call when rows are taken out of a merge by hand, so that the rules don't merge them again. */
    fun leaveAlone(ledger: Ledger, ids: Collection<String>): Ledger {
        if (ledger.mergeRules.isEmpty()) return ledger
        val rows = ledger.txs.filter { it.id in ids }
        return ledger.copy(mergeRules = ledger.mergeRules.map { rule -> rule.copy(skip = rule.skip + rows.filter { partFor(ledger, rule, it) != null }.map { it.id }) })
    }

    /** What is merged already stays merged. */
    fun delete(ledger: Ledger, id: String): Ledger = ledger.copy(mergeRules = ledger.mergeRules.filterNot { it.id == id })

    /** The new name is for merges still to come, and for those that have the old name. */
    fun rename(ledger: Ledger, id: String, name: String?): Ledger {
        val rule = ledger.mergeRules.find { it.id == id } ?: return ledger
        val to = name?.trim()?.ifEmpty { null }
        val mine = merged(ledger, rule).toSet()
        return ledger.copy(
            mergeRules = ledger.mergeRules.map { if (it.id == id) it.copy(name = to) else it },
            groups = ledger.groups.map { g -> if (g.name == rule.name && g.txIds.any { it in mine }) g.copy(name = to) else g },
        )
    }

    /** Stops merging one of the parts from now on. With fewer than two left, the rule goes. */
    fun removePart(ledger: Ledger, id: String, part: Int): Ledger {
        val rule = ledger.mergeRules.find { it.id == id } ?: return ledger
        val left = rule.parts.filterIndexed { i, _ -> i != part }
        // Without the leading bill, a payback has nothing to be taken off.
        if (left.size < 2 || (left[0].amount < 0) != (rule.parts[0].amount < 0)) return delete(ledger, id)
        val shift = left[0].days
        return ledger.copy(mergeRules = ledger.mergeRules.map { r -> if (r.id == id) r.copy(parts = left.map { it.copy(days = it.days - shift) }) else r })
    }

    /** The leading rows of [rule] that are merged with at least one of its other parts, newest first. */
    fun merged(ledger: Ledger, rule: MergeRule): List<String> {
        if (rule.isCustom) return ConditionSearch(ledger, rule).alreadyMerged()
        val byId = ledger.txs.associateBy { it.id }
        val billsOf = ledger.allocations.groupBy({ it.billId }, { it.paybackId })
        fun has(id: String, part: (Int) -> Boolean) = byId[id]?.let { partFor(ledger, rule, it) }?.let(part) == true
        val inGroups = ledger.groups.map { it.txIds }
        val alone = billsOf.keys - inGroups.flatten().toSet()
        return (inGroups + alone.map { listOf(it) }).mapNotNull { ids ->
            val lead = ids.find { id -> has(id) { it == 0 } } ?: return@mapNotNull null
            lead.takeIf { (ids + ids.flatMap { billsOf[it].orEmpty() }).any { id -> has(id) { it != 0 } } }
        }.sortedByDescending { byId.getValue(it).date }
    }

    /** Which part of the rule a transaction is, or null. */
    private fun partFor(ledger: Ledger, rule: MergeRule, tx: Tx): Int? {
        if (rule.isCustom) return rule.parts.indices.find { rule.parts[it].where.orEmpty().match(ledger, tx) }
        val key = Merchants.key(tx)
        val fits = rule.parts.indices.filter { rule.parts[it].key == key && (rule.parts[it].amount < 0) == (tx.amount < 0) }
        if (fits.size < 2) return fits.firstOrNull()
        val words = words(tx)
        return fits.minWith(compareBy({ i -> -rule.parts[i].words.count { it in words } }, { i -> abs(rule.parts[i].amount - tx.amount) }))
    }

    /** The bill this payback is merged into already, if any. */
    private fun billOf(ledger: Ledger, payback: Tx, byId: Map<String, Tx>): Tx? =
        ledger.allocations.find { it.paybackId == payback.id }?.let { byId[it.billId] }

    private fun covers(rule: MergeRule, parts: List<RulePart>): Boolean {
        // Conditions can't be compared with each other or with a sender.
        if (rule.isCustom || parts.any { it.where != null }) return false
        val open = rule.parts.map { it.key to (it.amount < 0) }.toMutableList()
        return parts.all { open.remove(it.key to (it.amount < 0)) }
    }

    private fun words(tx: Tx) = tx.text.purposeWords - months

    private fun freeId(ledger: Ledger): String {
        val used = ledger.mergeRules.map { it.id }.toSet()
        return generateSequence(1) { it + 1 }.map { "rule$it" }.first { it !in used }
    }
}
