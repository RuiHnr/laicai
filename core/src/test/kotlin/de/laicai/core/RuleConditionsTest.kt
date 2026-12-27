package de.laicai.core

import de.laicai.core.Condition.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RuleConditionsTest {
    private val giro = Account("DKB_GIRO:1", "DKB", AccountKind.DKB_GIRO)
    private val card = Account("DKB_CARD:2", "Card", AccountKind.DKB_CARD)

    private fun tx(id: String, day: String, cents: Long, name: String, purpose: String = "", iban: String? = null, account: Account = giro) =
        Tx(id, account.id, LocalDate.parse(day), cents, name, purpose, iban)
    private fun ledger(vararg txs: Tx) = Ledger(accounts = listOf(giro, card), txs = txs.sortedByDescending { it.date })
    private fun name(text: String, test: Condition.Test = Condition.Test.CONTAINS) = Condition(Field.NAME, test, text)
    private fun part(vararg blocks: List<Condition>) = RulePart("", "", 0, where = blocks.toList())
    private fun rule(vararg parts: RulePart, timing: Timing = Timing()) = MergeRule("rule1", parts.toList(), timing = timing)
    /** What is shown as one, by the ids of the rows. */
    private fun Ledger.merged(): Set<Set<String>> = Overview(this).entries.filter { it.partOf == null && (it.parts.isNotEmpty() || it.paybacks.isNotEmpty()) }
        .map { e -> (e.txs + e.paybacks.map { it.tx }).map { it.id }.toSet() }.toSet()

    private val aliceAndBob = rule(part(listOf(name("alice"))), part(listOf(name("Bob"))))

    @Test fun aliceAndBobInTheSameMonth() {
        val l = ledger(
            tx("a1", "2026-11-30", -1000, "Alice Beispiel"), tx("b1", "2026-11-02", -500, "BOB  Muster"),
            tx("a2", "2026-12-01", -1000, "Alice Beispiel"), tx("b2", "2026-12-31", 300, "Bob Muster"),
            tx("a3", "2026-10-05", -700, "Alice Beispiel"), tx("c", "2026-12-05", -100, "Carla"),
        )
        assertEquals(listOf(RuleMatch("a2", listOf("b2")), RuleMatch("a1", listOf("b1"))), MergeRules.find(l, aliceAndBob))
        val done = MergeRules.add(l, aliceAndBob)
        assertEquals(setOf(setOf("a1", "b1"), setOf("a2", "b2")), done.merged())
        assertEquals(-1500L, Overview(done).entry("a1")!!.net)
        assertEquals(-700L, Overview(done).entry("a2")!!.net)
        assertEquals(done, MergeRules.applyAll(done).first)
        assertEquals(listOf("a2", "a1"), MergeRules.merged(done, aliceAndBob))
        assertEquals("rule1", MergeRules.covering(done, "a1")!!.id)
        assertNull(MergeRules.covering(Merging.combine(done, "a3", listOf("c")), "a3"))
    }

    @Test fun aPaybackCanComeFirst() {
        val l = ledger(tx("a", "2026-12-01", 7500, "Alice"), tx("b", "2026-12-04", -5000, "Bob's Bistro"), tx("b2", "2026-12-06", -1000, "Bob's Bistro"))
        val done = MergeRules.add(l, aliceAndBob)
        assertEquals(setOf(setOf("a", "b", "b2")), done.merged())
        assertEquals(listOf(1500L), Overview(done).visible.map { it.net })
        // One more arrives after the others were merged.
        val later = done.copy(txs = listOf(tx("b3", "2026-12-20", -2000, "Bob's Bistro"), tx("a9", "2026-12-21", 100, "Alice")) + done.txs)
        val (all, count) = MergeRules.applyAll(later)
        assertEquals(1, count)
        assertEquals(listOf(-400L), Overview(all).visible.map { it.net })
        assertEquals(all, MergeRules.applyAll(all).first)
        val income = ledger(tx("a", "2026-12-01", 100, "Alice"), tx("b", "2026-12-04", 200, "Bob"))
        assertEquals(300L, Overview(MergeRules.add(income, aliceAndBob)).visible.single().net)
    }

    @Test fun deletedOnesAreLeftAlone() {
        val l = ledger(tx("a", "2026-12-10", -1000, "Alice"), tx("b1", "2026-12-01", -1, "Bob"), tx("b2", "2026-12-11", -2, "Bob"))
        val gone = Deleting.delete(l, listOf("b2"))
        assertEquals(setOf(setOf("a", "b1")), MergeRules.add(gone, aliceAndBob).merged())
        assertEquals(emptyList<RuleMatch>(), MergeRules.find(Deleting.delete(gone, listOf("a")), aliceAndBob))
        val closest = aliceAndBob.copy(timing = Timing(all = false))
        assertEquals(setOf(setOf("a", "b1")), MergeRules.add(gone, closest).merged())
    }

    @Test fun allOrOnlyTheClosest() {
        val l = ledger(
            tx("a", "2026-12-10", -1000, "Alice"), tx("b1", "2026-12-01", -1, "Bob"), tx("b2", "2026-12-11", -2, "Bob"), tx("b3", "2026-12-30", -3, "Bob"),
            tx("a2", "2026-12-12", -1000, "Alice"),
        )
        assertEquals(setOf(setOf("a", "a2", "b1", "b2", "b3")), MergeRules.add(l, aliceAndBob).merged())
        val closest = aliceAndBob.copy(timing = Timing(all = false))
        val done = MergeRules.add(l, closest)
        assertEquals("each Bob is used once", setOf("a", "a2"), done.merged().map { m -> m.first { it.startsWith("a") } }.toSet())
        assertEquals(2, done.groups.size)
        assertTrue(done.groups.any { "b2" in it.txIds })
        assertEquals(done, MergeRules.applyAll(done).first)
    }

    @Test fun andBindsStrongerThanOr() {
        val where = part(listOf(name("Alice"), Condition(Field.AMOUNT, from = 1000)), listOf(name("Carla"))).where!!
        val l = Ledger()
        assertTrue(where.match(l, tx("1", "2026-12-01", -1000, "Alice")))
        assertFalse(where.match(l, tx("1", "2026-12-01", -999, "Alice")))
        assertTrue(where.match(l, tx("1", "2026-12-01", -1, "Carla")))
        assertFalse(where.match(l, tx("1", "2026-12-01", -5000, "Bob")))
    }

    @Test fun everyConditionChecksItsField() {
        val t = tx("1", "2026-02-28", -1250, "REWE SAGT DANKE 4711", "Einkauf  Februar", "DE02 1203 0000 0000 2020 51", card)
        val l = ledger(t)
        fun ok(c: Condition) = c.isComplete && c.matches(l, t)
        assertTrue(ok(name("rewe")) && ok(name("Rewe", Condition.Test.IS)) && ok(name("sagt danke")))
        assertTrue(ok(name("Edeka", Condition.Test.NOT)) && !ok(name("rewe", Condition.Test.NOT)) && !ok(name("rew", Condition.Test.IS)))
        val renamed = l.withMerchantName(t, "Supermarkt")
        assertTrue(name("supermarkt").matches(renamed, t) && name("rewe").matches(renamed, t))
        assertTrue(ok(Condition(Field.PURPOSE, text = "einkauf februar")))
        assertTrue(ok(Condition(Field.IBAN, Condition.Test.IS, "de02120300000000202051")) && ok(Condition(Field.IBAN, text = "2020 51")))
        assertTrue(ok(Condition(Field.AMOUNT, from = 1250, to = 1250)) && !ok(Condition(Field.AMOUNT, to = 1249)))
        assertTrue(ok(Condition(Field.ACCOUNT, text = card.id)) && !ok(Condition(Field.ACCOUNT, text = giro.id)))
        assertTrue(ok(Condition(Field.DIRECTION, text = Condition.SPENT)) && !ok(Condition(Field.DIRECTION, text = Condition.RECEIVED)))
        assertTrue(ok(Condition(Field.DAY, from = 25, to = 3)) && ok(Condition(Field.DAY, from = 31)) && !ok(Condition(Field.DAY, from = 1, to = 27)))
        for (c in listOf(name(" "), Condition(Field.AMOUNT), Condition(Field.AMOUNT, from = 5, to = 4), Condition(Field.DAY, from = 32), Condition(Field.IBAN, text = " - "))) assertFalse(c.isComplete)
    }

    @Test fun howCloseTogether() {
        fun merges(a: String, b: String, timing: Timing): Boolean {
            val l = ledger(tx("a", a, -1, "Alice"), tx("b", b, -1, "Bob"))
            val found = listOf(true, false).map { all -> MergeRules.find(l, aliceAndBob.copy(timing = timing.copy(all = all))).size == 1 }
            assertEquals(found[0], found[1])
            return found[0]
        }
        assertTrue(merges("2026-12-01", "2026-12-01", Timing(Timing.Span.DAY)) && !merges("2026-12-01", "2026-12-02", Timing(Timing.Span.DAY)))
        assertTrue(merges("2026-12-28", "2027-01-03", Timing(Timing.Span.WEEK)) && !merges("2026-12-27", "2026-12-28", Timing(Timing.Span.WEEK)))
        assertFalse(merges("2026-12-31", "2027-01-01", Timing(Timing.Span.MONTH)) || merges("2025-12-01", "2026-12-01", Timing(Timing.Span.MONTH)))
        assertTrue(merges("2026-12-31", "2027-01-05", Timing(Timing.Span.DAYS, 5)) && !merges("2026-12-31", "2027-01-06", Timing(Timing.Span.DAYS, 5)))
    }

    @Test fun oneConditionCardMergesEverythingThatFits() {
        val coffee = rule(part(listOf(name("Coffee"))))
        val l = ledger(tx("1", "2026-12-01", -300, "Coffee Bar"), tx("2", "2026-12-09", -300, "Coffee Bar"), tx("3", "2026-11-09", -300, "Coffee Bar"))
        val done = MergeRules.add(l, coffee)
        assertEquals(1, done.groups.size)
        val more = done.copy(txs = listOf(tx("4", "2026-12-20", -350, "Coffee Bar")) + done.txs)
        assertEquals(-950L, MergeRules.applyAll(more).first.let { m -> Overview(m).shownIn("4")!!.net })
        assertFalse("one card needs several", coffee.copy(timing = Timing(all = false)).isComplete)
    }

    @Test fun cardsThatFitTheSameRowsNeedOneEach() {
        val both = rule(part(listOf(name("Amazon"))), part(listOf(name("Amazon"), Condition(Field.DIRECTION, text = Condition.RECEIVED))))
        val only = ledger(tx("1", "2026-12-01", -300, "Amazon"), tx("2", "2026-12-02", -400, "Amazon"))
        assertTrue(MergeRules.find(only, both).isEmpty())
        val refund = ledger(tx("1", "2026-12-01", -300, "Amazon"), tx("2", "2026-12-02", 300, "Amazon"))
        for (all in listOf(true, false)) assertEquals(1, MergeRules.find(refund, both.copy(timing = Timing(all = all))).size)
    }

    @Test fun mergesByHandAndTakenOutOnesStay() {
        val l = ledger(tx("a", "2026-12-01", -1000, "Alice"), tx("b", "2026-12-02", -500, "Bob"), tx("c", "2026-12-03", -100, "Carla"), tx("p", "2026-12-04", 50, "Dora"))
        val byHand = Merging.combine(l, "c", listOf("b"))
        assertTrue(MergeRules.find(byHand, aliceAndBob).isEmpty())
        // The first card's merge grows, and a bill brings its own payback.
        val lead = Merging.merge(Merging.combine(l, "c", listOf("a")), "p", "b")
        val done = MergeRules.add(lead, aliceAndBob)
        assertEquals(setOf(setOf("a", "b", "c", "p")), done.merged())
        assertEquals("c", done.groups.single().txIds.first())
        val out = MergeRules.leaveAlone(Merging.takeOut(done, "b"), listOf("b"))
        assertEquals(out, MergeRules.applyAll(out).first)
        val own = Merging.setOwnTransfer(l, "b", true)
        assertTrue(MergeRules.find(own, aliceAndBob).isEmpty())
    }

    @Test fun olderRulesOpenAsConditionsAndKeepWhatTheyDid() {
        val months = (9..12).flatMap { m ->
            listOf(tx("r$m", "2026-%02d-01".format(m), -70000, "Hausverwaltung Nord GmbH", "Miete"), tx("e$m", "2026-%02d-05".format(m), -9000, "Stadtwerke Berlin", "Strom"), tx("f$m", "2026-%02d-06".format(m), 35000, "Anna", "Anteil"))
        }
        val l = Merging.merge(Merging.combine(ledger(*months.toTypedArray()), "r12", listOf("e12"), "Wohnen"), "f12", "r12", 30000)
        val old = MergeRules.from(l, "r12")!!
        val before = MergeRules.add(l, old)
        val asConditions = MergeRules.asConditions(before, before.mergeRules.single())
        assertTrue(asConditions.isComplete)
        val fresh = MergeRules.add(l, asConditions)
        assertEquals(before.merged(), fresh.merged())
        assertEquals(before.allocations.toSet(), fresh.allocations.toSet())
        assertEquals("nothing changes by opening and saving", before.copy(mergeRules = emptyList()), MergeRules.add(before, asConditions).copy(mergeRules = emptyList()))
        assertEquals(1, MergeRules.add(before, asConditions).mergeRules.size)
        val twice = MergeRules.add(MergeRules.add(l, aliceAndBob.copy(id = "own")), old)
        assertEquals("an own rule isn't replaced by an older kind", 2, twice.mergeRules.size)
    }

    @Test fun savedRulesFromBeforeStillOpen() {
        val json = """{"mergeRules":[{"id":"rule1","parts":[{"key":"haus nord","title":"Haus Nord","amount":-70000},{"key":"strom","title":"Strom","amount":-9000,"days":4}],"skip":["x"]}]}"""
        val rule = LedgerJson.decode(json.toByteArray()).mergeRules.single()
        assertFalse(rule.isCustom)
        assertTrue(rule.isComplete)
        assertFalse("where" in String(LedgerJson.encode(Ledger(mergeRules = listOf(rule)))))
        val own = Ledger(mergeRules = listOf(aliceAndBob.copy(timing = Timing(Timing.Span.DAYS, 9, false))))
        assertEquals(own, Backup.read(Backup.write(own, "geheim".toCharArray()), "geheim".toCharArray()))
        assertFalse(MergeRules.blank(own).isComplete)
        assertEquals("rule2", MergeRules.blank(own).id)
    }

    @Test fun manyTransactionsAreFast() {
        val txs = (0 until 8000).map { i -> tx("t$i", LocalDate.of(2016, 1, 1).plusDays(i / 3L).toString(), if (i % 5 == 0) 900L else -500L - i % 90, "Shop${'a' + i % 26} Nord") }
        val l = ledger(*txs.toTypedArray())
        val busy = rule(part(listOf(name("Shop"))), part(listOf(name("Nord"))))
        val start = System.nanoTime()
        for (all in listOf(true, false)) MergeRules.add(l, busy.copy(timing = Timing(all = all)))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 4000)
    }
}
