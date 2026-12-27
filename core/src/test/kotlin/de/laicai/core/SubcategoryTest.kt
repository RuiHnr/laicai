package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class SubcategoryTest {
    private val ledger = Ledger().add(
        giro(
            row("21.12.26", "Trattoria Roma", "Tisch 4", "-80,00"), row("20.12.26", "Starbucks", "Karte", "-5,00"),
            row("19.12.26", "Ratskeller", "Karte", "-10,00"), row("18.12.26", "Muster GmbH", "Lohn/Gehalt 12.2026", "2.000,00"),
            row("17.12.26", "Erika Beispiel", "Für dich", "300,00"), row("16.12.26", "Zalando SE", "Retoure", "40,00"),
        ),
    )
    private fun Ledger.of(name: String) = Overview(this).entry(find(name).id)!!
    private fun Ledger.december() = Overview(this).summary(YearMonth.of(2026, 12))
    private fun Ledger.sorted(name: String, category: Category, everywhere: Boolean = false) = withCategory(find(name), category, everywhere)

    @Test fun mainCategoriesAddUpTheirSubcategories() {
        val l = ledger.sorted("Ratskeller", Category.EATING_OUT)
        val s = l.december()
        assertEquals(listOf(Category.EATING_OUT to 9500L), s.byCategory)
        assertEquals(listOf(Category.RESTAURANT to 8000L, Category.EATING_OUT to 1000L, Category.COFFEE to 500L), s.parts(Category.EATING_OUT, false))
        assertTrue(ledger.december().parts(Category.OTHER, true).isEmpty())
    }

    @Test fun aMainCategoryFiltersItsSubcategoriesToo() {
        val shown = Overview(ledger).visible
        fun names(c: Category) = shown.filter(EntryFilter(categories = setOf(c))::matches).map { it.title }.toSet()
        assertEquals(setOf("Trattoria Roma", "Starbucks"), names(Category.EATING_OUT))
        assertEquals(setOf("Starbucks"), names(Category.COFFEE))
        assertEquals(setOf("Muster"), names(Category.SALARY))
        assertEquals(-500L, EntryFilter(categories = setOf(Category.EATING_OUT)).amount(ledger.of("Starbucks")))
        assertTrue(EntryFilter(query = "eating coffee").matches(ledger.of("Starbucks")))
    }

    @Test fun ownSubcategories() {
        var l = ledger.withNewCategory(Category.CASH)
        val sub = l.subcategories(Category.CASH).single()
        assertEquals(Category.CASH, sub.parent)
        assertFalse(sub in l.categories)
        assertEquals("Cash · New subcategory", l.fullNameOf(sub))
        l = l.withName(sub, "Market").withStyle(sub, CategoryStyle(2, "carrot")).sorted("Ratskeller", sub)
        assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
        assertEquals("Cash · Market", l.of("Ratskeller").categoryName)
        // The color stays the parent's, also when that changes.
        l = l.withStyle(Category.CASH, CategoryStyle(20, "coins"))
        assertEquals(CategoryStyle(20, "carrot"), l.styleOf(sub))
        // An own main category can have some too, and ids never repeat.
        l = l.withNewCategory().let { it.withNewCategory(it.categories.last()) }
        assertEquals(1, l.subcategories(l.categories.last()).size)
        assertEquals(l.ownCategories.size, l.ownCategories.toSet().size)
        assertThrows(IllegalArgumentException::class.java) { l.withNewCategory(sub) }
    }

    @Test fun deletedSubcategoriesGoToTheParentOrASibling() {
        var l = ledger.withoutCategory(Category.COFFEE, Category.DRINKS)
        assertEquals(Category.DRINKS, l.of("Starbucks").category)
        l = l.withoutCategory(Category.DRINKS, Category.EATING_OUT)
        assertEquals(Category.EATING_OUT, l.of("Starbucks").category)
        // Deleting the parent takes all of it along, and bringing it back returns it.
        val gone = l.withoutCategory(Category.EATING_OUT, Category.LEISURE)
        assertEquals(Category.LEISURE, gone.of("Trattoria").category)
        assertEquals(Category.LEISURE, gone.of("Starbucks").category)
        assertEquals(l, gone.withRestored(Category.EATING_OUT))
        assertEquals(Category.COFFEE, l.withRestored(Category.COFFEE).of("Starbucks").category)
        assertThrows(IllegalArgumentException::class.java) { ledger.withoutCategory(Category.EATING_OUT, Category.COFFEE) }
        assertThrows(IllegalArgumentException::class.java) { ledger.withoutCategory(Category.OTHER, Category.SALARY) }
    }

    @Test fun aPurchaseCanBeSplitBetweenSubcategories() {
        val id = ledger.find("Trattoria").id
        val l = Splitting.set(ledger, id, listOf(Category.RESTAURANT to 5000L, Category.DRINKS to 3000L))
        assertEquals("Eating out · Restaurant + Eating out · Drinks", l.of("Trattoria").categoryName)
        assertEquals(8500L, l.december().byCategory.first { it.first == Category.EATING_OUT }.second)
        assertEquals(-8000L, EntryFilter(categories = setOf(Category.EATING_OUT)).amount(l.of("Trattoria")))
        assertEquals(-3000L, EntryFilter(categories = setOf(Category.DRINKS)).amount(l.of("Trattoria")))
        val merged = l.withoutCategory(Category.DRINKS, Category.RESTAURANT)
        assertTrue(merged.of("Trattoria").split.isEmpty())
        assertEquals(Category.RESTAURANT, merged.of("Trattoria").category)
    }

    @Test fun incomeHasItsOwnCategories() {
        assertEquals(listOf(Category.SALARY to 200000L, Category.OTHER_INCOME to 30000L, Category.MONEY_BACK to 4000L), ledger.december().receivedByCategory)
        val l = ledger.sorted("Erika", Category.ALLOWANCE, everywhere = true)
        assertEquals("Allowance", l.of("Erika").categoryName)
        assertEquals(l.december().received, l.december().receivedByCategory.sumOf { it.second })
        val own = l.withNewCategory(income = true)
        val new = own.incomeCategories.last()
        assertTrue(new.isIncome && new !in own.categories)
        assertEquals(new, own.sorted("Muster", new).of("Muster").category)
        val sub = own.withNewCategory(Category.SALARY).subcategories(Category.SALARY).single()
        assertTrue(sub.isIncome)
    }

    @Test fun refundsAndPurchasesAtOneShopStayApart() {
        val l = ledger.add(giro(row("22.12.26", "Zalando SE", "Schuhe", "-90,00")))
        fun Ledger.both() = txs.filter { "Zalando" in it.name }.associate { (it.amount > 0) to Overview(this).entry(it.id)!!.category }
        val refund = l.txs.first { "Zalando" in it.name && it.amount > 0 }
        val purchase = l.txs.first { "Zalando" in it.name && it.amount < 0 }
        val both = l.withCategory(refund, Category.OTHER_INCOME, true).withCategory(purchase, Category.HOME, true)
        assertEquals(mapOf(true to Category.OTHER_INCOME, false to Category.HOME), both.both())
    }

    @Test fun anAllowanceIsNotSuggestedAsAPayback() {
        val l = Ledger().add(giro(row("21.12.26", "Trattoria Roma", "Tisch 4", "-80,00"), row("22.12.26", "Anna Beispiel", "Pizza", "40,00")))
        assertEquals(1, Suggestions.of(Overview(l)).size)
        assertTrue(Suggestions.of(Overview(l.withCategory(l.find("Anna"), Category.ALLOWANCE, true))).isEmpty())
    }

    @Test fun categoriesCanBeReordered() {
        val order = ledger.categories.let { it.drop(3).take(1) + it.take(3) + it.drop(4) }
        var l = ledger.withOrder(order).withNewCategory()
        assertEquals(order, l.categories.dropLast(1))
        assertEquals(l.ownCategories, l.categories.takeLast(1))
        assertEquals(ledger.incomeCategories, l.incomeCategories)
        l = l.withOrder(l.subcategories(Category.EATING_OUT).reversed())
        assertEquals(Category.TAKEAWAY, l.subcategories(Category.EATING_OUT).first())
        assertEquals(order, l.categories.dropLast(1))
        assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
        // Deleting, moving the others and bringing it back loses nothing.
        assertEquals(l.categories.toSet(), l.withoutCategory(Category.SHOPPING, Category.OTHER).let { it.withOrder(it.categories.reversed()) }.withRestored(Category.SHOPPING).categories.toSet())
        assertThrows(IllegalArgumentException::class.java) { l.withOrder(listOf(Category.SHOPPING, Category.SALARY)) }
        // Both kinds can be mixed, and stay so when one of them is put in another order.
        val mixed = l.mainCategories.let { listOf(it.last()) + it.dropLast(1) }
        val m = l.withOrder(mixed)
        assertEquals(mixed, m.mainCategories)
        assertEquals(mixed.filter { it.isIncome }, m.incomeCategories)
        val turned = m.withOrder(m.categories.reversed())
        assertEquals(m.categories.reversed(), turned.categories)
        assertEquals(mixed.map { it.isIncome }, turned.mainCategories.map { it.isIncome })
    }

    @Test fun everyBuiltInSubcategoryHasAnIconAndAParent() {
        assertEquals(Category.builtInSubs.keys, CategoryStyle.subIcons.keys)
        assertTrue(Category.builtInSubs.keys.all { it.parent in Category.builtIn })
        for (c in ledger.categories) assertEquals(ledger.subcategories(c).size, ledger.subcategories(c).map { ledger.styleOf(it).icon }.toSet().size)
        assertNull(ledger.originalStyleOf(Category("OWN_1")))
    }

    /** Settings from before there were subcategories mean the same as they did. */
    @Test fun readsWhatVersion050Saved() {
        val id = ledger.find("Trattoria").id
        val old = """{"txCategory":{"$id":"LEISURE"},"merchantCategory":{"starbucks":"EATING_OUT","zalando":"SHOPPING"},"ownCategories":["OWN_1"],"categoryNames":{"OWN_1":"Pets"},
            "deletedCategories":{"HEALTH":"OTHER"},"splits":{"x":[{"category":"OWN_1","share":1},{"category":"GROCERIES","share":2}]}}"""
        val read = LedgerJson.decode(old.toByteArray()).copy(accounts = ledger.accounts, txs = ledger.txs)
        assertEquals(1, read.version)
        assertEquals(Category.LEISURE, read.of("Trattoria").category)
        assertEquals(Category.EATING_OUT, read.of("Starbucks").category)
        assertTrue(read.of("Zalando").category.isIncome)
        assertEquals("Pets", read.nameOf(read.categories.last()))
        assertEquals(12, read.categories.size)
        assertEquals(6, read.incomeCategories.size)
    }

    /** A payback larger than the bill turns it into income, with an income category. The bill's own one is kept. */
    @Test fun aBillThatBroughtInMoreIsMoneyBack() {
        val bill = ledger.find("Ratskeller"); val payback = ledger.find("Erika")
        val start = Splitting.set(ledger, bill.id, listOf(Category.RESTAURANT to 600L, Category.DRINKS to 400L))
        val l = Merging.combine(start, bill.id, listOf(payback.id))
        val e = l.of("Ratskeller")
        assertEquals(EntryKind.INCOME, e.kind)
        assertEquals(29000L, e.net)
        assertEquals("Money back", e.categoryName)
        val s = l.december()
        assertEquals(s.received, s.receivedByCategory.sumOf { it.second })
        val gift = l.withCategory(bill, Category.INCOME_GIFTS, everywhere = true)
        assertEquals(Category.INCOME_GIFTS, gift.of("Ratskeller").category)
        assertEquals(start.of("Ratskeller").categories, Merging.unmerge(gift, payback.id, bill.id).of("Ratskeller").categories)
        // The same when the bill leads several rows.
        val group = Merging.combine(l, bill.id, listOf(ledger.find("Starbucks").id)).of("Ratskeller")
        assertEquals(28500L, group.net)
        assertEquals(Category.MONEY_BACK, group.category)
    }

    /** Two bills from different accounts shown as one, where only one of them was paid back, and too much. */
    @Test fun oneAccountOfAMergedRowGetsTheRightKind() {
        val coffee = ledger.find("Starbucks"); val dinner = ledger.find("Trattoria"); val payback = ledger.find("Erika")
        val apart = ledger.copy(txs = ledger.txs.map { if (it.id == coffee.id) it.copy(accountId = "other", amount = -30000) else it })
        val l = Merging.combine(Merging.combine(apart, dinner.id, listOf(payback.id)), dinner.id, listOf(coffee.id))
        val whole = l.of("Trattoria")
        assertEquals(EntryKind.SPENDING, whole.kind)
        assertEquals(-8000L, whole.net)
        val month = YearMonth.of(2026, 12)
        val giro = Overview(l).summary(month, setOf(dinner.accountId))
        assertEquals(listOf(Category.SALARY to 200000L, Category.MONEY_BACK to 26000L), giro.receivedByCategory)
        assertEquals(giro.received, giro.receivedByCategory.sumOf { it.second })
        assertEquals(giro.spent, giro.spentByCategory.sumOf { it.second })
        assertEquals(30000L, Overview(l).summary(month, setOf("other")).spent)
    }
}
