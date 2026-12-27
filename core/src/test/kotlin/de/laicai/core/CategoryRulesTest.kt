package de.laicai.core

import de.laicai.core.Condition.Field
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryRulesTest {
    private val day = LocalDate.of(2026, 12, 5)
    private fun tx(id: String, amount: Long, name: String, date: LocalDate = day) = Tx(id, "giro", date, amount, name)
    private val base = Ledger(
        accounts = listOf(Account("giro", "Giro", AccountKind.DKB_GIRO)),
        txs = listOf(tx("small", -1500, "Amazon"), tx("large", -25000, "Amazon"), tx("other", -900, "Unknown Shop"), tx("in", 5000, "Amazon"), tx("bob", 3000, "Bob Meyer")),
    )
    private fun rule(id: String, category: Category, vararg conditions: Condition) = CategoryRule(id, listOf(conditions.toList()), category)
    private fun named(text: String) = Condition(Field.NAME, text = text)
    private val expensive = rule("sort1", Category.ELECTRONICS, named("amazon"), Condition(Field.AMOUNT, from = 10000))
    private fun Ledger.of(id: String) = Overview(this).entry(id)!!.category

    @Test fun conditionsDecide() {
        val l = CategoryRules.save(base, expensive)
        assertEquals(Category.ELECTRONICS, l.of("large"))
        assertEquals(Category.SHOPPING, l.of("small"))
        assertEquals(base.of("in"), l.of("in"))
        val new = l.copy(txs = l.txs + tx("later", -30000, "Amazon", day.plusDays(9)))
        assertEquals(Category.ELECTRONICS, new.of("later"))
        assertEquals(Category.SHOPPING, CategoryRules.delete(l, "sort1").of("large"))
    }

    @Test fun orJoinsBlocks() {
        val l = CategoryRules.save(base, CategoryRule("sort1", listOf(listOf(named("unknown")), listOf(named("amazon"), Condition(Field.AMOUNT, to = 2000))), Category.LEISURE))
        assertEquals(listOf(Category.LEISURE, Category.SHOPPING, Category.LEISURE), listOf("small", "large", "other").map { l.of(it) })
    }

    @Test fun theHighestRuleWins() {
        val all = rule("sort2", Category.TRAVEL, named("amazon"))
        val l = CategoryRules.save(CategoryRules.save(base, expensive), all)
        assertEquals(listOf("sort2", "sort1"), l.categoryRules.map { it.id })
        assertEquals(Category.TRAVEL, l.of("large"))
        val turned = CategoryRules.order(l, listOf("sort1", "sort2"))
        assertEquals(Category.ELECTRONICS, turned.of("large"))
        assertEquals(Category.TRAVEL, turned.of("small"))
        val changed = CategoryRules.save(turned, all.copy(category = Category.HEALTH))
        assertEquals(listOf("sort1", "sort2"), changed.categoryRules.map { it.id })
        assertEquals(1, CategoryRules.effect(turned, all).higher)
    }

    @Test fun yourOwnChoiceForOneComesFirst() {
        val large = base.txs[1]
        val l = CategoryRules.save(base.withCategory(large, Category.HOME, everywhere = false), expensive)
        assertEquals(Category.HOME, l.of("large"))
        assertNull(CategoryRules.of(l, Overview(l).entry("large")!!))
        assertEquals(1, CategoryRules.effect(base.withCategory(large, Category.HOME, everywhere = false), expensive).byHand)
    }

    @Test fun aRuleGoesBeforeAWholeShop() {
        val small = base.txs[0]
        val large = base.txs[1]
        val l = CategoryRules.save(base.withCategory(small, Category.LEISURE, everywhere = true), expensive)
        assertEquals(Category.LEISURE, l.of("small"))
        assertEquals(Category.ELECTRONICS, l.of("large"))
        // Choosing it on a ruled one has to do something there too.
        val chosen = l.withCategory(large, Category.HOME, everywhere = true)
        assertEquals(Category.HOME, chosen.of("large"))
        assertEquals(Category.HOME, chosen.of("small"))
        assertTrue("small" !in chosen.txCategory)
    }

    @Test fun incomeAndSpendingStayApart() {
        val gift = rule("sort1", Category.INCOME_GIFTS, named("bob"))
        val l = CategoryRules.save(base.copy(txs = base.txs + tx("toBob", -2000, "Bob Meyer")), gift)
        assertEquals(Category.INCOME_GIFTS, l.of("bob"))
        assertEquals(Category.OTHER, l.of("toBob"))
        assertEquals(1, CategoryRules.count(Overview(l), gift))
        val back = l.withCategory(l.txs.first { it.id == "bob" }, Category.SALARY, everywhere = true)
        assertEquals(Category.SALARY, back.of("bob"))
    }

    @Test fun aBillThatBroughtInMoreIsNotIncomeFromThere() {
        val l = CategoryRules.save(base.copy(allocations = listOf(Allocation("bob", "small", 3000))), rule("sort1", Category.SALARY, named("amazon")))
        assertEquals(Category.MONEY_BACK, l.of("small"))
        assertEquals(Category.SALARY, l.of("in"))
    }

    @Test fun mergedRowsFollowTheLeadingOne() {
        val l = CategoryRules.save(base.copy(groups = listOf(TxGroup(listOf("large", "other")))), expensive)
        assertEquals(Category.ELECTRONICS, l.of("large"))
        assertEquals(-25900, Overview(l).entry("large")!!.net)
    }

    @Test fun splitsStay() {
        val split = Splitting.set(base, "large", listOf(Category.HOME to 10000L, Category.CLOTHES to 15000L))
        val l = CategoryRules.save(split, expensive)
        assertEquals(listOf(Category.HOME, Category.CLOTHES), Overview(l).entry("large")!!.categories)
        assertEquals(1, CategoryRules.effect(split, expensive).byHand)
    }

    @Test fun theEffectIsWhatSavingDoes() {
        val all = rule("sort1", Category.TRAVEL, named("a"))
        val effect = CategoryRules.effect(base, all)
        val before = Overview(base)
        val after = Overview(CategoryRules.save(base, all))
        val changed = after.visible.filter { it.category != before.entry(it.tx.id)!!.category }.map { it.tx.id }
        assertEquals(setOf("small", "large"), changed.toSet())
        assertEquals(changed.toSet(), effect.sorted.map { it.entry.tx.id }.toSet())
        assertEquals(setOf(Category.SHOPPING), effect.sorted.map { it.before }.toSet())
        // The same once it is saved, so that it can still be looked at.
        assertEquals(effect.sorted.map { it.before }, CategoryRules.effect(CategoryRules.save(base, all), all).sorted.map { it.before })
        val skipping = all.copy(skip = setOf("small"))
        assertEquals(Category.SHOPPING, CategoryRules.save(base, skipping).of("small"))
        assertEquals(2, CategoryRules.effect(base, skipping).sorted.size)
    }

    @Test fun deletedCategoriesPassTheirRulesOn() {
        val l = CategoryRules.save(base, expensive).withoutCategory(Category.ELECTRONICS, Category.SHOPPING)
        assertEquals(Category.SHOPPING, l.of("large"))
    }

    @Test fun unfinishedRulesDoNothing() {
        val blank = CategoryRules.blank(base)
        assertTrue(!blank.isComplete && blank.id.startsWith(CategoryRules.ID))
        assertTrue(!blank.copy(category = Category.TRAVEL).isComplete)
        assertEquals(CategoryRules.Effect(emptyList()), CategoryRules.effect(base, blank))
        val from = CategoryRules.from(base, Overview(base).entry("large")!!)
        assertTrue(from.isComplete)
        assertEquals(2, CategoryRules.count(Overview(base), from))
    }

    @Test fun rulesAreInTheBackup() {
        val l = CategoryRules.save(base, expensive)
        assertEquals(l, Backup.read(Backup.write(l, "secret".toCharArray()), "secret".toCharArray()))
    }

    @Test fun manyRulesAreFast() {
        val many = base.copy(txs = List(8000) { tx("t$it", -1000L - it, "Shop ${it % 300} Berlin", day.minusDays(it / 8L)) })
        val ruled = many.copy(categoryRules = List(30) { rule("sort$it", Category.TRAVEL, named("shop ${900 + it}"), Condition(Field.PURPOSE, text = "x")) })
        Overview(ruled)
        val start = System.nanoTime()
        Overview(ruled)
        val ms = (System.nanoTime() - start) / 1_000_000
        println("rules took $ms ms")
        assertTrue("$ms ms", ms < 1500)
    }
}
