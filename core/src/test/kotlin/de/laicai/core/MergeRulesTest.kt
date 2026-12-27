package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class MergeRulesTest {
    private val dec = YearMonth.of(2026, 12)

    // --- Paybacks larger than the bill ---

    private val tickets = Ledger(monthlyLimit = 50000).add(
        giro(row("20.12.26", "Cinestar", "Karten", "-50,00"), row("22.12.26", "Max Muster", "Kino und mehr", "75,00"), row("23.12.26", "REWE", "", "-10,00")),
    )

    @Test fun aLargerPaybackTurnsTheBillIntoAPlus() {
        for (l in listOf(
            Merging.merge(tickets, tickets.find("Max").id, tickets.find("Cinestar").id, 7500),
            Merging.combine(tickets, tickets.find("Cinestar").id, listOf(tickets.find("Max").id)),
        )) {
            val view = Overview(l)
            val e = view.entry(l.find("Cinestar").id)!!
            assertEquals(2500L, e.net)
            assertEquals(-5000L, e.gross)
            assertEquals(EntryKind.INCOME, e.kind)
            assertEquals(listOf(7500L), e.paybacks.map { it.amount })
            assertEquals("the payback itself is gone from the list", listOf("REWE", "Cinestar"), view.visible.map { it.title })
            val s = view.summary(dec)
            assertEquals(1000L, s.spent)
            assertEquals(2500L, s.received)
            assertEquals(listOf(1000L), s.byCategory.map { it.second })
            assertTrue("the plus isn't offered as a payback", Suggestions.of(view).none { it.payback.tx.amount < 0 })
            assertTrue(EntryFilter(direction = EntryFilter.Direction.RECEIVED).matches(e))
            assertFalse(EntryFilter(direction = EntryFilter.Direction.SPENT).matches(e))
            assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
            assertEquals(tickets, Merging.unmerge(l, l.find("Max").id, l.find("Cinestar").id))
        }
        val max = tickets.find("Max")
        assertEquals("never more than was paid", 7500L, Merging.merge(tickets, max.id, tickets.find("Cinestar").id, 99999).allocations.single().amount)
    }

    @Test fun aPlusSurvivesBeingSetAside() {
        val l = Merging.merge(tickets, tickets.find("Max").id, tickets.find("Cinestar").id, 7500)
        for (name in listOf("Max", "Cinestar")) {
            val off = Merging.setOwnTransfer(l, l.find(name).id, true)
            assertEquals(l, Merging.setOwnTransfer(off, l.find(name).id, false))
        }
    }

    @Test fun aPlusInAGroupIsUsedUpByItsOtherBills() {
        val l = Merging.merge(tickets, tickets.find("Max").id, tickets.find("Cinestar").id, 7500)
        val more = Merging.combine(l, l.find("Cinestar").id, listOf(l.find("REWE").id))
        assertEquals(1500L, Overview(more).entry(l.find("Cinestar").id)!!.net)
        assertEquals(EntryKind.INCOME, Overview(more).entry(l.find("Cinestar").id)!!.kind)
        val split = Splitting.set(l, l.find("Cinestar").id, listOf(Category.LEISURE to 3000L, Category.SHOPPING to 2000L))
        assertEquals("a split purchase can become a plus as well", 2500L, Overview(split).summary(dec).received)
    }

    // --- Rules ---

    /** Rent on the first, electricity a few days later, and other payments in between. */
    private fun month(m: Int, rent: String = "-700,00", power: String = "-90,00") = arrayOf(
        row("01.%02d.26".format(m), "Hausverwaltung Nord", "Miete $m", rent),
        row("05.%02d.26".format(m), "Stadtwerke Berlin GmbH", "Abschlag", power),
        row("04.%02d.26".format(m), "Anna Beispiel", "Miete Anteil", "350,00"),
        row("03.%02d.26".format(m), "REWE", "", "-20,00"),
    )
    private val year = Ledger().add(giro(*month(9), *month(10, power = "-60,00"), *month(11), *month(12)))

    private fun Ledger.on(name: String, m: Int) = txs.first { it.name.startsWith(name) && it.date.monthValue == m }
    private fun Ledger.combine(m: Int, vararg others: String) = Merging.combine(this, on("Haus", m).id, others.map { on(it, m).id })
    private fun Ledger.rule(m: Int = 12) = MergeRules.from(this, on("Haus", m).id)!!
    private fun Ledger.together(m: Int) = Overview(this).entry(on("Haus", m).id)!!

    @Test fun aRuleMergesTheMonthsBefore() {
        val example = year.combine(12, "Stadtwerke")
        val rule = example.rule()
        assertEquals(listOf("Hausverwaltung Nord", "Stadtwerke Berlin"), rule.parts.map { it.title })
        assertEquals(4, rule.parts[1].days)
        val matches = MergeRules.find(example, rule)
        assertEquals(listOf(11, 10, 9), matches.map { m -> example.txs.first { it.id == m.leadId }.date.monthValue })
        val l = MergeRules.add(example, rule)
        assertEquals(4, l.groups.size)
        for (m in 9..12) assertEquals(setOf(l.on("Haus", m).id, l.on("Stadtwerke", m).id), l.together(m).txs.map { it.id }.toSet())
        assertEquals("nothing left to do", emptyList<RuleMatch>(), MergeRules.find(l, l.mergeRules.single()))
        assertEquals(4, MergeRules.merged(l, l.mergeRules.single()).size)
        assertEquals("money is the same as before", example.txs, l.txs)
        assertEquals(rule.parts, MergeRules.covering(l, l.on("Haus", 10).id)!!.parts)
        assertNull(MergeRules.covering(l.combine(10, "REWE"), l.on("Haus", 10).id))
    }

    @Test fun newOnesMergeWhenTheyAreImported() {
        val l = MergeRules.add(year.combine(12, "Stadtwerke"), year.combine(12, "Stadtwerke").rule())
        val file = { rows: Array<String> -> StatementParser.parse(giro(*rows).toByteArray()) }
        val january = arrayOf(row("02.01.27", "Hausverwaltung Nord", "Miete 1", "-720,00"))
        val first = Importer.import(l, file(january))
        assertEquals("the electricity isn't there yet", 0, first.merged)
        val both = Importer.import(first.ledger, file(january + row("11.01.27", "STADTWERKE BERLIN", "Jahresabrechnung", "-310,00")))
        assertEquals(1, both.merged)
        assertEquals(-103000L, Overview(both.ledger).visible.first { it.month == YearMonth.of(2027, 1) }.net)
        assertEquals("importing again changes nothing", both.ledger, Importer.import(both.ledger, file(january)).ledger)
    }

    @Test fun whatWasTakenApartStaysApart() {
        val example = year.combine(12, "Stadtwerke")
        val l = MergeRules.add(example, example.rule())
        val id = l.on("Haus", 10).id
        val apart = MergeRules.leaveAlone(Merging.split(l, id), Merging.members(l, id))
        assertEquals(apart, MergeRules.applyAll(apart).first)
        assertEquals(3, apart.groups.size)
        val kept = MergeRules.add(example, example.rule(), without = listOf(example.on("Stadtwerke", 9).id))
        assertEquals(3, kept.groups.size)
        assertEquals(kept, MergeRules.applyAll(kept).first)
        assertEquals("a deleted rule leaves the merges", l.copy(mergeRules = emptyList()), MergeRules.delete(l, l.mergeRules.single().id))
    }

    @Test fun paybacksCanBePartOfARule() {
        val example = year.combine(12, "Stadtwerke", "Anna")
        val l = MergeRules.add(example, example.rule())
        assertEquals(listOf(-44000L, -41000L, -44000L, -44000L), (9..12).map { l.together(it).net })
        assertEquals(0L, (9..12).sumOf { Overview(l).summary(YearMonth.of(2026, it)).received })
        val id = l.on("Haus", 11).id
        val out = MergeRules.leaveAlone(Merging.unmerge(l, l.on("Anna", 11).id, id), listOf(l.on("Anna", 11).id))
        assertEquals(out, MergeRules.applyAll(out).first)
        // Only a part of what Anna sends is for the rent.
        val some = Merging.merge(year, year.on("Anna", 12).id, year.on("Haus", 12).id, 30000)
        assertEquals(listOf(-40000L, -40000L), MergeRules.add(some, some.rule()).let { r -> listOf(r.together(9).net, r.together(12).net) })
    }

    @Test fun earlierMergesByHandAreKept() {
        // In November the electricity leads, and in October the electricity is merged with something else.
        val byHand = Merging.combine(year, year.on("Stadtwerke", 11).id, listOf(year.on("Haus", 11).id), "Wohnen").let { Merging.combine(it, it.on("REWE", 10).id, listOf(it.on("Stadtwerke", 10).id)) }
        val example = byHand.combine(12, "Stadtwerke")
        val rule = example.rule()
        assertEquals(listOf(9), MergeRules.find(example, rule).map { m -> example.txs.first { it.id == m.leadId }.date.monthValue })
        val l = MergeRules.add(example, rule)
        assertTrue(l.groups.containsAll(example.groups))
        // A rule with one more part adds it to the merge from before, without changing which one leads.
        val three = l.combine(12, "Stadtwerke", "REWE")
        val bigger = MergeRules.add(three, three.rule())
        assertEquals("the smaller rule is replaced", 1, bigger.mergeRules.size)
        val november = bigger.groups.first { bigger.on("Haus", 11).id in it.txIds }
        assertEquals("Wohnen", november.name)
        assertEquals(bigger.on("Stadtwerke", 11).id, november.txIds.first())
        assertEquals(3, november.txIds.size)
    }

    @Test fun oneSenderForBothIsToldApart() {
        fun month(m: Int, name: String) = arrayOf(
            row("01.%02d.26".format(m), "Vermieter Schmidt", "Miete $name", "-700,00"), row("02.%02d.26".format(m), "Vermieter Schmidt", "Strom $name", "-90,00"),
        )
        val all = Ledger().add(giro(*month(10, "Oktober"), *month(11, "November"), *month(12, "Dezember")))
        fun id(word: String) = all.txs.first { word in it.purpose }.id
        val example = Merging.combine(all, id("Miete Dez"), listOf(id("Strom Dez")))
        val l = MergeRules.add(example, MergeRules.from(example, id("Miete Dez"))!!)
        assertEquals(3, l.groups.size)
        assertTrue(l.groups.all { g -> g.txIds.map { i -> l.txs.first { it.id == i }.amount } == listOf(-70000L, -9000L) })
    }

    @Test fun rulesCanBeChanged() {
        val example = Merging.combine(year, year.on("Haus", 12).id, listOf(year.on("Stadtwerke", 12).id, year.on("REWE", 12).id), "Wohnen")
        val l = MergeRules.add(example, example.rule())
        assertTrue(l.groups.all { it.name == "Wohnen" && it.txIds.size == 3 })
        val id = l.mergeRules.single().id
        assertTrue(MergeRules.rename(l, id, "Zuhause").groups.all { it.name == "Zuhause" })
        val fewer = MergeRules.removePart(l, id, 0)
        assertEquals(listOf(0, -2), fewer.mergeRules.single().parts.map { it.days })
        assertTrue(MergeRules.removePart(fewer, id, 0).mergeRules.isEmpty())
        assertEquals(l, Backup.read(Backup.write(l, "geheim".toCharArray()), "geheim".toCharArray()))
        assertFalse("mergeRules" in String(LedgerJson.encode(year)))
    }

    @Test fun rulesWorkWithPayPalInEitherOrder() {
        fun bank(m: Int) = arrayOf(
            row("01.%02d.26".format(m), "Hausverwaltung Nord", "Miete", "-700,00"),
            row("05.%02d.26".format(m), "PayPal Europe S.a.r.l. et Cie S.C.A", "104/PP.1234.PP/. Netflix, Ihr Einkauf bei Netflix", "-12,99"),
        )
        fun payPal(m: Int) = arrayOf(
            pp("03.%02d.2026".format(m), "10:00:00", "Zahlung im Einzugsverfahren mit Zahlungsrechnung", "Netflix", "-12,99", "0,00", "P$m"),
            pp("03.%02d.2026".format(m), "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "12,99", "12,99", "F$m", "P$m"),
        )
        val november = Ledger().add(giro(*bank(11))).add(payPal(*payPal(11)))
        val netflix = november.txs.first { it.name == "Netflix" }
        val example = Merging.combine(november, november.on("Haus", 11).id, listOf(netflix.id))
        val l = MergeRules.add(example, MergeRules.from(example, november.on("Haus", 11).id)!!)
        for (after in listOf(l.add(giro(*bank(12))).add(payPal(*payPal(12))), l.add(payPal(*payPal(12))).add(giro(*bank(12))))) {
            assertEquals(2, after.groups.size)
            assertEquals(2, after.pairs.size)
            assertEquals(71299L, Overview(after).summary(dec).spent)
        }
    }

    @Test fun ownTransfersAreLeftOut() {
        val example = year.combine(12, "Stadtwerke")
        val marked = Merging.setOwnTransfer(example, example.on("Stadtwerke", 11).id, true)
        assertEquals(2, MergeRules.find(marked, marked.rule()).size)
        assertNull(MergeRules.from(year, year.on("Haus", 12).id))
        assertNotNull(MergeRules.from(example, example.on("Stadtwerke", 12).id))
    }

    @Test fun manyYearsAreFast() {
        val rows = (0 until 6000).map { i -> Tx("t$i", "a", LocalDate.of(2016, 1, 1).plusDays(i / 2L), if (i % 3 == 0) -1000L - i % 7 else -500L, "Shop${('a' + i % 26)} ${('a' + i % 5)}x", "") }
        val l = Ledger(accounts = listOf(Account("a", "DKB", AccountKind.DKB_GIRO)), txs = rows).let { Merging.combine(it, "t0", listOf("t1")) }
        val start = System.nanoTime()
        MergeRules.add(l, MergeRules.from(l, "t0")!!)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
    }
}
