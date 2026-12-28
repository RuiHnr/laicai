package de.laicai.core

import java.security.MessageDigest

data class ImportResult(
    val ledger: Ledger, val accountName: String, val added: Int, val paired: Int,
    /** How many merges your rules made. */
    val merged: Int = 0,
    /** How many of the added ones still need their amount in euros. */
    val withoutEuros: Int = 0,
)

object Importer {
    /** Starts the ids of rows from the direct connection, whose ids differ from those in PayPal's files. */
    const val ONLINE_ID = "online:"

    /**
     * Adds a statement to the ledger. Overlapping imports are safe: a row is only added when the
     * statement holds more rows of that kind than the ledger already does, so two identical
     * coffees on one day both survive while a second import of the same file adds nothing.
     */
    fun import(ledger: Ledger, statement: Statement): ImportResult {
        val accountId = accountId(ledger, statement.kind, statement.accountKey)
        val old = ledger.accounts.find { it.id == accountId }
        var account = old ?: Account(accountId, statement.accountName, statement.kind, statement.accountKey.takeIf { statement.kind == AccountKind.DKB_GIRO || statement.kind == AccountKind.SPARKASSE_GIRO })
        val isNewer = account.balanceDate == null || (statement.balanceDate != null && statement.balanceDate >= account.balanceDate)
        if (statement.balance != null && isNewer) {
            account = account.copy(balance = statement.balance, balanceDate = statement.balanceDate)
        }

        val existing = ledger.txs.filter { it.accountId == accountId }
        val knownIds = existing.mapNotNullTo(HashSet()) { it.externalId }
        val (withId, withoutId) = statement.rows.partition { it.externalId != null }
        val fresh = withId.distinctBy { it.externalId }.filter { it.externalId !in knownIds }.toMutableList()

        val twins = twins(fresh, existing.filter { t -> t.externalId != null && withId.none { it.externalId == t.externalId } })
        fresh -= twins.keys
        // What a later statement knows about rows from an earlier one, such as the euros of a payment in dollars.
        val news = withId.filter { it.foreign != null }.associateBy { it.externalId }
        val learned = existing.mapNotNull { t -> news[t.externalId]?.let { t.id to it } }.toMap() + twins.entries.associate { it.value.id to it.key }
        // A file knows more than the direct connection, such as which payment a top-up belongs to.
        val better = twins.entries.filter { !it.key.isOnline }.associate { it.value.id to it.key }

        val unmatched = existing.filter { it.externalId == null }.toMutableList()
        val rest = withoutId.filterNot { row ->
            val hit = unmatched.indexOfFirst {
                it.date == row.date && it.amount == row.amount && it.name == row.name && it.purpose == row.purpose
            }
            if (hit >= 0) unmatched.removeAt(hit)
            hit >= 0
        }
        // The same booking can carry slightly different text in the CSV file and over FinTS.
        fresh += rest.filterNot { row ->
            val words by lazy { Merchants.words(row.name + " " + row.purpose).toSet() }
            val hit = unmatched.withIndex()
                .filter { (_, t) -> t.date == row.date && t.amount == row.amount }
                .maxByOrNull { (_, t) -> words.count { it in t.text.bankWords || it in t.text.purposeWords } }
            if (hit != null) unmatched.removeAt(hit.index)
            hit != null
        }

        val usedIds = ledger.txs.mapTo(HashSet()) { it.id }
        val added = fresh.map { r ->
            var n = 0
            var id: String
            do {
                id = hash("$accountId|${r.date}|${r.amount}|${r.name}|${r.purpose}|${r.externalId}|${n++}")
            } while (!usedIds.add(id))
            Tx(id, accountId, r.date, r.amount, r.name, r.purpose, r.iban, r.externalId, r.relatedId, r.role, r.foreign)
        }

        val known = ledger.copy(
            accounts = if (old == null) ledger.accounts + account else ledger.accounts.map { if (it.id == accountId) account else it },
            txs = (ledger.txs.map { t -> (better[t.id]?.let { t.copy(externalId = it.externalId, relatedId = it.relatedId) } ?: t).learn(learned[t.id]) } + added).sortedByDescending { it.date },
        )
        // An older version may have stored a PayPal row as income that this one knows better.
        val internal = withId.filter { it.role == TxRole.INTERNAL }.map { it.externalId }.toSet()
        val outdated = existing.filter { it.role == TxRole.NORMAL && it.externalId != null && it.externalId in internal }.map { it.id }.toSet()
        val paired = Pairing.run(Repair.markInternal(known, outdated))
        // After pairing, so that a payment seen at both the bank and PayPal is merged once.
        val (ruled, merged) = MergeRules.applyAll(paired)
        return ImportResult(
            ruled, ruled.accounts.nameOf(account), added.size, ruled.pairs.size - ledger.pairs.size, merged,
            added.count { ruled.txById[it.id]?.needsEuros == true },
        )
    }

    /** Never changes euros that are known already, also not the ones you entered. */
    private fun Tx.learn(row: Statement.Row?): Tx = when {
        row?.foreign == null -> this
        needsEuros && !row.needsEuros -> copy(amount = row.amount, foreign = row.foreign)
        foreign == null && amount != 0L -> copy(foreign = row.foreign.copy(source = EuroSource.PAYPAL))
        else -> this
    }

    private val Statement.Row.isOnline get() = externalId.orEmpty().startsWith(ONLINE_ID)
    private val Tx.isOnline get() = externalId.orEmpty().startsWith(ONLINE_ID)

    /**
     * The same payment can come from a file and from the direct connection, with different ids and texts.
     * Finds the known transaction for each such row. Each one is used once, and the most alike go first.
     */
    private fun twins(rows: List<Statement.Row>, known: List<Tx>): Map<Statement.Row, Tx> {
        val byAmount = known.filterNot { it.needsEuros }.groupBy { it.amount }
        val foreign = known.filter { it.foreign != null }
        val possible = rows.flatMap { r ->
            val words by lazy { Merchants.words(r.name).toSet() }
            val same = (if (r.needsEuros) emptyList() else byAmount[r.amount].orEmpty()) + foreign.filter { it.foreign!!.isSameMoney(r.foreign) }
            same.distinct().filter { it.isOnline != r.isOnline && it.role == r.role }.mapNotNull { t ->
                val days = kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(t.date, r.date))
                val alike = words.count { it in t.text.bankWords }
                // Around midnight the two can disagree about the day, but then the name has to fit.
                if (days == 0L || (days == 1L && alike > 0)) Triple(r, t, alike * 2 - days) else null
            }
        }
        val used = HashSet<String>()
        val found = LinkedHashMap<Statement.Row, Tx>()
        for ((r, t, _) in possible.sortedByDescending { it.third }) if (r !in found && used.add(t.id)) found[r] = t
        return found
    }

    /** Files and the direct connection write card numbers differently, so the last digits decide. */
    fun accountId(ledger: Ledger, kind: AccountKind, key: String): String {
        val exact = "${kind.name}:$key"
        if (kind != AccountKind.DKB_CARD || ledger.accounts.any { it.id == exact }) return exact
        val digits = Account(exact, "", kind).lastDigits
        val cards = ledger.accounts.filter { it.kind == AccountKind.DKB_CARD }
        val same = cards.find { digits.isNotEmpty() && it.lastDigits == digits }
            ?: cards.singleOrNull()?.takeIf { digits.isEmpty() || it.lastDigits.isEmpty() }
        return same?.id ?: exact
    }

    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString(0, 10)
}
