package de.laicai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class InsightsTest {
    private val december = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 20)
    private var next = 0

    private fun tx(date: String, name: String, amount: Long, account: String = "dkb") = Tx("t${next++}", account, LocalDate.parse(date), amount, name)
    private fun every(months: IntRange, day: Int, name: String, amount: (Int) -> Long) = months.map { tx(LocalDate.of(2026, it, day).toString(), name, amount(it)) }
    private fun insights(txs: List<Tx>, month: YearMonth = december, accounts: Set<String> = emptySet(), change: (Ledger) -> Ledger = { it }) =
        Insights(Overview(change(Ledger(accounts = listOf(Account("dkb", "DKB", AccountKind.DKB_GIRO), Account("pp", "PayPal", AccountKind.PAYPAL)), txs = txs))), month, accounts, today)

    /** REWE costs 100 early and 200 late in each earlier month, and 150 so far in December. */
    private val rewe = every(9..11, 3, "REWE") { -10000 } + every(9..11, 25, "REWE") { -20000 } + tx("2026-12-10", "REWE", -15000)

    @Test fun averageLeavesOutTheMonthItself() {
        val i = insights(rewe)
        assertEquals(30000L, i.average(6))
        assertEquals(30000L, i.average(1))
        // By the 20th it is usually 100.
        assertEquals(5000L, i.aboveAverage(6))
        assertEquals(0L, insights(rewe, YearMonth.of(2026, 11)).aboveAverage(6))
        assertNull(insights(rewe, YearMonth.of(2026, 9)).average(6))
        assertNull(insights(emptyList()).average(6))
    }

    @Test fun aMonthTheFileOnlyPartlyCoversDoesNotCount() {
        val half = listOf(tx("2026-08-28", "REWE", -500)) + rewe
        assertEquals(30000L, insights(half).average(12))
        // A month without any spending in between does: 300 in July, October and November each.
        val gaps = listOf(7, 10, 11).map { tx(LocalDate.of(2026, it, 2).toString(), "REWE", -30000) }
        assertEquals(18000L, insights(gaps).average(6))
    }

    @Test fun fixedCostsAreLeftOut() {
        val rent = every(9..12, 1, "Hausverwaltung Nord") { -72000 }
        val i = insights(rewe + rent) { l -> l.copy(merchantFixed = mapOf(Merchants.key(rent[0]) to true)) }
        assertEquals(30000L, i.average(6))
        assertEquals(15000L, i.pace().soFar.last())
        assertTrue(i.biggest().none { "Haus" in it.title })
        assertTrue(i.shops().none { "Haus" in it.latest.title })
        assertEquals(72000L, i.inCategory(i.regular().first().latest.category.top, Period(december)))
    }

    @Test fun paceAddsWhatUsuallyStillComes() {
        val p = insights(rewe).pace()
        assertEquals(21, p.soFar.size)
        assertEquals(32, p.usual.size)
        assertEquals(0L, p.usual[0])
        assertEquals(10000L, p.usual[20])
        assertEquals(30000L, p.usual[31])
        assertEquals(35000L, p.end)
        val november = insights(rewe, YearMonth.of(2026, 11)).pace()
        assertEquals(31, november.soFar.size)
        assertEquals(30000L, november.end)
        assertNull(insights(listOf(tx("2026-12-02", "REWE", -100))).pace().end)
    }

    @Test fun aShortMonthStillHasAllOfAUsualOne() {
        val txs = listOf(tx("2026-01-01", "REWE", -100), tx("2026-01-31", "REWE", -1000), tx("2026-02-03", "REWE", -500))
        assertEquals(1100L, insights(txs, YearMonth.of(2026, 2)).pace().usual.last())
    }

    @Test fun unusualComparesTheSameDays() {
        val txs = rewe + every(9..11, 5, "Starbucks") { -2000 } + every(9..12, 6, "Kino Zeughaus") { -900 }
        assertEquals(listOf(Category.GROCERIES to 5000L, Category.EATING_OUT to -2000L), insights(txs).unusual(6).map { it.category to it.more })
        assertTrue(insights(listOf(tx("2026-12-02", "REWE", -100))).unusual(6).isEmpty())
    }

    @Test fun shopsAddUpAndCount() {
        val i = insights(rewe + tx("2026-12-11", "Zalando SE", -20000) + tx("2026-12-12", "REWE SAGT DANKE 4711", -100) + tx("2026-12-13", "REWE", 400))
        assertEquals(listOf("Zalando" to 1), i.shops().take(1).map { it.latest.title to it.times })
        val rewe = i.shops(Period(december, Span.YEAR)).first()
        assertEquals(105100L, rewe.spent)
        assertEquals(8, rewe.times)
        assertEquals(listOf(20000L, 15000L, 100L), i.biggest().map { -it.net })
    }

    @Test fun shopsWithTheSameNameAreOne() {
        val one = tx("2026-12-02", "Cafe Morgenrot", -1000)
        val other = tx("2026-12-05", "Trattoria Roma", -3000)
        val i = insights(listOf(one, other)) { it.withMerchantName(one, "Our place").withMerchantName(other, "Our place") }
        assertEquals(listOf(Triple("Our place", 4000L, 2)), i.shops().map { Triple(it.latest.title, it.spent, it.times) })
    }

    @Test fun regularPaymentsAreFound() {
        val txs = every(7..12, 12, "Netflix") { if (it >= 11) -1599 else -1399 } + every(7..11, 28, "Spotify") { -1099 } +
            // Every week isn't every month, three different sums aren't one payment, and an ended one isn't there any more.
            (8..12).flatMap { m -> listOf(4, 11, 18).map { tx(LocalDate.of(2026, m, it).toString(), "Mensa", -450) } } +
            every(9..12, 8, "Zalando SE") { -1000L * it * it } + every(5..9, 3, "Fitness First") { -2999 }
        val found = insights(txs).regular()
        assertEquals(listOf("Netflix", "Spotify"), found.map { it.latest.title })
        assertEquals(200L to YearMonth.of(2026, 11), found[0].change)
        assertEquals(listOf(false, true), found.map { it.due })
        assertNull(found[1].change)
        assertEquals(setOf("Netflix", "Spotify", "Fitness First"), insights(txs, YearMonth.of(2026, 9)).regular().map { it.latest.title }.toSet())
    }

    @Test fun oneShopCanHaveSeveralRegularPayments() {
        val txs = every(9..12, 5, "Telekom") { -4000 } + every(9..12, 5, "Telekom") { -1500 }
        assertEquals(listOf(4000L, 1500L), insights(txs).regular().map { it.amount })
    }

    @Test fun whatIsMarkedAsFixedMayVary() {
        val power = every(9..12, 5, "Stadtwerke Berlin") { if (it % 2 == 0) -5000 else -9000 }
        assertTrue(insights(power).regular().isEmpty())
        assertEquals(listOf(5000L), insights(power) { l -> l.copy(merchantFixed = mapOf(Merchants.key(power[0]) to true)) }.regular().map { it.amount })
    }

    @Test fun paidBackLeavesOutRefunds() {
        val bill = tx("2026-12-05", "Trattoria Roma", -8000)
        val anna = tx("2027-01-02", "Anna Beispiel", 2000)
        val shoes = tx("2026-12-06", "Zalando SE", -9000)
        val refund = tx("2026-12-16", "Zalando SE", 4000)
        val i = insights(listOf(bill, anna, shoes, refund)) { Merging.merge(Merging.merge(it, anna.id, bill.id), refund.id, shoes.id) }
        assertEquals(2000L to 1, i.paidBack())
    }

    @Test fun oneAccountOnly() {
        val i = insights(rewe + tx("2026-12-02", "Netflix", -1299, "pp"), accounts = setOf("pp"))
        assertEquals(listOf(1299L), i.shops().map { it.spent })
    }

    @Test fun cardsAreSavedAndUnknownOnesSkipped() {
        assertEquals(InsightCard.START, Ledger().cards)
        val mine = listOf(InsightCard.of(CardKind.CATEGORY), InsightCard("FROM_LATER"), InsightCard.of(CardKind.SHOPS).copy(year = true))
        val back = LedgerJson.decode(LedgerJson.encode(Ledger().withCards(mine)))
        assertEquals(listOf(CardKind.CATEGORY, CardKind.SHOPS), back.cards.map { it.kind })
        assertTrue(Ledger().withCards(emptyList()).cards.isEmpty())
        assertNull(Ledger().withCards(InsightCard.START).insightCards)
    }

    @Test fun aYearAndAllTimeAddUp() {
        val txs = rewe + tx("2025-11-30", "REWE", -700) + tx("2025-12-24", "Zalando", -90000) + tx("2026-12-05", "Zalando", -4000)
        val o = Overview(Ledger(accounts = listOf(Account("dkb", "DKB", AccountKind.DKB_GIRO)), txs = txs, monthlyLimit = 100))
        val i = insights(txs)
        val year = Period(december, Span.YEAR)
        val all = Period(december, Span.ALL)
        assertEquals(109000L, o.summary(year).spent)
        assertEquals(109000L + 90700, o.summary(all).spent)
        assertNull("the limit is monthly", o.summary(year).limit)
        assertEquals("REWE", i.shops(year).first().latest.title)
        assertEquals("REWE" to 105700L, i.shops(all, 1).single().let { it.latest.title to it.spent })
        assertEquals(listOf(Category.SHOPPING to "Zalando", Category.GROCERIES to "REWE").toSet(), i.favorites(all).map { it.first to it.second.latest.title }.toSet())
        assertEquals("the largest first", i.favorites(all).map { it.second.spent }.sortedDescending(), i.favorites(all).map { it.second.spent })
        // January to November, because December isn't over.
        assertEquals(11, i.fullMonths(year).size)
        assertEquals(8182L, i.average(year))
        val f = o.monthFacts(year, today = today)
        assertNull("2025 isn't complete", f.before)
        assertNull(f.perDay)
    }

    @Test fun theYearSettingOfTopShopsStays() {
        assertEquals(Span.YEAR, InsightCard("SHOPS", year = true).ownSpan)
        assertEquals(Span.ALL, InsightCard("SHOPS", year = true).withSpan(Span.ALL).ownSpan)
        assertNull(InsightCard("SHOPS", year = true).withSpan(null).ownSpan)
        assertNull("only for some kinds", InsightCard("NET", span = Span.YEAR).ownSpan)
    }

    @Test fun periodsStopAtNow() {
        val now = YearMonth.of(2026, 5)
        val before = Period(YearMonth.of(2025, 9), Span.YEAR)
        assertEquals(now, before.next(now)!!.month)
        assertNull(before.next(now)!!.next(now))
        assertEquals(YearMonth.of(2025, 12), before.last(now))
        assertNull(Period(now, Span.ALL).previous)
    }
}
