package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class MergeTest {
    private val dec = YearMonth.of(2026, 12)
    private val jan = YearMonth.of(2027, 1)

    private val dinner = Ledger(monthlyLimit = 50000).add(
        giro(
            row("20.12.26", "Trattoria Roma", "Tisch 4", "-80,00"),
            row("21.12.26", "Max Muster", "Essen", "20,00"),
            row("22.12.26", "Anna Beispiel", "Pizza", "20,00"),
            row("03.01.27", "Ben Beispiel", "sorry spät", "20,00"),
            row("01.12.26", "Hausverwaltung Nord", "Miete", "-700,00"),
        ),
    )

    private fun Ledger.pay(from: String, to: String, amount: Long? = null) = Merging.merge(this, find(from).id, find(to).id, amount)

    @Test fun billShrinksWithEachPayback() {
        assertEquals(78000L, Overview(dinner).summary(dec).spent)
        val merged = dinner.pay("Max", "Trattoria").pay("Anna", "Trattoria").pay("Ben", "Trattoria")
        val view = Overview(merged)
        val bill = view.entry(merged.find("Trattoria").id)!!
        assertEquals(-2000L, bill.net)
        assertEquals(3, bill.paybacks.size)
        assertEquals("paybacks disappear from the list", 2, view.visible.size)
        assertEquals("late payback counts in the month of the bill", 72000L, view.summary(dec).spent)
        assertEquals(0L, view.summary(jan).received)
        assertEquals(0L, view.summary(dec).received)
    }

    @Test fun missingPaybackStaysYourCost() {
        val view = Overview(dinner.pay("Max", "Trattoria"))
        assertEquals(-6000L, view.entry(dinner.find("Trattoria").id)!!.net)
    }

    @Test fun onePaybackSplitsAcrossBills() {
        val l = Ledger().add(
            giro(
                row("20.12.26", "Trattoria Roma", "", "-40,00"), row("20.12.26", "Cinestar", "", "-30,00"),
                row("21.12.26", "Max Muster", "beides", "40,00"),
            ),
        ).pay("Max", "Trattoria", 2000).pay("Max", "Cinestar", 1500)
        val view = Overview(l)
        assertEquals(-2000L, view.entry(l.find("Trattoria").id)!!.net)
        assertEquals(-1500L, view.entry(l.find("Cinestar").id)!!.net)
        assertEquals("the rest stays visible as received", 500L, view.summary(dec).received)
    }

    @Test fun mergeNeverExceedsEitherSide() {
        val l = Ledger().add(giro(row("20.12.26", "Bistro", "", "-10,00"), row("21.12.26", "Max Muster", "", "25,00"))).pay("Max", "Bistro")
        assertEquals(1000L, l.allocations.single().amount)
        assertEquals("merging again replaces instead of adding", l.allocations, l.pay("Max", "Bistro").allocations)
        assertEquals(0L, Overview(l).summary(dec).spent)
    }

    @Test fun undoRestoresEverything() {
        val merged = dinner.pay("Max", "Trattoria")
        assertEquals(dinner, Merging.unmerge(merged, dinner.find("Max").id, dinner.find("Trattoria").id))
    }

    @Test fun fixedCostsDoNotTouchTheLimit() {
        val rent = dinner.find("Hausverwaltung")
        val s = Overview(dinner.copy(merchantFixed = mapOf(Merchants.key(rent) to true))).summary(dec)
        assertEquals(8000L, s.spent)
        assertEquals(70000L, s.fixed)
        assertEquals(42000L, s.left)
        assertNull(Overview(dinner.copy(monthlyLimit = null)).summary(dec).left)
    }

    // --- Any transactions as one ---

    private val home = Ledger(monthlyLimit = 200000).add(
        giro(
            row("01.12.26", "Hausverwaltung Nord", "Miete", "-700,00"), row("03.01.27", "Stadtwerke", "Strom", "-90,00"),
            row("05.12.26", "Vodafone", "Internet", "-40,00"), row("06.12.26", "Max Muster", "Anteil", "750,00"),
            row("07.12.26", "Max Muster", "Rest", "10,00"), row("08.12.26", "Umbuchung", "Sparen", "-100,00"),
        ),
    )
    private fun Ledger.combine(lead: String, vararg others: String, name: String? = null) = Merging.combine(this, find(lead).id, others.map { find(it).id }, name)
    private fun Ledger.shown(name: String) = Overview(this).shownIn(find(name).id)!!

    @Test fun rentAndElectricityBecomeOne() {
        val l = home.combine("Haus", "Stadtwerke")
        val view = Overview(l)
        val both = l.shown("Stadtwerke")
        assertEquals("Hausverwaltung Nord + Stadtwerke", both.title)
        assertEquals(-79000L, both.net)
        assertEquals(-79000L, both.gross)
        assertEquals(2, both.parts.size)
        assertEquals(home.txs.size - 1, view.visible.size)
        assertEquals("all of it counts in the month of the first", 79000L + 4000 + 10000, view.summary(dec).spent)
        assertEquals(0L, view.summary(jan).spent)
        assertEquals(79000L, view.summary(dec).byCategory.first { it.first == Category.HOUSING }.second)
        assertEquals(home, Merging.split(l, l.find("Stadtwerke").id))
    }

    @Test fun paybackCoversTheWholeGroup() {
        val group = home.combine("Haus", "Stadtwerke")
        val share = group.find("Max").let { m -> group.txs.first { it.amount == 75000L }.id to m }.first
        val l = Merging.merge(group, share, group.find("Stadtwerke").id)
        assertEquals("more than the rent alone could take", 75000L, Merging.merged(l, share, l.find("Haus").id))
        val shown = l.shown("Haus")
        assertEquals(-4000L, shown.net)
        assertEquals("listed once", listOf(75000L), shown.paybacks.map { it.amount })
        assertEquals(listOf(75000L), Overview(l).mergedInto(share).map { it.amount })
        assertEquals(home.combine("Haus", "Stadtwerke"), Merging.unmerge(l, share, l.find("Haus").id))
        val apart = Merging.split(l, l.find("Haus").id)
        assertTrue("nothing goes below zero apart", apart.txs.filter { it.amount < 0 }.all { Merging.share(apart, it) >= 0 })
    }

    @Test fun bothDirectionsMergeAtOnceAndOwnMoneyIsLeftOut() {
        val transfer = Merging.setOwnTransfer(home, home.find("Umbuchung").id, true)
        val l = Merging.combine(transfer, transfer.find("Haus").id, transfer.txs.map { it.id })
        assertEquals(-(70000L + 9000 + 4000 - 75000 - 1000), l.shown("Haus").net)
        assertEquals(EntryKind.TRANSFER, l.shown("Umbuchung").kind)
        assertEquals(1, Overview(l).visible.size)
    }

    @Test fun mergingAgainAddsAndTakingOutRemoves() {
        val l = home.combine("Haus", "Stadtwerke").combine("Vodafone", "Stadtwerke", name = "Wohnung")
        assertEquals(1, l.groups.size)
        assertEquals(-83000L, l.shown("Haus").net)
        assertEquals("Wohnung", l.shown("Haus").title)
        assertEquals("Vodafone + 2 more", Merging.rename(l, l.find("Haus").id, " ").shown("Haus").title)
        val two = Merging.takeOut(l, l.find("Vodafone").id)
        assertEquals(-79000L, two.shown("Haus").net)
        assertEquals("the last two part together", emptyList<TxGroup>(), Merging.takeOut(two, l.find("Haus").id).groups)
    }

    @Test fun mergedTransactionsSurviveBackupAndOldFilesStillOpen() {
        val l = home.combine("Haus", "Stadtwerke", name = "Wohnung")
        assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
        val old = dinner.pay("Max", "Trattoria")
        val json = String(LedgerJson.encode(old))
        assertFalse("written like the first version did", "groups" in json || "pausedAllocations" in json)
        assertEquals(old, LedgerJson.decode(json.toByteArray()))
    }

    @Test fun ownTransferSetsMergesAsideAndBringsThemBack() {
        val merged = dinner.pay("Max", "Trattoria").pay("Anna", "Trattoria")
        val id = merged.find("Trattoria").id
        val off = Merging.setOwnTransfer(merged, id, true)
        assertEquals(EntryKind.TRANSFER, off.shown("Trattoria").kind)
        assertEquals("the paybacks count as received again", 4000L, Overview(off).summary(dec).received)
        val on = Merging.setOwnTransfer(off, id, false)
        assertEquals(merged.allocations.toSet(), on.allocations.toSet())
        assertTrue(on.pausedAllocations.isEmpty() && on.ownTransfers.isEmpty())
        val used = Merging.setOwnTransfer(off.pay("Max", "Haus"), id, false)
        assertEquals("money used elsewhere meanwhile isn't used twice", 0L, Merging.unassigned(used, used.find("Max")))
        val group = home.combine("Haus", "Stadtwerke")
        assertTrue(Merging.setOwnTransfer(group, group.find("Stadtwerke").id, true).let { g -> Overview(g).visible.none { "Haus" in it.title } })
    }

    @Test fun groupSurvivesThePayPalImport() {
        val l = Ledger().add(giro(shopAtBank, row("23.12.26", "Vodafone", "", "-40,00"))).combine("Vodafone", "PayPal").add(payPal(*shopAtPayPal))
        assertEquals(1, l.pairs.size)
        assertEquals(-5299L, l.shown("Vodafone").net)
        assertEquals(5299L, Overview(l).summary(dec).spent)
    }

    // --- PayPal seen from both sides ---

    private val shopAtBank = row("22.12.26", "PayPal Europe S.a.r.l. et Cie S.C.A", "1041234567890/PP.1234.PP/. Netflix, Ihr Einkauf bei Netflix", "-12,99")
    private val shopAtPayPal = arrayOf(
        pp("20.12.2026", "10:00:00", "Zahlung im Einzugsverfahren mit Zahlungsrechnung", "Netflix", "-12,99", "0,00", "P1"),
        pp("20.12.2026", "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "12,99", "12,99", "F1", "P1"),
    )

    @Test fun payPalPurchaseCountsOnceInEitherImportOrder() {
        val a = Ledger().add(giro(shopAtBank)).add(payPal(*shopAtPayPal))
        val b = Ledger().add(payPal(*shopAtPayPal)).add(giro(shopAtBank))
        for (l in listOf(a, b)) {
            assertEquals(1, l.pairs.size)
            val s = Overview(l).summary(dec)
            assertEquals(1299L, s.spent)
            assertEquals(0L, s.received)
            assertEquals("Netflix", Overview(l).visible.single().title)
        }
    }

    @Test fun bankRowAloneStillCountsAndShowsTheShop() {
        val view = Overview(Ledger().add(giro(shopAtBank)))
        assertEquals("Netflix", view.visible.single().title)
        assertEquals(1299L, view.summary(dec).spent)
    }

    @Test fun mergesMadeBeforeThePayPalImportSurviveIt() {
        val l = Ledger().add(giro(shopAtBank, row("23.12.26", "Max Muster", "Netflix", "5,00"))).pay("Max", "PayPal").add(payPal(*shopAtPayPal))
        val s = Overview(l).summary(dec)
        assertEquals(1, l.pairs.size)
        assertEquals(799L, s.spent)
        assertEquals(0L, s.received)
    }

    @Test fun undonePairStaysUndone() {
        val l = Ledger().add(giro(shopAtBank)).add(payPal(*shopAtPayPal))
        val undone = Pairing.unpair(l, l.pairs.single().bankId).add(payPal(*shopAtPayPal))
        assertTrue(undone.pairs.isEmpty())
        assertEquals(2598L, Overview(undone).summary(dec).spent)
    }

    @Test fun moneyWithdrawnFromPayPalIsNotIncome() {
        val l = Ledger()
            .add(payPal(
                pp("20.12.2026", "10:00:00", "Handyzahlung", "Anna Beispiel", "30,00", "30,00", "M1"),
                pp("21.12.2026", "10:00:00", "Von Nutzer eingeleitete Abbuchung", "", "-30,00", "0,00", "W1"),
            ))
            .add(giro(row("22.12.26", "PayPal Europe", "Abbuchung vom PayPal-Konto", "30,00")))
        assertEquals(3000L, Overview(l).summary(dec).received)
        assertEquals(0L, Overview(l).summary(dec).spent)
    }

    @Test fun twoEqualPayPalPurchasesNeedTwoBankRows() {
        val l = Ledger().add(payPal(*shopAtPayPal)).add(giro(shopAtBank, shopAtBank.replace("22.12.26", "23.12.26")))
        assertEquals("the second debit has no PayPal row and stays visible", 2598L, Overview(l).summary(dec).spent)
    }

    // --- Suggestions ---

    @Test fun suggestsTheDinner() {
        val s = Suggestions.of(Overview(dinner)).associate { it.payback.tx.name to it.candidates.first().bill.tx.name }
        assertEquals("Trattoria Roma", s["Max Muster"])
        assertEquals("Trattoria Roma", s["Anna Beispiel"])
        assertFalse(Suggestions.of(Overview(dinner.copy(dismissed = setOf(dinner.find("Max").id)))).any { it.payback.tx.name == "Max Muster" })
    }

    @Test fun neverSuggestsSalaryOrFixedCosts() {
        val l = Ledger().add(
            giro(
                row("20.12.26", "Trattoria Roma", "", "-80,00"),
                row("21.12.26", "Arbeit GmbH", "Gehalt Dezember", "20,00"),
                row("21.12.26", "Arbeit GmbH", "Essen Trattoria", "20,00"),
            ),
        )
        assertTrue(Suggestions.of(Overview(l)).isEmpty())
        val fixed = dinner.copy(merchantFixed = mapOf(Merchants.key(dinner.find("Trattoria")) to true))
        assertTrue(Suggestions.of(Overview(fixed)).none { s -> s.candidates.any { it.bill.fixed } })
    }

    @Test fun dankeIsNotAShop() {
        val l = Ledger().add(
            giro(row("21.12.26", "Trattoria Roma", "", "-80,00"), row("20.12.26", "REWE SAGT DANKE 4711", "", "-43,17"), row("22.12.26", "Anna Beispiel", "Danke!", "20,00")),
        )
        assertEquals(listOf("Trattoria Roma"), Suggestions.of(Overview(l)).single().candidates.map { it.bill.title })
        val named = l.add(giro(row("22.12.26", "Ben Beispiel", "Rewe", "7,00")))
        assertEquals("REWE", Suggestions.of(Overview(named)).first { it.payback.title == "Ben Beispiel" }.candidates.first().bill.title)
    }

    @Test fun suggestsAMergedBillByItsTotal() {
        val l = home.combine("Haus", "Stadtwerke").add(giro(row("09.12.26", "Anna Beispiel", "Strom Stadtwerke", "395,00")))
        val s = Suggestions.of(Overview(l)).first { it.payback.title == "Anna Beispiel" }.candidates.first()
        assertEquals(-79000L, s.bill.net)
    }

    @Test fun suggestsARefundForItsPurchase() {
        val l = Ledger().add(giro(row("10.12.26", "Zalando SE", "Bestellung", "-60,00"), row("20.12.26", "Zalando SE", "Erstattung", "35,00")))
        assertEquals("Zalando SE", Suggestions.of(Overview(l)).single().candidates.single().bill.tx.name)
    }

    // --- Categories ---

    @Test fun categoriesAreGuessedAndCorrected() {
        val l = Ledger().add(
            giro(row("20.12.26", "REWE SAGT DANKE 4711", "", "-10,00"), row("21.12.26", "REWE Markt GmbH", "", "-5,00"), row("21.12.26", "Unbekannt XY", "", "-1,00")),
        )
        val guessed = Overview(l).entries.associate { it.tx.name to it.category }
        assertEquals(Category.SUPERMARKET, guessed["REWE SAGT DANKE 4711"])
        assertEquals(Category.OTHER, guessed["Unbekannt XY"])
        val learned = l.copy(merchantCategory = mapOf(Merchants.key(l.find("REWE SAGT")) to Category.SHOPPING))
        assertEquals("a correction applies to every spelling", Category.SHOPPING, Overview(learned).entry(l.find("REWE Markt").id)!!.category)
    }

    // --- Backup ---

    @Test fun backupRestoresEverything() {
        val l = dinner.pay("Max", "Trattoria").copy(ownTransfers = setOf("x"), merchantCategory = mapOf("rewe" to Category.CASH))
        val file = Backup.write(l, "geheim".toCharArray())
        assertEquals(l, Backup.read(file, "geheim".toCharArray()))
        assertFalse("no readable names in the file", String(file, Charsets.ISO_8859_1).contains("Trattoria"))
        fun fails(bytes: ByteArray, pw: String) = runCatching { Backup.read(bytes, pw.toCharArray()) }.exceptionOrNull() is BackupException
        assertTrue(fails(file, "falsch"))
        assertTrue(fails(file.copyOf().also { it[file.size / 2] = (it[file.size / 2] + 1).toByte() }, "geheim"))
        assertTrue(fails("hello".toByteArray(), "geheim"))
    }
}
