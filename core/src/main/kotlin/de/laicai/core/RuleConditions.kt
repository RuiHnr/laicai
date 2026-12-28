package de.laicai.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** Something to check about one transaction. [text], or [from] and [to], hold the value, depending on [field]. */
@Serializable
data class Condition(
    val field: Field = Field.NAME,
    val test: Test = Test.CONTAINS,
    /** What is looked for in a name, purpose or IBAN; the id of an account; or [SPENT] or [RECEIVED]. */
    val text: String = "",
    /** Cents without a sign, or a day of the month. Nothing means no limit on this side. */
    val from: Long? = null,
    val to: Long? = null,
) {
    enum class Field { NAME, PURPOSE, AMOUNT, DAY, DIRECTION, ACCOUNT, IBAN }
    enum class Test { CONTAINS, IS, NOT }

    /** False while a value is missing, or can't match anything. */
    val isComplete: Boolean
        get() = when (this.field) {
            Field.AMOUNT -> (from != null || to != null) && (from ?: 0) >= 0 && (to == null || to >= (from ?: 0))
            // A range such as 28 to 3 goes over the end of the month.
            Field.DAY -> (from != null || to != null) && listOfNotNull(from, to).all { it in 1..31 }
            Field.IBAN -> plain(text).isNotEmpty()
            else -> text.isNotBlank()
        }

    fun matches(ledger: Ledger, tx: Tx): Boolean = when (field) {
        // The name on screen, the app's own and the one the bank sent, so what you can read always matches.
        Field.NAME -> compare(listOf(ledger.titleOf(tx), Merchants.cleanName(tx), tx.name), ::tidy)
        Field.PURPOSE -> compare(listOf(tx.purpose), ::tidy)
        Field.IBAN -> compare(listOf(tx.iban.orEmpty()), ::plain)
        Field.AMOUNT -> abs(tx.amount) in (from ?: 0)..(to ?: Long.MAX_VALUE)
        Field.DAY -> {
            val day = tx.date.dayOfMonth
            val first = from ?: 1
            val last = to ?: 31
            // "On the 31st" also means the last day of a shorter month.
            val days = if (day == tx.date.lengthOfMonth()) day..31 else day..day
            days.any { if (first <= last) it in first..last else it >= first || it <= last }
        }
        Field.DIRECTION -> (tx.amount < 0) == (text == SPENT)
        Field.ACCOUNT -> tx.accountId == text
    }

    private val wanted by lazy(LazyThreadSafetyMode.PUBLICATION) { if (field == Field.IBAN) plain(text) else tidy(text) }

    private fun compare(values: List<String>, clean: (String) -> String): Boolean {
        return when (test) {
            Test.CONTAINS -> values.any { wanted in clean(it) }
            Test.IS -> values.any { wanted == clean(it) }
            Test.NOT -> values.none { wanted in clean(it) }
        }
    }

    companion object {
        const val SPENT = "spent"
        const val RECEIVED = "received"
        private val spaces = Regex("\\s+")
        /** Rules read the same names again after every change. What is typed stays small next to them. */
        private val tidied = java.util.concurrent.ConcurrentHashMap<String, String>()
        private fun tidy(s: String) = tidied.getOrPut(s) { s.trim().replace(spaces, " ").lowercase() }
        private fun plain(s: String) = s.filter(Char::isLetterOrDigit).lowercase()
    }
}

/** How close together the transactions of a rule with conditions must be. */
@Serializable
data class Timing(
    val span: Span = Span.MONTH,
    /** Only for [Span.DAYS]. */
    val days: Int = 3,
    /** When several fit one part: all of them, or only the closest. */
    val all: Boolean = true,
) {
    enum class Span { DAY, WEEK, MONTH, DAYS }

    fun together(a: LocalDate, b: LocalDate): Boolean = if (span == Span.DAYS) abs(ChronoUnit.DAYS.between(a, b)) <= days else start(a) == start(b)

    /** Every day that counts as together with this one, the closest first. */
    internal fun around(day: LocalDate): Sequence<LocalDate> {
        val furthest = when (span) { Span.DAY -> 0; Span.WEEK -> 6; Span.MONTH -> 30; Span.DAYS -> days }
        return (0L..furthest).asSequence().flatMap { off -> if (off == 0L) sequenceOf(day) else sequenceOf(day.minusDays(off), day.plusDays(off)) }.filter { together(day, it) }
    }

    /** Cuts transactions into those that belong to the same time, oldest first. */
    internal fun slices(txs: List<Tx>): List<List<Tx>> {
        val sorted = txs.sortedBy { it.date }
        if (span != Span.DAYS) return sorted.groupBy { start(it.date) }.values.toList()
        val slices = mutableListOf<MutableList<Tx>>()
        for (tx in sorted) if (slices.isEmpty() || !together(slices.last().first().date, tx.date)) slices += mutableListOf(tx) else slices.last() += tx
        return slices
    }

    private fun start(day: LocalDate): LocalDate = when (span) {
        Span.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Span.MONTH -> day.withDayOfMonth(1)
        else -> day
    }
}

/** False while a value is missing. */
val List<List<Condition>>.isComplete: Boolean get() = isNotEmpty() && all { block -> block.isNotEmpty() && block.all { it.isComplete } }

/** True when any block fits, and a block fits when all its conditions do. */
fun List<List<Condition>>.match(ledger: Ledger, tx: Tx): Boolean = any { block -> block.isNotEmpty() && block.all { it.matches(ledger, tx) } }

