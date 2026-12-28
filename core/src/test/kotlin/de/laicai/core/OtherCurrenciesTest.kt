package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.find
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import java.math.BigDecimal
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherCurrenciesTest {
    private val month = YearMonth.of(2026, 12)
    private fun dollars(name: String = "Indie Games Inc", amount: String = "-20,00", id: String = "P1", date: String = "20.12.2026") =
        pp(date, "10:00:00", "Zahlung im Einzugsverfahren", name, amount, amount, id, currency = "USD")
    private val waiting = Ledger().add(payPal(dollars()))
    private val Ledger.game get() = find("Indie")
    private fun Ledger.spent() = Overview(this).summary(month).run { spent + fixed }

    @Test fun isShownButCountsNowhere() {
        val view = Overview(waiting)
        val e = view.visible.single()
        assertTrue(e.needsEuros)
        assertEquals(EntryKind.SPENDING, e.kind)
        assertEquals("−20,00\u00a0$", Money.format(e.tx.foreign!!))
        assertEquals(0L, waiting.spent())
        assertEquals(listOf(e), view.withoutEuros)
        val got = Overview(Ledger().add(payPal(dollars("Ben Beispiel", "5,00")))).visible.single()
        assertEquals(EntryKind.INCOME, got.kind)
        assertFalse(Condition(Condition.Field.AMOUNT, to = 1000).matches(waiting, e.tx))
        assertTrue(Condition(Condition.Field.DIRECTION, text = Condition.SPENT).matches(waiting, e.tx))
    }

    @Test fun yourAmountCounts() {
        val l = OtherCurrencies.set(waiting, waiting.game.id, 1870)
        assertEquals(1870L, l.spent())
        assertEquals(Foreign("USD", -2000, EuroSource.YOU), l.game.foreign)
        assertEquals(1900L, OtherCurrencies.set(l, l.game.id, 1900).spent())
        assertEquals("importing again keeps it", l, l.add(payPal(dollars())))
        assertEquals(l, LedgerJson.decode(LedgerJson.encode(l)))
        val got = Ledger().add(payPal(dollars("Ben Beispiel", "5,00")))
        assertEquals(470L, OtherCurrencies.set(got, got.txs[0].id, 470).txs[0].amount)
    }

    @Test fun yourAmountIsLinkedToTheSameMoneyAtTheBank() {
        val bank = waiting.add(giro(row("22.12.26", "PayPal Europe S.a.r.l.", "PP.123.PP", "-18,70")))
        assertTrue("another shop could have been meant", bank.pairs.isEmpty())
        val l = OtherCurrencies.set(bank, bank.game.id, 1870)
        assertEquals(1, l.pairs.size)
        assertEquals(1870L, l.spent())
        val changed = OtherCurrencies.set(l, l.game.id, 1500)
        assertTrue(changed.pairs.isEmpty())
        assertEquals(1870L + 1500, changed.spent())
    }

    @Test fun theBankSaysTheEurosWhenItNamesTheShop() {
        val csv = giro(row("22.12.26", "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Indie Games Inc", "-18,70"))
        for (l in listOf(waiting.add(csv), Ledger().add(csv).add(payPal(dollars())))) {
            assertEquals(-1870L, l.game.amount)
            assertEquals(EuroSource.BANK, l.game.foreign!!.source)
            assertEquals(1870L, l.spent())
            val apart = Pairing.unpair(l, l.game.id)
            assertTrue(apart.game.needsEuros)
            assertEquals("the bank's row counts again", 1870L, apart.spent())
            assertEquals(apart, apart.add(payPal(dollars())))
        }
    }

    @Test fun nothingIsTakenWhenItIsNotSure() {
        fun bank(vararg cents: String) = giro(*cents.map { row("22.12.26", "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Indie Games Inc", it) }.toTypedArray())
        assertTrue("two could be it", waiting.add(bank("-18,70", "-17,50")).game.needsEuros)
        assertTrue("far too much for 20 dollars", waiting.add(bank("-180,70")).game.needsEuros)
        val both = Ledger().add(payPal(dollars(), dollars(amount = "-21,00", id = "P2"))).add(bank("-18,70"))
        assertEquals("two payments could be it", 2, both.txs.count { it.needsEuros })
        val euros = Ledger().add(payPal(dollars(), pp("20.12.2026", "11:00:00", "Zahlung", "Indie Games Inc", "-18,70", "0,00", "P3"))).add(bank("-18,70"))
        assertTrue("it paid for the one in euros", euros.txs.any { it.needsEuros })
        assertEquals(1870L, euros.spent())
    }

    @Test fun offersWhatMayBeIt() {
        val l = waiting.add(giro(row("22.12.26", "PayPal Europe S.a.r.l.", "PP.123.PP", "-18,70"), row("22.12.26", "Rewe", "x", "-18,00"), row("22.12.26", "PayPal Europe", "y", "-90,00")))
        val option = OtherCurrencies.options(l, l.game).single()
        assertEquals(-1870L, option.amount)
        val done = OtherCurrencies.takeFrom(l, l.game.id, option.id)
        assertEquals(1870L + 1800 + 9000, done.spent())
        assertEquals(1, done.pairs.size)
    }

    @Test fun aConversionRowIsNotCountedTwice() {
        fun online(name: String, amount: Long, id: String, type: String = "", foreign: Foreign? = null) =
            Statement.Row(Fixtures.day("2026-12-20"), if (foreign == null) amount else 0, name, type, externalId = Importer.ONLINE_ID + id, foreign = foreign)
        val rows = listOf(online("Indie Games Inc", 0, "1", foreign = Foreign("USD", -2000)), online("Allgemeine Währungsumrechnung", -1870, "2"))
        val l = Importer.import(Ledger(), Statement(AccountKind.PAYPAL, "paypal", "PayPal", rows)).ledger
        assertEquals(1870L, l.spent())
        val done = OtherCurrencies.takeFrom(l, l.game.id, OtherCurrencies.options(l, l.game).single().id)
        assertEquals(1870L, done.spent())
        assertEquals("Indie Games", Overview(done).visible.single().title.take(11))
    }

    @Test fun aLaterFileKnowsTheEuros() {
        val file = payPal(
            dollars(), pp("20.12.2026", "10:00:00", "Allgemeine Währungsumrechnung", "", "-18,70", "0,00", "C1", "P1"),
            pp("20.12.2026", "10:00:00", "Allgemeine Währungsumrechnung", "", "20,00", "0,00", "C2", "P1", currency = "USD"),
        )
        val online = Importer.import(Ledger(), Statement(AccountKind.PAYPAL, "paypal", "PayPal", listOf(
            Statement.Row(Fixtures.day("2026-12-20"), 0, "Indie Games Inc", externalId = Importer.ONLINE_ID + "e1", foreign = Foreign("USD", -2000)),
        ))).ledger
        for (l in listOf(waiting.add(file), online.add(file))) {
            assertEquals(1, l.txs.size)
            assertEquals(-1870L to Foreign("USD", -2000, EuroSource.PAYPAL), l.game.amount to l.game.foreign)
        }
        val yours = OtherCurrencies.set(waiting, waiting.game.id, 1900)
        assertEquals("what you entered stays", -1900L, yours.add(file).game.amount)
    }

    @Test fun cannotBeMergedBeforeItHasEuros() {
        val l = waiting.add(giro(row("22.12.26", "Max Muster", "Spiel", "10,00")))
        assertEquals(l, Merging.combine(l, l.game.id, listOf(l.find("Max").id)))
        assertNull(Merging.leadOf(Overview(l).visible))
        val known = OtherCurrencies.set(l, l.game.id, 1870)
        assertEquals(870L, Merging.combine(known, known.game.id, listOf(known.find("Max").id)).spent())
    }

    @Test fun exchangeRates() {
        val f = Foreign("USD", -2000)
        assertEquals(1839L, Money.convert(f, Money.parseRate("1,0876")!!, ofForeign = false))
        assertEquals(1839L, Money.convert(f, Money.parseRate("0.9195")!!, ofForeign = true))
        assertEquals(BigDecimal("1.087"), Money.parseRate("1.087"))
        assertNull(Money.parseRate("0"))
        assertNull(Money.parseRate("1.000,5"))
        assertEquals("2.000\u00a0JPY", Money.format(Foreign("JPY", 200000)))
        assertEquals("+5,00\u00a0£", Money.format(Foreign("GBP", 500), sign = true))
    }
}
