package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletingTest {
    private val december = YearMonth.of(2026, 12)
    private val dinner = row("20.12.26", "Trattoria Roma", "Tisch 4", "-80,00")
    private val anna = row("21.12.26", "Anna Beispiel", "Pizza", "50,00")
    private val shop = row("22.12.26", "REWE", "Einkauf", "-30,00")
    private val csv = giro(shop, anna, dinner)
    private val ledger = Ledger().add(csv)
    private fun Ledger.delete(vararg names: String) = Deleting.delete(this, names.map { find(it).id })
    private fun Ledger.titles() = Overview(this).visible.map { it.title }.toSet()

    @Test fun `a deleted transaction counts nowhere and does not come back with the next import`() {
        val after = ledger.delete("REWE")
        assertEquals(8000, Overview(after).summary(december).spent)
        assertEquals(setOf("Trattoria Roma", "Anna Beispiel"), after.titles())
        assertEquals(listOf("REWE"), Overview(after).deleted.map { it.title })
        val again = Importer.import(after, StatementParser.parse(csv))
        assertEquals(0, again.added)
        assertEquals(8000, Overview(again.ledger).summary(december).spent)
        // A second purchase of the same kind is a new one.
        val twice = after.add(giro(shop, shop, anna, dinner))
        assertEquals(11000, Overview(twice).summary(december).spent)
    }

    @Test fun `restoring brings everything back as it was`() {
        val merged = Merging.merge(ledger, ledger.find("Anna").id, ledger.find("Trattoria").id, 3000)
        val ids = listOf(merged.find("Trattoria").id)
        assertEquals(merged, Deleting.restore(Deleting.delete(merged, ids), ids))
    }

    @Test fun `a deleted bill takes its paybacks along but not what is left of them`() {
        val whole = Merging.merge(ledger, ledger.find("Anna").id, ledger.find("Trattoria").id)
        val gone = Overview(whole.delete("Trattoria")).summary(december)
        assertEquals(0, gone.received)
        assertEquals(3000, gone.spent)
        val part = Merging.merge(ledger, ledger.find("Anna").id, ledger.find("Trattoria").id, 3000)
        assertEquals(2000, Overview(part.delete("Trattoria")).summary(december).received)
    }

    @Test fun `merged rows go together`() {
        val merged = Merging.combine(ledger, ledger.find("Trattoria").id, listOf(ledger.find("REWE").id))
        val after = merged.delete("REWE")
        assertEquals(setOf("Anna Beispiel"), after.titles())
        assertEquals(1, Overview(after).deleted.size)
    }

    @Test fun `deleted ones are left alone by merging, rules and suggestions`() {
        val after = ledger.delete("Anna")
        assertEquals(after, Merging.combine(after, after.find("Trattoria").id, listOf(after.find("Anna").id)))
        assertTrue(Suggestions.of(Overview(after)).isEmpty())
        val rule = checkNotNull(MergeRules.from(Merging.merge(ledger, ledger.find("Anna").id, ledger.find("Trattoria").id), ledger.find("Trattoria").id))
        assertEquals(1, MergeRules.find(ledger, rule).size)
        assertTrue(MergeRules.find(after, rule).isEmpty())
    }

    @Test fun `a deleted bank row stays deleted when PayPal lists the same purchase`() {
        val bank = Ledger().add(giro(row("22.12.26", "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Netflix", "-12,99"))).let { l -> Deleting.delete(l, l.txs.map { it.id }) }
        val both = bank.add(payPal(
            pp("20.12.2026", "10:00:00", "Zahlung im Einzugsverfahren", "Netflix", "-12,99", "0,00", "P1"),
            pp("20.12.2026", "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "12,99", "12,99", "F1", "P1"),
        ))
        assertEquals(1, both.pairs.size)
        assertEquals(0, Overview(both).summary(december).spent)
        assertEquals(listOf("Netflix"), Overview(both).deleted.map { it.title })
    }

    @Test fun `the largest bill leads a merge`() {
        fun lead(vararg names: String) = Merging.leadOf(names.map { n -> Overview(ledger).entry(ledger.find(n).id)!! })?.title
        assertEquals("Trattoria Roma", lead("REWE", "Anna", "Trattoria"))
        assertEquals("REWE", lead("Anna", "REWE"))
        assertNull(lead("REWE"))
        val used = Overview(Merging.merge(ledger, ledger.find("Anna").id, ledger.find("Trattoria").id))
        assertNull(Merging.leadOf(listOf("Anna", "REWE").map { used.entry(ledger.find(it).id)!! }))
    }
}
