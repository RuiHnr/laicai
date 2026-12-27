package de.laicai.core

import de.laicai.core.Category.Companion.GROCERIES
import de.laicai.core.Category.Companion.HEALTH
import de.laicai.core.Category.Companion.LEISURE
import de.laicai.core.Category.Companion.OTHER
import de.laicai.core.Category.Companion.SHOPPING
import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class SplitTest {
    private val base = Ledger(monthlyLimit = 20000).add(
        giro(row("20.12.26", "Zalando SE", "Zwei T-Shirts", "-40,01"), row("21.12.26", "Max Muster", "T-Shirt", "10,00"), row("22.12.26", "Versand Nord", "Porto", "-5,00")),
    ).let { it.withNewCategory() }.let { it.withName(it.categories.last(), "Gifts") }
    private val gifts = base.categories.last()
    private val shirts = base.find("Zalando").id
    private val split = Splitting.set(base, shirts, listOf(SHOPPING to 2001L, gifts to 2000L))
    private val december = YearMonth.of(2026, 12)
    private fun Ledger.shirts() = Overview(this).entry(shirts)!!
    private fun Ledger.summary() = Overview(this).summary(december)

    @Test fun partsAlwaysAddUp() {
        assertEquals(listOf(334L, 333L, 333L), Splitting.evenly(1000, 3))
        assertEquals(listOf(0L, 0L), Splitting.divide(0, listOf(3, 4)))
        assertEquals(listOf(1L, 0L), Splitting.evenly(1, 2))
        for (total in 0L..500L) for (shares in listOf(listOf(1L, 1L, 1L), listOf(7L, 0L, 13L), listOf(99999L, 1L), listOf(Long.MAX_VALUE, Long.MAX_VALUE, 5L))) {
            val parts = Splitting.divide(total, shares)
            assertEquals(total, parts.sum())
            assertTrue(parts.all { it >= 0 })
        }
        assertThrows(IllegalArgumentException::class.java) { Splitting.divide(100, listOf(0, 0)) }
    }

    @Test fun staysOnePurchaseButCountsTowardBoth() {
        val e = split.shirts()
        assertEquals(-4001L, e.net)
        assertEquals(listOf(SHOPPING to 2001L, gifts to 2000L), e.split)
        assertEquals("Shopping + Gifts", e.categoryName)
        assertEquals(Overview(base).visible.size, Overview(split).visible.size)
        val s = split.summary()
        assertEquals(base.summary().spent, s.spent)
        assertEquals(base.summary().left, s.left)
        assertEquals(s.spent, s.spentByCategory.sumOf { it.second })
        assertEquals(2000L, s.spentByCategory.toMap()[gifts])
    }

    @Test fun fixedSplitsAreFixedAsAWhole() {
        val s = split.copy(txFixed = mapOf(shirts to true)).summary()
        assertEquals(4001L, s.fixed)
        assertFalse(gifts in s.spentByCategory.toMap())
        assertEquals(2000L, s.byCategory.toMap()[gifts])
    }

    @Test fun followsPaybacksAndTakingThemOutAgain() {
        val payback = split.find("Max").id
        val merged = Merging.merge(split, payback, shirts)
        assertEquals(listOf(SHOPPING to 1501L, gifts to 1500L), merged.shirts().split)
        assertEquals(split, Merging.unmerge(merged, payback, shirts))
        // Paid back in full: nothing is left to count, but the split isn't forgotten.
        val all = split.copy(allocations = listOf(Allocation(payback, shirts, 4001)))
        assertEquals(listOf(0L, 0L), all.shirts().split.map { it.second })
        assertFalse(gifts in all.summary().byCategory.toMap())
    }

    @Test fun coversTheWholeGroupItLeads() {
        val post = split.find("Versand").id
        val led = Merging.combine(split, shirts, listOf(post))
        assertEquals(4501L, led.shirts().split.sumOf { it.second })
        assertEquals(4501L, led.summary().byCategory.sumOf { it.second })
        assertEquals(2, led.shirts().split.size)
        // Under another lead the split rests, like the category does, and comes back afterwards.
        val under = Merging.combine(split, post, listOf(shirts))
        assertTrue(Overview(under).entry(post)!!.split.isEmpty())
        assertFalse(gifts in under.summary().byCategory.toMap())
        assertEquals(split.shirts(), Merging.split(under, post).shirts())
    }

    @Test fun filtersShowOnlyTheChosenPart() {
        val e = split.shirts()
        assertTrue(EntryFilter(categories = setOf(gifts)).matches(e))
        assertTrue(EntryFilter(categories = setOf(SHOPPING)).matches(e))
        assertFalse(EntryFilter(categories = setOf(GROCERIES)).matches(e))
        assertEquals(-2000L, EntryFilter(categories = setOf(gifts, GROCERIES)).amount(e))
        assertEquals(-4001L, EntryFilter(categories = setOf(gifts, SHOPPING)).amount(e))
        assertEquals(-4001L, EntryFilter().amount(e))
        assertFalse(EntryFilter(categories = setOf(gifts), min = 3000).matches(e))
        assertTrue(EntryFilter(min = 3000).matches(e))
        assertTrue(EntryFilter(query = "gifts zalando").matches(e))
        // What a category's list adds up to is what the ring says.
        val view = Overview(split)
        for ((category, cents) in split.summary().byCategory) {
            val filter = EntryFilter(categories = setOf(category))
            assertEquals(-cents, view.visible.filter(filter::matches).sumOf(filter::amount))
        }
    }

    @Test fun followsDeletedCategories() {
        val l = split.withoutCategory(gifts, HEALTH)
        assertEquals(listOf(SHOPPING, HEALTH), l.shirts().categories)
        // Both parts in one category: not split any more, and not in the category from before the split either.
        val one = split.copy(txCategory = mapOf(shirts to LEISURE)).withoutCategory(gifts, SHOPPING)
        assertTrue(one.shirts().split.isEmpty())
        assertEquals(SHOPPING, one.shirts().category)
        assertEquals("Shopping", one.shirts().categoryName)
        assertEquals(split.shirts().split, one.withRestored(gifts).shirts().split)
    }

    @Test fun removingGoesBackToTheOldCategory() {
        assertEquals(base, Splitting.remove(split, shirts))
        assertEquals(base, Splitting.set(split, shirts, listOf(OTHER to 4001L)))
        assertThrows(IllegalArgumentException::class.java) { Splitting.set(base, shirts, listOf(OTHER to 1L, OTHER to 2L)) }
        assertThrows(IllegalArgumentException::class.java) { Splitting.set(base, shirts, listOf(OTHER to 0L, GROCERIES to 2L)) }
    }

    @Test fun isSavedAndOldDataStillLoads() {
        assertEquals(split, LedgerJson.decode(LedgerJson.encode(split)))
        assertEquals(split, Backup.read(Backup.write(split, "secret".toCharArray()), "secret".toCharArray()))
        assertTrue(LedgerJson.decode(LedgerJson.encode(base)).splits.isEmpty())
        assertFalse("splits" in String(LedgerJson.encode(base)))
    }

    @Test fun movesToThePayPalPurchaseWhenPaired() {
        var l = Ledger().add(giro(row("22.12.26", "PayPal Europe S.a.r.l. et Cie S.C.A", "104/PP.1234.PP/. Zalando, Ihr Einkauf bei Zalando", "-40,00")))
        l = Splitting.set(l, l.txs.single().id, listOf(SHOPPING to 3000L, HEALTH to 1000L))
        l = l.add(
            payPal(
                pp("21.12.2026", "12:00:00", "PayPal Express-Zahlung", "Zalando", "-40,00", "-40,00", "A1"),
                pp("21.12.2026", "12:00:00", "Bankgutschrift auf PayPal-Konto", "", "40,00", "0,00", "A2", "A1"),
            ),
        )
        assertEquals(1, l.pairs.size)
        val shown = Overview(l).visible.single()
        assertEquals("Zalando", shown.tx.name)
        assertEquals(listOf(SHOPPING to 3000L, HEALTH to 1000L), shown.split)
    }
}
