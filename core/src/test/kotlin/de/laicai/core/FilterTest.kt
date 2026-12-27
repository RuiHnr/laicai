package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterTest {
    private val ledger = Ledger()
        .add(giro(row("21.12.26", "Trattoria Roma", "Tisch 4", "-80,00"), row("20.12.26", "REWE", "Karte", "-43,17"), row("23.12.26", "Max Muster", "Essen", "20,00"), row("01.12.26", "Hausverwaltung", "Miete", "-720,00")))
        .add(payPal(pp("21.12.2026", "18:00:00", "Handyzahlung", "Ben Beispiel", "9,00", "9,00", "M1")))
        .let { it.copy(txFixed = mapOf(it.find("Hausverwaltung").id to true)) }

    private fun Ledger.titles(f: EntryFilter) = Overview(this).visible.filter(f::matches).map { it.title }.toSet()

    @Test fun emptyFilterShowsEverything() = assertEquals(5, ledger.titles(EntryFilter()).size)

    @Test fun byAccount() {
        val payPal = ledger.accounts.first { it.kind == AccountKind.PAYPAL }.id
        assertEquals(setOf("Ben Beispiel"), ledger.titles(EntryFilter(accounts = setOf(payPal))))
    }

    @Test fun severalCategoriesAddUpAndLeaveOutIncome() =
        assertEquals(setOf("Trattoria Roma", "REWE"), ledger.titles(EntryFilter(categories = setOf(Category.EATING_OUT, Category.GROCERIES))))

    @Test fun incomeDoesNotSneakIntoItsGuessedCategory() =
        assertEquals(emptySet<String>(), ledger.titles(EntryFilter(categories = setOf(Category.OTHER))))

    @Test fun byDirectionAndFixed() {
        assertEquals(setOf("Max Muster", "Ben Beispiel"), ledger.titles(EntryFilter(direction = EntryFilter.Direction.RECEIVED)))
        assertEquals(setOf("Hausverwaltung"), ledger.titles(EntryFilter(fixed = true)))
        assertEquals(setOf("Trattoria Roma", "REWE"), ledger.titles(EntryFilter(fixed = false)))
    }

    @Test fun amountUsesYourShareAfterMerging() {
        val merged = Merging.merge(ledger, ledger.find("Max").id, ledger.find("Trattoria").id)
        assertEquals(setOf("Trattoria Roma"), merged.titles(EntryFilter(min = 6000, max = 6000)))
        assertEquals(setOf("Trattoria Roma"), merged.titles(EntryFilter(mergedOnly = true)))
    }

    @Test fun mergedRowsAreFoundByAnyOfTheirParts() {
        val payPal = ledger.accounts.first { it.kind == AccountKind.PAYPAL }.id
        val both = Merging.combine(ledger, ledger.find("Max").id, listOf(ledger.find("Ben").id), "Friends")
        assertEquals(setOf("Friends"), both.titles(EntryFilter(accounts = setOf(payPal))))
        assertEquals(setOf("Friends"), both.titles(EntryFilter(query = "beispiel")))
        assertEquals(setOf("Friends"), both.titles(EntryFilter(mergedOnly = true)))
    }

    @Test fun splitWithoutFixedCostsAddsUpToSpent() {
        val s = Overview(ledger).summary(java.time.YearMonth.of(2026, 12))
        assertEquals(s.spent, s.spentByCategory.sumOf { it.second })
        assertEquals(s.spent + s.fixed, s.byCategory.sumOf { it.second })
    }

    @Test fun monthOfEachAccountAddsUpToTheWhole() {
        val month = java.time.YearMonth.of(2026, 12)
        val whole = Overview(ledger).summary(month)
        val each = ledger.accounts.map { Overview(ledger).summary(month, setOf(it.id)) }
        assertEquals(whole.spent, each.sumOf { it.spent })
        assertEquals(whole.received, each.sumOf { it.received })
        assertEquals(whole.byCategory.toMap(), each.flatMap { it.byCategory }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() })
    }

    @Test fun mergedRowsCountOnlyWithTheirPartFromTheAccount() {
        val ledger = ledger.add(payPal(pp("21.12.2026", "19:00:00", "Handyzahlung", "Kiosk", "-4,00", "5,00", "M2")))
        val spent = ledger.txs.filter { it.amount < 0 }
        val kinds = ledger.accounts.associate { it.id to it.kind }
        val paid = spent.first { kinds[it.accountId] == AccountKind.PAYPAL }
        val bank = spent.first { kinds[it.accountId] == AccountKind.DKB_GIRO }
        val both = Overview(Merging.combine(ledger, paid.id, listOf(bank.id), "Both")).visible.first { it.title == "Both" }
        assertEquals(paid.amount + bank.amount, both.net)
        assertEquals(paid.amount, both.within(setOf(paid.accountId))!!.net)
        assertEquals(bank.amount, EntryFilter(accounts = setOf(bank.accountId)).amount(both))
        assertEquals(null, both.within(setOf("another")))
        assertEquals(both, both.within(setOf(paid.accountId, bank.accountId)))
    }

    @Test fun searchNeedsEveryWord() {
        assertEquals(setOf("Trattoria Roma"), ledger.titles(EntryFilter(query = " tisch ROMA ")))
        assertEquals(emptySet<String>(), ledger.titles(EntryFilter(query = "roma rewe")))
    }

    @Test fun everyCategoryHasADifferentDefaultLook() {
        assertEquals(Category.builtIn.keys + Category.builtInIncome.keys, CategoryStyle.defaults.keys)
        for (kind in listOf(Category.builtIn, Category.builtInIncome)) {
            val looks = kind.keys.map(CategoryStyle.defaults::getValue)
            assertEquals(kind.size, looks.map { it.color }.toSet().size)
            assertEquals(kind.size, looks.map { it.icon }.toSet().size)
        }
    }

    @Test fun changedLookSurvivesSavingAndCanGoBack() {
        val pink = CategoryStyle(6, "carrot")
        val changed = LedgerJson.decode(LedgerJson.encode(ledger.withStyle(Category.GROCERIES, pink)))
        assertEquals(pink, changed.styleOf(Category.GROCERIES))
        assertTrue(changed.withStyle(Category.GROCERIES, CategoryStyle.defaults.getValue(Category.GROCERIES)).categoryStyles.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { ledger.withStyle(Category.CASH, CategoryStyle(CategoryStyle.COLORS, "cash")) }
    }

    /** The data Laurin's phone already holds has no looks in it. */
    @Test fun readsDataFromTheFirstVersion() {
        val old = """{"accounts":[],"txs":[],"monthlyLimit":60000}""".toByteArray()
        assertEquals(CategoryStyle.defaults[Category.CASH], LedgerJson.decode(old).styleOf(Category.CASH))
    }
}
