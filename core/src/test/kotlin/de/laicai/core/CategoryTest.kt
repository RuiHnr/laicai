package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class CategoryTest {
    private val ledger = Ledger().add(giro(row("21.12.26", "Trattoria Roma", "Tisch 4", "-80,00"), row("20.12.26", "REWE", "Karte", "-43,17")))
    private fun Ledger.of(name: String) = Overview(this).entry(find(name).id)!!
    private val december = YearMonth.of(2026, 12)

    @Test fun readsWhatVersion020Saved() {
        val old = """{"txCategory":{"a":"EATING_OUT"},"merchantCategory":{"rewe":"HEALTH"},"categoryStyles":{"GROCERIES":{"color":6,"icon":"carrot"}}}"""
        val read = LedgerJson.decode(old.toByteArray())
        assertEquals(Category.EATING_OUT, read.txCategory["a"])
        assertEquals(Category.HEALTH, read.merchantCategory["rewe"])
        assertEquals(CategoryStyle(6, "carrot"), read.styleOf(Category.GROCERIES))
        assertEquals(12, read.categories.size)
    }

    @Test fun ownCategoriesAreSavedAndUsed() {
        var l = ledger.withNewCategory()
        val gifts = l.categories.last()
        assertEquals(Category.UNNAMED, l.nameOf(gifts))
        l = l.withName(gifts, " Gifts ").copy(txCategory = mapOf(l.find("REWE").id to gifts))
        val again = LedgerJson.decode(LedgerJson.encode(l))
        assertEquals(l, again)
        assertEquals("Gifts", again.of("REWE").categoryName)
        assertEquals(gifts to 4317L, Overview(again).summary(december).byCategory.last())
        assertTrue(EntryFilter(query = "gifts").matches(again.of("REWE")))
    }

    @Test fun newCategoriesGetDifferentIdsAndColors() {
        val l = ledger.withNewCategory().let { it.withoutCategory(it.categories.last(), Category.OTHER) }.withNewCategory().withNewCategory()
        assertEquals(3, l.ownCategories.toSet().size)
        val colors = l.categories.map { l.styleOf(it).color }
        assertEquals(colors.size, colors.toSet().size)
        assertTrue(colors.all { it in 0 until CategoryStyle.COLORS })
    }

    @Test fun builtInOnesCanBeRenamedAndGoBack() {
        val l = ledger.withName(Category.GROCERIES, "Food")
        assertEquals("Food · Supermarket", l.of("REWE").categoryName)
        assertEquals(ledger, l.withName(Category.GROCERIES, "  "))
    }

    @Test fun deletingMovesTransactionsAndRestoringBringsThemBack() {
        var l = ledger.withoutCategory(Category.GROCERIES, Category.EATING_OUT)
        assertFalse(Category.GROCERIES in l.categories)
        assertEquals(listOf(Category.EATING_OUT to 12317L), Overview(l).summary(december).byCategory)
        l = l.withoutCategory(Category.EATING_OUT, Category.LEISURE)
        assertEquals(listOf(Category.LEISURE to 12317L), Overview(l).summary(december).byCategory)
        assertThrows(IllegalArgumentException::class.java) { l.withoutCategory(Category.LEISURE, Category.GROCERIES) }
        l = l.withRestored(Category.GROCERIES)
        assertEquals(Category.SUPERMARKET, l.of("REWE").category)
        assertEquals(Category.LEISURE, l.of("Trattoria").category)
        assertEquals(Category.RESTAURANT, l.withRestored(Category.EATING_OUT).of("Trattoria").category)
    }

    @Test fun severalAccountsAtOneBankCanBeToldApartAndNamed() {
        val second = giro(row("21.12.26", "Kino", "x", "-10,00")).replace(Fixtures.IBAN, "DE02120300000000209999")
        var l = ledger.add(second)
        assertEquals(listOf("DKB account 2051", "DKB account 9999"), l.accounts.map { l.accounts.nameOf(it) })
        l = l.withAccountName(l.accounts[1].id, " Holiday ")
        assertEquals(listOf("DKB account", "Holiday"), l.accounts.map { l.accounts.nameOf(it) })
        // Importing again keeps the name.
        assertEquals("Holiday", l.add(second).accounts[1].name)
        assertEquals("DKB account", l.withAccountName(l.accounts[1].id, "").accounts[1].name)
    }
}
