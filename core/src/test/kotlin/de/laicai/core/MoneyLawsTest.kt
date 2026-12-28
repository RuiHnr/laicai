package de.laicai.core

import java.math.BigInteger
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The laws proven in `proofs/Money.dfy`, checked on the real code: every small case for dividing and formatting, and
 * thousands of made-up ledgers for merging. The seeds are fixed, so a failure can be repeated.
 */
class MoneyLawsTest {
    private val day = LocalDate.of(2026, 12, 1)

    private fun lists(size: Int, max: Long): Sequence<List<Long>> =
        if (size == 0) sequenceOf(emptyList()) else lists(size - 1, max).flatMap { rest -> (0..max).asSequence().map { rest + it } }

    private fun assertDivides(total: Long, shares: List<Long>) {
        val cents = Splitting.divide(total, shares)
        val sum = shares.fold(BigInteger.ZERO) { a, b -> a + b.toBigInteger() }
        assertEquals("$total by $shares", total, cents.sum())
        for ((c, s) in cents.zip(shares)) {
            val off = c.toBigInteger() * sum - s.toBigInteger() * total.toBigInteger()
            assertTrue("$total by $shares gives $cents", c >= 0 && off.abs() < sum)
        }
    }

    @Test fun dividingNeverLosesACent() {
        for (size in 1..4) for (shares in lists(size, 5)) if (shares.sum() > 0) for (total in 0L..40L) assertDivides(total, shares)
        val r = Random(1)
        repeat(20_000) { assertDivides(r.nextLong(0, Long.MAX_VALUE / 4), List(r.nextInt(1, 7)) { r.nextLong(1, Long.MAX_VALUE / 8) }) }
    }

    @Test fun whatIsWrittenCanBeReadAgain() {
        val r = Random(2)
        val large = List(20_000) { r.nextLong(-1_000_000_000_000, 1_000_000_000_000) }
        for (cents in (-250_000L..250_000L).asSequence() + large) assertEquals(cents, Money.parse(Money.format(cents)))
    }

    private fun Random.ledger(): Ledger {
        val txs = List(nextInt(2, 12)) { i -> Tx("$i", "a", day.minusDays(nextLong(0, 60)), nextLong(-3000, 3000), "Shop ${'a' + nextInt(5)}x") }
        return Ledger(txs = txs, accounts = listOf(Account("a", "a", AccountKind.DKB_GIRO)))
    }

    /** One thing you can do with merges in the app. */
    private fun Random.step(l: Ledger): Ledger {
        val a = l.txs.random(this)
        val b = l.txs.random(this)
        // The app doesn't offer to merge money that only moves between your own accounts.
        val canMerge = a.amount > 0 && b.amount < 0 && Overview(l).let { !it.isTransfer(a) && !it.isTransfer(b) }
        return when (nextInt(8)) {
            0, 1, 2 -> if (canMerge) Merging.merge(l, a.id, b.id, if (nextBoolean()) null else nextLong(1, 4000)) else l
            3, 4 -> Merging.combine(l, a.id, listOf(b.id, l.txs.random(this).id))
            5 -> Merging.setOwnTransfer(l, a.id, nextBoolean())
            6 -> if (nextBoolean()) Merging.takeOut(l, a.id) else Merging.split(l, a.id)
            else -> if (a.amount > 0 && b.amount < 0) Merging.unmerge(l, a.id, b.id) else l
        }
    }

    @Test fun mergingOnlyMovesMoney() {
        repeat(4_000) { seed ->
            val r = Random(seed)
            var l = r.ledger()
            repeat(12) {
                l = r.step(l)
                val name = "seed $seed"
                assertTrue(name, l.allocations.all { it.amount > 0 })
                assertTrue(name, l.txs.filter { it.amount > 0 }.all { Merging.unassigned(l, it) >= 0 })
                val view = Overview(l)
                val counted = view.entries.filter { it.partOf == null && it.kind != EntryKind.TRANSFER }
                assertEquals(name, l.txs.filterNot(view::isTransfer).sumOf { it.amount }, counted.sumOf { it.net })
                val sums = view.summary(Period(java.time.YearMonth.from(day), Span.ALL))
                assertEquals(name, counted.sumOf { it.net }, sums.net)
                assertEquals(name, sums.spent + sums.fixed, sums.byCategory.sumOf { it.second })
                assertEquals(name, sums.received, sums.receivedByCategory.sumOf { it.second })
            }
        }
    }

    @Test fun importingTwiceAddsNothing() {
        repeat(1_500) { seed ->
            val r = Random(seed)
            val rows = List(r.nextInt(1, 25)) { Statement.Row(day.minusDays(r.nextLong(0, 4)), r.nextLong(-3, 3) * 100, "Shop ${'a' + r.nextInt(2)}x", if (r.nextBoolean()) "Kaffee" else "") }
            val file = Statement(AccountKind.DKB_GIRO, "DE1", "DKB account", rows)
            val once = Importer.import(Ledger(), file)
            assertEquals("seed $seed", rows.size, once.ledger.txs.size)
            assertEquals("seed $seed", rows.sumOf { it.amount }, once.ledger.txs.sumOf { it.amount })
            assertEquals("seed $seed", once.ledger, Importer.import(once.ledger, file).ledger)
        }
    }
}
