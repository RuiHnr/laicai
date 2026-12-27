package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

/** PayPal lists how a payment was funded as rows of its own. They must never count. */
class PayPalTest {
    private val dec = YearMonth.of(2026, 12)
    private fun Ledger.spent() = Overview(this).summary(dec).spent
    private fun Ledger.received() = Overview(this).summary(dec).received
    private fun Ledger.titles() = Overview(this).visible.map { it.title }.sorted()

    /** The shop or person at PayPal that each bank row is linked to, by the bank row's name. */
    private fun Ledger.links() = pairs.associate { p ->
        val other = txs.first { it.id == p.otherId }
        val purchase = txs.find { it.externalId != null && it.externalId == other.relatedId } ?: other
        txs.first { it.id == p.bankId }.name to purchase.name
    }

    private val shoes = arrayOf(
        pp("10.12.2026", "10:00:00", "PayPal Express-Zahlung", "Schuhhaus", "-120,00", "0,00", "P1"),
        pp("10.12.2026", "10:00:00", "Allgemeine Gutschrift auf Kreditkarte", "", "120,00", "120,00", "F1", "P1"),
    )
    private val shoesAtBank = row("12.12.26", "PAYPAL *SCHUHHAU", "VISA Debitkartenumsatz", "-120,00")

    @Test fun cardFundingIsNotIncome() {
        for (l in listOf(Ledger().add(payPal(*shoes)), Ledger().add(payPal(*shoes)).add(giro(shoesAtBank)), Ledger().add(giro(shoesAtBank)).add(payPal(*shoes)))) {
            assertEquals(12000L, l.spent())
            assertEquals(0L, l.received())
            assertEquals(listOf("Schuhhaus"), l.titles())
        }
    }

    @Test fun everyKindOfFundingIsLeftOut() {
        val types = listOf(
            "Allgemeine Gutschrift auf Kreditkarte", "Allgemeine Gutschrift auf Debitkarte", "Allgemeine Abbuchung von Kreditkarte",
            "Bankgutschrift auf PayPal-Konto ", "Zahlung per PayPal-Käuferkredit", "Von Nutzer eingeleitete Abbuchung",
            "Rückbuchung von ACH-Gutschrift", "General Credit Card Deposit", "General Credit Card Withdrawal", "Bank Deposit to PP Account",
        )
        for (type in types) {
            val l = Ledger().add(payPal(pp("10.12.2026", "10:00:00", type, "", "5,00", "0,00", "X")))
            assertEquals(type, 0L, l.received())
        }
        val real = Ledger().add(payPal(
            pp("10.12.2026", "10:00:00", "Handyzahlung", "Anna Beispiel", "5,00", "0,00", "A"),
            pp("10.12.2026", "10:00:00", "Rückzahlung", "Schuhhaus", "7,00", "0,00", "B"),
        ))
        assertEquals("money from people and refunds still count", 1200L, real.received())
    }

    @Test fun refundToTheCardCountsOnce() {
        val l = Ledger().add(payPal(
            *shoes,
            pp("15.12.2026", "10:00:00", "Rückzahlung", "Schuhhaus", "120,00", "120,00", "R1", "P1"),
            pp("15.12.2026", "10:00:00", "Allgemeine Abbuchung von Kreditkarte", "", "-120,00", "0,00", "R2", "R1"),
        )).add(giro(shoesAtBank, row("17.12.26", "PAYPAL *SCHUHHAU", "Gutschrift", "120,00")))
        assertEquals(12000L, l.spent())
        assertEquals(12000L, l.received())
        assertEquals(2, l.pairs.size)
    }

