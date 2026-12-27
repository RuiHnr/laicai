package de.laicai.core

/**
 * Deleting hides a transaction everywhere and takes it out of all numbers, but its bank row stays in
 * the ledger. Otherwise the next import or bank fetch would add it again as something new.
 */
object Deleting {
    /**
     * Deletes transactions, each with everything it is grouped with. What is merged stays merged: a
     * payback goes along with its bill, except for the part that was never merged into it.
     */
    fun delete(ledger: Ledger, ids: Collection<String>): Ledger = ledger.copy(deleted = ledger.deleted + together(ledger, ids))

    /** Brings deleted transactions back as they were. */
    fun restore(ledger: Ledger, ids: Collection<String>): Ledger = ledger.copy(deleted = ledger.deleted - together(ledger, ids))

    private fun together(ledger: Ledger, ids: Collection<String>) = ids.flatMapTo(HashSet()) { Merging.members(ledger, it) }
}
