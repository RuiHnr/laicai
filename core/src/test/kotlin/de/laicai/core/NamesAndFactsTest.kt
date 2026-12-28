package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.row
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesAndFactsTest {
    private fun clean(name: String, purpose: String = "") = Merchants.cleanName(Tx("1", "a", LocalDate.of(2026, 12, 1), -100, name, purpose))

    @Test fun namesAreTidy() {
        mapOf(
            "REWE SAGT DANKE 4711" to "REWE",
            "REWE SAGT DANKE. 44123//Berlin/DE" to "REWE",
            "DB Vertrieb GmbH" to "Deutsche Bahn",
            "Amazon EU S.a.r.l." to "Amazon",
            "AMAZON PRIME" to "Amazon Prime",
            "Muster Arbeit GmbH & Co. KG" to "Muster Arbeit",
            "TRATTORIA ROMA GMBH 0815" to "Trattoria Roma",
            "BÄCKEREI SCHMIDT FIL. 12 BERLIN" to "Bäckerei Schmidt",
            "Anna Beispiel" to "Anna Beispiel",
            "Haus und Hof" to "Haus und Hof",
            "BVG" to "BVG",
            "4711" to "4711",
        ).forEach { (bank, screen) -> assertEquals(screen, clean(bank)) }
    }

    private val ledger = Ledger().add(
        giro(
            row("21.12.26", "TRATTORIA ROMA GMBH", "Tisch 4", "-80,00"), row("05.12.26", "Kiosk", "", "-10,00"), row("02.12.26", "Hausverwaltung", "Miete", "-700,00"),
            row("20.11.26", "Trattoria Roma", "", "-30,00"), row("28.11.26", "Trattoria Roma", "", "-50,00"), row("23.12.26", "Max Muster", "", "20,00"),
        ),
    ).copy(monthlyLimit = 20000).let { l -> l.copy(txFixed = mapOf(l.find("Hausverwaltung").id to true)) }

    @Test fun accountsKeepTheOrderTheyAreGiven() {
        val (giro) = ledger.accounts
        val three = ledger.copy(accounts = listOf(giro, giro.copy(id = "b"), giro.copy(id = "c"))).withAccountOrder(listOf("c", giro.id))
        assertEquals("one that isn't named goes last", listOf("c", giro.id, "b"), three.accounts.map { it.id })
        val later = three.add(giro(row("24.12.26", "Kiosk", "", "-5,00")))
        assertEquals("another import leaves them there", three.accounts.map { it.id }, later.accounts.map { it.id })
    }

    @Test fun oneNameForEverythingFromAShop() {
        val tx = ledger.find("TRATTORIA")
        val named = ledger.withMerchantName(tx, " Roma ")
        assertEquals(3, Overview(named).entries.count { it.title == "Roma" })
        assertTrue("found by either name", EntryFilter(query = "roma tisch").matches(Overview(named).entry(tx.id)!!) && EntryFilter(query = "trattoria").matches(Overview(named).entry(tx.id)!!))
        assertEquals(named, LedgerJson.decode(LedgerJson.encode(named)))
        assertEquals("empty goes back", emptyMap<String, String>(), named.withMerchantName(tx, "").merchantNames)
        assertEquals("so does the original", emptyMap<String, String>(), named.withMerchantName(tx, "Trattoria Roma").merchantNames)
    }

    @Test fun aRunningMonthIsComparedUpToTheSameDay() {
        val view = Overview(ledger)
        val december = YearMonth.of(2026, 12)
        val f = view.monthFacts(Period(december), today = LocalDate.of(2026, 12, 22))
        assertEquals(9000L, f.summary.spent)
        assertEquals("the 28th hasn't come yet", 3000L, f.before)
        assertEquals(10, f.daysLeft)
        assertEquals(1100L, f.leftPerDay)
        assertEquals(9000L / 22, f.perDay)
        assertEquals("fixed costs stay out", listOf(-8000L, -1000L), f.largest.map { it.net })
        val over = view.monthFacts(Period(december), today = LocalDate.of(2027, 1, 5))
        assertEquals(8000L, over.before)
        assertNull(over.daysLeft)
        assertNull(over.leftPerDay)
        assertNull("nothing came before", view.monthFacts(Period(YearMonth.of(2026, 11))).before)
    }

    @Test fun categoriesAndShops() {
        val view = Overview(ledger)
        val f = view.categoryFacts(Category.EATING_OUT, Period(YearMonth.of(2026, 12)), today = LocalDate.of(2027, 1, 5))
        assertEquals(CategoryFacts(8000, 1, 8000, false, 8000, listOf(view.entry(ledger.find("TRATTORIA").id)!! to -8000L)), f)
        assertEquals(700_00L, view.categoryFacts(Category.HOUSING, Period(YearMonth.of(2026, 12))).amount)
        assertEquals(0L, view.categoryFacts(Category.HOUSING, Period(YearMonth.of(2026, 12)), withFixed = false).amount)
        val shop = view.merchantFacts(view.entry(ledger.find("TRATTORIA").id)!!)!!
        assertEquals(MerchantFacts(3, 16000, 5333, LocalDate.of(2026, 11, 20)), shop)
        assertNull(view.merchantFacts(view.entry(ledger.find("Kiosk").id)!!))
    }
}