/** Finds what rules with conditions of their own would merge. */
internal class ConditionSearch(private val ledger: Ledger, private val rule: MergeRule) {
    private val timing = rule.timing ?: Timing()
    private val wheres = rule.parts.map { it.where.orEmpty() }
    private val byId = ledger.txs.associateBy { it.id }
    private val groupOf = ledger.groups.flatMap { g -> g.txIds.map { it to g.txIds } }.toMap()
    private val billsOf = ledger.allocations.groupBy({ it.paybackId }, { it.billId })
    private val paybacksOf = ledger.allocations.groupBy({ it.billId }, { it.paybackId })

    /** Everything merged with this row, itself included, whichever way the money went. */
    private fun merged(id: String): Set<String> {
        val all = linkedSetOf(id)
        val open = ArrayDeque(all)
        while (open.isNotEmpty()) {
            val next = open.removeFirst()
            for (o in groupOf[next].orEmpty() + billsOf[next].orEmpty() + paybacksOf[next].orEmpty()) if (all.add(o)) open += o
        }
        return all
    }

    /** A bill with paybacks is free, and brings them along. */
    private fun free(tx: Tx) = tx.id !in groupOf && tx.id !in billsOf

    /** Which parts each row can stand for. */
    private fun fits(txs: List<Tx>): Map<Tx, List<Int>> =
        txs.associateWith { tx -> wheres.indices.filter { wheres[it].match(ledger, tx) } }.filterValues { it.isNotEmpty() }

    /** Whether every part gets a row of its own. */
    private fun complete(rows: Map<Tx, List<Int>>): Boolean {
        if (rows.size < maxOf(2, wheres.size)) return false
        val taken = HashMap<Int, Tx>()
        fun place(tx: Tx, seen: MutableSet<Int>): Boolean = rows.getValue(tx).any { part ->
            seen.add(part) && (taken[part]?.let { place(it, seen) } ?: true).also { if (it) taken[part] = tx }
        }
        for (tx in rows.keys) if (taken.size < wheres.size) place(tx, HashSet())
        return taken.size == wheres.size
    }

    fun find(): List<RuleMatch> {
        if (!rule.isComplete) return emptyList()
        val transfers = Transfers(ledger, byId)
        val rows = fits(ledger.txs.filter { it.amount != 0L && it.id !in rule.skip && it.id !in ledger.deleted && it !in transfers })
        val found = if (timing.all) timing.slices(rows.keys.toList()).mapNotNull { all(rows.filterFrom(it)) } else closest(rows)
        return found.sortedByDescending { byId.getValue(it.leadId).date }
    }

    private fun Map<Tx, List<Int>>.filterFrom(txs: List<Tx>) = txs.associateWith(::getValue)

    /** Rows merged by hand with something else stay there; only the leading one brings its merge along. */
    private fun all(rows: Map<Tx, List<Int>>): RuleMatch? {
        val lead = rows.keys.filter { 0 in rows.getValue(it) }.maxByOrNull { tx -> merged(tx.id).let { m -> rows.keys.count { it.id in m } } } ?: return null
        val done = merged(lead.id)
        val added = rows.keys.filter { it.id !in done && free(it) }
        val along = added.flatMap { merged(it.id) }.mapNotNullTo(HashSet(), byId::get)
        if (added.isEmpty() || !complete(rows.filterKeys { it.id in done || it in along })) return null
        return RuleMatch(lead.id, added.map { it.id })
    }

    /** One row for each part. The leads with the closest partners choose first. */
    private fun closest(rows: Map<Tx, List<Int>>): List<RuleMatch> {
        val byPart = wheres.indices.map { i -> rows.keys.filter { i in rows.getValue(it) } }
        val open = byPart.map { part -> part.filter(::free).groupBy { it.date } }
        val used = HashSet<String>()
        fun choose(lead: Tx): Pair<RuleMatch, Long>? {
            if (lead.id in used) return null
            val with = merged(lead.id).toMutableSet()
            val counted = hashSetOf(lead.id)
            val added = mutableListOf<String>()
            var off = 0L
            for (i in 1 until wheres.size) {
                if (byPart[i].find { it.id in with && it.id !in counted }?.let { counted.add(it.id) } == true) continue
                val best = timing.around(lead.date).firstNotNullOfOrNull { day -> open[i][day]?.find { it.id !in used && it.id !in counted && it.id !in with } } ?: return null
                counted += best.id
                added += best.id
                with += merged(best.id)
                off += abs(ChronoUnit.DAYS.between(lead.date, best.date))
            }
            return if (added.isEmpty()) null else RuleMatch(lead.id, added) to off
        }
        return byPart[0].mapNotNull { lead -> choose(lead)?.let { lead to it.second } }.sortedBy { it.second }.mapNotNull { (lead, _) ->
            choose(lead)?.first?.also { used += it.otherIds; used += it.leadId }
        }
    }

    /** The merges this rule stands for, whether it made them or you did. */
    fun alreadyMerged(): List<String> {
        val seen = HashSet<String>()
        return (groupOf.keys + billsOf.keys).mapNotNull { id ->
            if (!seen.add(id)) return@mapNotNull null
            val ids = merged(id).also { seen += it }
            val txs = ids.mapNotNull(byId::get)
            // Only rows of one time count, so that a merge over several months isn't taken for this rule's.
            val rows = fits(txs)
            if (timing.slices(rows.keys.toList()).none { complete(rows.filterFrom(it)) }) null
            else (ids.mapNotNull { groupOf[it]?.first() } + ids).mapNotNull(byId::get).let { all -> all.find { it.amount < 0 } ?: all.first() }.id
        }.sortedByDescending { byId.getValue(it).date }
    }
}
