package de.laicai.core

/** Everything that shows under one name, whichever way the bank spells it. */
data class ShownName(
    val title: String,
    /** The [Merchants.key]s behind it. */
    val keys: Set<String>,
    /** What the app would call it without your names. Empty when only a name is left and no transaction. */
    val originals: List<String>,
    /** The bank's spellings, for searching. */
    val spellings: List<String>,
    val count: Int,
    /** Whether you chose the name. */
    val renamed: Boolean,
)

/** All names of shops and people, the most used first, without deleted transactions. */
fun Overview.names(): List<ShownName> {
    val used = entries.filter { it.tx.role == TxRole.NORMAL }.map { it.tx }.groupBy { ledger.titleOf(it) }.map { (title, txs) ->
        val keys = txs.mapTo(LinkedHashSet()) { Merchants.key(it) }
        ShownName(title, keys, mostFirst(txs.map(Merchants::cleanName)), mostFirst(txs.map(Merchants::displayName)), txs.size, keys.any(ledger.merchantNames::containsKey))
    }
    // A name can outlive its transactions, such as after they were deleted.
    val seen = used.flatMapTo(HashSet()) { it.keys }
    val unused = ledger.merchantNames.filterKeys { it !in seen }.toList().groupBy({ it.second }, { it.first }).toMutableMap()
    val all = used.map { n -> unused.remove(n.title)?.let { n.copy(keys = n.keys + it, renamed = true) } ?: n }
    return all.sortedWith(compareByDescending<ShownName> { it.count }.thenBy { it.title.lowercase() }) + unused.map { (title, keys) -> ShownName(title, keys.toSet(), emptyList(), emptyList(), 0, true) }
}

private fun mostFirst(names: List<String>) = names.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

/**
 * The names that fit what was typed: those that start with it first, then those with a word that
 * does, then any other that contains it or that the bank spells that way. When nothing does, names
 * that are only a typo away.
 */
fun List<ShownName>.search(typed: String): List<ShownName> {
    val wanted = typed.trim().lowercase()
    if (wanted.isEmpty()) return this
    fun rank(n: ShownName): Int? {
        val title = n.title.lowercase()
        return when {
            title.startsWith(wanted) -> 0
            " $wanted" in title -> 1
            wanted in title -> 2
            n.spellings.any { wanted in it.lowercase() } -> 3
            else -> null
        }
    }
    val found = mapNotNull { n -> rank(n)?.let { n to it } }.sortedBy { it.second }.map { it.first }
    if (found.isNotEmpty() || wanted.length < 4) return found
    val allowed = if (wanted.length < 7) 1 else 2
    return filter { n -> (Merchants.words(n.title) + n.title.lowercase()).any { typos(wanted, it) <= allowed } }
}

/** How many letters must change until [typed] is the beginning of [word]. */
private fun typos(typed: String, word: String): Int {
    var row = IntArray(word.length + 1) { it }
    for (i in 1..typed.length) {
        val next = IntArray(word.length + 1)
        next[0] = i
        for (j in 1..word.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (typed[i - 1] == word[j - 1]) 0 else 1)
        row = next
    }
    return row.min()
}

/**
 * Gives everything called [title] another name, for new transactions from there too. An empty name
 * goes back to the original ones. Rules that look for the old name then look for the new one.
 */
fun Ledger.withNameFor(title: String, name: String): Ledger {
    val clean = name.trim()
    val originals = txs.groupBy(Merchants::key).mapValues { (_, t) -> t.mapTo(HashSet(), Merchants::cleanName) }
    val keys = txs.filter { titleOf(it) == title }.mapTo(HashSet(), Merchants::key) + merchantNames.filterValues { it == title }.keys
    if (keys.isEmpty() || clean == title) return this
    val (plain, own) = keys.partition { clean.isEmpty() || originals[it] == setOf(clean) }
    val next = copy(merchantNames = merchantNames - plain.toSet() + own.associateWith { clean })
    // Without the common name, the original ones can differ.
    val now = next.txs.filter { Merchants.key(it) in keys }.map(next::titleOf).distinctBy { it.lowercase() }.ifEmpty { return next }
    fun isOld(c: Condition) = c.field == Condition.Field.NAME && c.text.trim().equals(title, ignoreCase = true)
    fun List<List<Condition>>.renamed() = flatMap { block ->
        // "Without" has to leave out all of them, anything else may be any of them.
        val without = block.flatMap { c -> if (isOld(c) && c.test == Condition.Test.NOT) now.map { c.copy(text = it) } else listOf(c) }
        if (without.none { isOld(it) && it.test != Condition.Test.NOT }) listOf(without)
        else now.map { new -> without.map { if (isOld(it) && it.test != Condition.Test.NOT) it.copy(text = new) else it } }
    }
    return next.copy(
        categoryRules = categoryRules.map { it.copy(where = it.where.renamed()) },
        mergeRules = mergeRules.map { rule -> rule.copy(parts = rule.parts.map { p -> p.copy(where = p.where?.renamed()) }) },
    )
}

/** The same for the shop or person behind [tx]. */
fun Ledger.withMerchantName(tx: Tx, name: String): Ledger = withNameFor(titleOf(tx), name)
