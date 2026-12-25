package de.laicai.core

import java.security.MessageDigest

data class ImportResult(val ledger: Ledger, val accountName: String, val added: Int, val alreadyKnown: Int, val paired: Int)

object Importer {
    /**
     * Adds a statement to the ledger. Overlapping imports are safe: a row is only added when the
     * statement holds more rows of that kind than the ledger already does, so two identical
     * coffees on one day both survive while a second import of the same file adds nothing.
     */
    fun import(ledger: Ledger, statement: Statement): ImportResult {
        val accountId = "${statement.kind.name}:${statement.accountKey}"
        val old = ledger.accounts.find { it.id == accountId }
        var account = old ?: Account(accountId, statement.accountName, statement.kind, statement.accountKey.takeIf { statement.kind == AccountKind.DKB_GIRO })
        val isNewer = account.balanceDate == null || (statement.balanceDate != null && statement.balanceDate >= account.balanceDate)
        if (statement.balance != null && isNewer) {
            account = account.copy(balance = statement.balance, balanceDate = statement.balanceDate)
        }

        val existing = ledger.txs.filter { it.accountId == accountId }
        val knownIds = existing.mapNotNullTo(HashSet()) { it.externalId }
        val (withId, withoutId) = statement.rows.partition { it.externalId != null }
        val fresh = withId.distinctBy { it.externalId }.filter { it.externalId !in knownIds }.toMutableList()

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
            val hit = unmatched.withIndex()
                .filter { (_, t) -> t.date == row.date && t.amount == row.amount }
                .maxByOrNull { (_, t) -> overlap(t.name + " " + t.purpose, row.name + " " + row.purpose) }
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
            Tx(id, accountId, r.date, r.amount, r.name, r.purpose, r.iban, r.externalId, r.relatedId, r.role)
        }

        val merged = ledger.copy(
            accounts = if (old == null) ledger.accounts + account else ledger.accounts.map { if (it.id == accountId) account else it },
            txs = (ledger.txs + added).sortedByDescending { it.date },
        )
        val paired = Pairing.run(merged)
        return ImportResult(
            paired, account.name, added.size, statement.rows.size - added.size, paired.pairs.size - ledger.pairs.size,
        )
    }

    private fun overlap(a: String, b: String): Int {
        val wa = Merchants.words(a).toSet()
        return Merchants.words(b).toSet().count { it in wa }
    }

    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .take(10).joinToString("") { "%02x".format(it) }
}