    @Test fun equalAmountsAreLinkedByShop() {
        val atPayPal = payPal(
            pp("10.12.2026", "10:00:00", "PayPal Express-Zahlung", "KFC Berlin", "-10,00", "0,00", "K1"),
            pp("10.12.2026", "10:00:00", "Allgemeine Gutschrift auf Kreditkarte", "", "10,00", "10,00", "K2", "K1"),
            pp("11.12.2026", "10:00:00", "Zahlung im Einzugsverfahren", "Amazon Europe Core", "-10,00", "0,00", "A1"),
            pp("11.12.2026", "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "10,00", "10,00", "A2", "A1"),
        )
        val atBank = giro(
            row("11.12.26", "PAYPAL *KFCBERLI", "Karte", "-10,00"),
            row("12.12.26", "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Amazon", "-10,00"),
            row("10.12.26", "PAYPAL *UNBEKANNT", "Karte", "-10,00"),
        )
        for (l in listOf(Ledger().add(atPayPal).add(atBank), Ledger().add(atBank).add(atPayPal))) {
            assertEquals(mapOf("PAYPAL *KFCBERLI" to "KFC Berlin", "PayPal Europe S.a.r.l." to "Amazon Europe Core"), l.links())
            assertEquals("the unknown one stays visible", 3000L, l.spent())
        }
    }

    @Test fun fundingThatShowsUpLaterIsNotUsedForAnotherPayment() {
        val bank = row("11.12.26", "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Netflix", "-5,00")
        val purchase = pp("10.12.2026", "10:00:00", "Zahlung im Einzugsverfahren", "Netflix", "-5,00", "0,00", "P1")
        val l = Ledger().add(giro(bank)).add(payPal(purchase))
            .add(payPal(purchase, pp("10.12.2026", "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "5,00", "5,00", "F1", "P1")))
            .add(giro(row("15.12.26", "PAYPAL *KIOSK", "", "-5,00")))
        assertEquals(1, l.pairs.size)
        assertEquals(1000L, l.spent())
    }

    @Test fun payLaterCountsWhenYouBuy() {
        val buy = arrayOf(
            pp("01.12.2026", "10:00:00", "PayPal Express-Zahlung", "Möbelhaus", "-80,00", "0,00", "P1"),
            pp("01.12.2026", "10:00:00", "Zahlung per PayPal-Käuferkredit", "", "80,00", "80,00", "F1", "P1"),
        )
        val debit = giro(row("31.12.26", "PayPal Europe S.a.r.l.", "Bezahlung nach 30 Tagen", "-80,00"))
        assertEquals(8000L, Ledger().add(payPal(*buy)).add(debit).spent())
        val repaid = pp("30.12.2026", "10:00:00", "Allgemeine Zahlung", "PayPal (Europe) S.à r.l. et Cie, S.C.A.", "-80,00", "0,00", "Z1")
        assertEquals(8000L, Ledger().add(payPal(*buy, repaid)).add(debit).spent())
    }

    // --- Data stored by 0.2.0 ---

    /** Written by the code of 0.2.0 itself: its mistakes, plus edits made on top of them. */
    private val stored = LedgerJson.decode(javaClass.getResource("/ledger-0.2.0.json")!!.readBytes())

    @Test fun storedDataShowsTheOldBug() {
        assertEquals(13000L, stored.received())
        assertEquals("KFC Berlin", stored.links()["PayPal Europe S.a.r.l."])
    }

    @Test fun storedDataIsRepaired() {
        val l = Repair.run(stored)
        assertEquals(mapOf(
            "PAYPAL *SCHUHHAU" to "Schuhhaus", "PAYPAL *KFCBERLI" to "KFC Berlin",
            "PayPal Europe S.a.r.l." to "Amazon", "PAYPAL *TRATTORI" to "Trattoria Roma",
        ), l.links())
        assertEquals(listOf("Amazon", "Haus", "KFC Berlin", "Schuhhaus + REWE", "Trattoria Roma"), l.titles())
        assertEquals("only real money is received, and it is merged", 0L, l.received())
        assertEquals(l.txs.map { it.id }, stored.txs.map { it.id })
        val view = Overview(l)
        assertEquals("Max's payback stays merged", -6000L, view.shownIn(l.find("Trattoria Roma").id)!!.net)
        assertEquals("the false payback is gone", -50000L, view.shownIn(l.find("Haus").id)!!.net)
        assertEquals("own category stays", Category.TRAVEL, l.txCategory[l.find("KFC Berlin").id])
        assertEquals(stored.groups, l.groups)
        assertEquals("runs once", l, Repair.run(l))
        assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
    }

    @Test fun undoneLinksStayUndoneInTheRepair() {
        val bank = stored.find("PAYPAL *SCHUHHAU").id
        val l = Repair.run(Pairing.unpair(stored, bank))
        assertTrue(l.pairs.none { it.bankId == bank })
    }

    @Test fun importingTheFileAgainCorrectsOldRows() {
        val old = Ledger().add(payPal(*shoes)).let { l -> l.copy(txs = l.txs.map { it.copy(role = TxRole.NORMAL) }) }
        assertEquals(12000L, old.received())
        val l = old.add(payPal(*shoes))
        assertEquals(0L, l.received())
        assertEquals(2, l.txs.size)
    }
}
