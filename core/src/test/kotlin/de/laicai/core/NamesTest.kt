package de.laicai.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    private fun tx(id: String, name: String, amount: Long = -1000, purpose: String = "") = Tx(id, "giro", LocalDate.of(2026, 12, 5), amount, name, purpose)
    private val base = Ledger(
        accounts = listOf(Account("giro", "Giro", AccountKind.DKB_GIRO)),
        txs = listOf(
            tx("r1", "REWE SAGT DANKE 4711"), tx("r2", "REWE.Koeln Sued//Koeln/DE"), tx("r3", "Rewe sagt danke. 40123"),
            tx("e1", "sp.elbenwald/cottbus"), tx("e2", "SP.ELBENWALD/COTTBUS"), tx("b", "Bäckerei Schmidt"), tx("m", "Anna Drewe"), tx("p", "Max Muster", 4000),
        ),
    )
    private fun Ledger.titles(vararg ids: String) = ids.map { id -> titleOf(txs.first { it.id == id }) }
    private fun Ledger.search(typed: String) = Overview(this).names().search(typed).map { it.title }
    private fun Ledger.category(id: String) = Overview(this).entry(id)!!.category
    private fun rule(text: String) = CategoryRule("sort1", listOf(listOf(Condition(text = text))), Category.TRAVEL)

    @Test fun typingFindsTheCleanName() {
        assertEquals("the exact name is offered too", listOf("REWE", "Anna Drewe"), base.search("rewe"))
        assertEquals("REWE", base.search("REWE").first())
        assertEquals("the bank's spelling leads there too", listOf("REWE"), base.search("sagt dan"))
        assertEquals("a typo", listOf("Bäckerei Schmidt"), base.search("bäkerei"))
        assertEquals(emptyList<String>(), base.search("xyz"))
        assertEquals(3, Overview(base).names().first { it.title == "REWE" }.count)
        assertTrue("deleted ones are gone", "Max Muster" !in base.copy(deleted = setOf("p")).search(""))
    }

    @Test fun aPickedNameMatchesEverythingUnderIt() {
        for (n in Overview(base).names()) {
            val all = base.txs.filter { base.titleOf(it) == n.title }
            assertTrue(n.title, all.isNotEmpty() && all.all { Condition(text = n.title).matches(base, it) && Condition(test = Condition.Test.IS, text = n.title).matches(base, it) })
        }
    }

    @Test fun oneNameForEverySpelling() {
        val old = base.titles("e1").single()
        val named = base.withNameFor(old, "Elbenwald")
        assertEquals(listOf("Elbenwald"), named.titles("e1", "e2").distinct())
        assertEquals("new ones too", "Elbenwald", named.titleOf(tx("e3", "SP.Elbenwald/Berlin")))
        val name = Overview(named).names().first { it.title == "Elbenwald" }
        assertTrue(name.renamed && old in name.originals && name.count == 2)
        assertEquals(base.merchantNames, named.withNameFor("Elbenwald", " ").merchantNames)
        assertEquals("the original one again", base.merchantNames, base.withNameFor("Bäckerei Schmidt", "Bakery").withNameFor("Bakery", "Bäckerei Schmidt").merchantNames)
    }

    @Test fun allOfAShopWithSeveralKeysIsRenamed() {
        assertTrue(base.txs.filter { it.id in setOf("r1", "r2") }.map(Merchants::key).distinct().size == 2)
        assertEquals(listOf("Supermarket"), base.withMerchantName(base.txs[0], "Supermarket").titles("r1", "r2", "r3").distinct())
    }

    @Test fun everyNameIsListedOnce() {
        val both = base.withNameFor("Bäckerei Schmidt", "Friends").withNameFor("Anna Drewe", "Friends")
        assertEquals(1, Overview(both.copy(deleted = setOf("b"))).names().count { it.title == "Friends" })
        assertEquals(0, Overview(both.copy(deleted = setOf("b", "m"))).names().single { it.title == "Friends" }.count)
    }

    @Test fun rulesFollowARename() {
        val first = base.withNameFor(base.titles("e1").single(), "Elbenwald")
        val ruled = CategoryRules.save(first, rule("Elbenwald"))
        val again = ruled.withNameFor("Elbenwald", "Fan shop")
        assertEquals("Fan shop", again.categoryRules.single().where[0][0].text)
        assertEquals(Category.TRAVEL, again.category("e1"))
        val back = again.withNameFor("Fan shop", "")
        assertEquals(Category.TRAVEL, back.category("e1"))
        val two = base.withNameFor("Bäckerei Schmidt", "Friends").withNameFor("Anna Drewe", "Friends")
        val split = CategoryRules.save(two, rule("friends")).withNameFor("Friends", "")
        assertEquals("different names again", listOf(Category.TRAVEL, Category.TRAVEL), listOf(split.category("b"), split.category("m")))
        val not = CategoryRules.save(two, CategoryRule("sort1", listOf(listOf(Condition(test = Condition.Test.NOT, text = "Friends"))), Category.TRAVEL)).withNameFor("Friends", "")
        assertTrue(not.category("b") != Category.TRAVEL && not.category("m") != Category.TRAVEL && not.category("e1") == Category.TRAVEL)
        assertEquals("words that aren't the name stay", "elben", CategoryRules.save(first, rule("elben")).withNameFor("Elbenwald", "Fan shop").categoryRules.single().where[0][0].text)
    }

    @Test fun choicesForAShopAreListed() {
        val r1 = base.txs[0]
        val l = base.withCategory(r1, Category.LEISURE, everywhere = true).withCategory(base.txs[1], Category.LEISURE, everywhere = true)
            .withCategory(base.txs[7], Category.INCOME_GIFTS, everywhere = true)
        val (gift, rewe) = Overview(l).shopCategories()
        assertEquals("Max Muster" to Category.INCOME_GIFTS, gift.title to gift.category)
        assertEquals("one row for one name", setOf("r1", "r2", "r3"), rewe.entries.map { it.tx.id }.toSet())
        val moved = l.withShopCategory(rewe.keys, Category.HEALTH)
        assertEquals(listOf(Category.HEALTH, Category.HEALTH), listOf(moved.category("r1"), moved.category("r2")))
        val gone = moved.withoutShopCategory(rewe.keys, income = false).withoutShopCategory(gift.keys, income = true)
        assertEquals(emptyList<ShopCategory>(), Overview(gone).shopCategories())
        assertEquals(base.category("r1"), gone.category("r1"))
        assertEquals("a rule and a single choice go first", listOf("r3"), Overview(CategoryRules.save(l.withCategory(r1, Category.CASH, false), rule("koeln"))).shopCategories().first { it.title == "REWE" }.entries.map { it.tx.id })
    }

    @Test fun choicesWithoutTransactionsStayVisible() {
        val shop = Overview(base.withCategory(base.txs[5], Category.CASH, true).copy(txs = emptyList())).shopCategories().single()
        assertEquals("Bäckerei schmidt" to 0, shop.title to shop.entries.size)
    }
}
