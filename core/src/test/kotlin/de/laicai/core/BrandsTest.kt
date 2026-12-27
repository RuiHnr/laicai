package de.laicai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BrandsTest {
    private fun tx(name: String, purpose: String = "", amount: Long = -1000) = Tx("$name$purpose", "a", LocalDate.of(2026, 12, 1), amount, name, purpose)

    @Test fun `finds brands in the names banks print`() {
        mapOf(
            "REWE SAGT DANKE 4711" to Brand.REWE,
            "REWE4711 Berlin" to Brand.REWE,
            "DIRK ROSSMANN GMBH" to Brand.ROSSMANN,
            "Rossmann 1234" to Brand.ROSSMANN,
            "ANTHROPIC* CLAUDE SUB" to Brand.ANTHROPIC,
            "CLAUDE.AI SUBSCRIPTION" to Brand.ANTHROPIC,
            "DB Vertrieb GmbH" to Brand.DEUTSCHE_BAHN,
            "KFC Alexanderplatz" to Brand.KFC,
            "dm-drogerie markt sagt Danke" to Brand.DM,
            "DM FIL.1234 H:5678" to Brand.DM,
            "ALDI NORD" to Brand.ALDI_NORD,
            "ALDI SÜD" to Brand.ALDI_SUED,
            "ALDI SUED 4455" to Brand.ALDI_SUED,
            "MCDONALDS 00123" to Brand.MCDONALDS,
            "McDonald's Deutschland LLC" to Brand.MCDONALDS,
            "AMZN Mktp DE*2K4" to Brand.AMAZON,
            "Amazon Prime Video" to Brand.PRIME_VIDEO,
            "UBER *EATS HELP.UBER.COM" to Brand.UBER_EATS,
            "UBER *TRIP" to Brand.UBER,
            "GOOGLE *YouTubePremium" to Brand.YOUTUBE,
            "1&1 Telecom GmbH" to Brand.EINS_UND_EINS,
            "ÖBB Personenverkehr AG" to Brand.OEBB,
            "Müller Handels GmbH" to Brand.MUELLER,
            "Otto GmbH & Co KG" to Brand.OTTO,
            "eBay Kleinanzeigen GmbH" to Brand.KLEINANZEIGEN,
            "Telefónica Germany GmbH" to Brand.O2,
            "PENNY" to Brand.PENNY,
            "H&M 0123 Berlin" to Brand.HM,
            "H & M Hennes & Mauritz B.V. & Co. KG" to Brand.HM,
        ).forEach { (name, brand) -> assertEquals(name, brand, Brands.find(name)) }
    }

    @Test fun `leaves people and unknown shops alone`() {
        listOf(
            "Otto Beispiel", "Penny Muster", "Zara Beispiel", "Anna Müller", "Müller", "Claude Beispiel", "Lena Rossmann", "Nike Muster",
            "Paris Hilton", "Trattoria Roma", "Bäckerei Müller GmbH", "Übersee Handel", "Skyline Hotel", "Hausverwaltung Nord", "",
        ).forEach { assertNull(it, Brands.find(it)) }
    }

    @Test fun `a card payment makes an everyday word a shop`() {
        assertEquals(Brand.ZARA, Brands.of(tx("ZARA BERLIN", "VISA Debitkartenumsatz vom 01.12.2026")))
        assertNull(Brands.of(tx("ZARA BERLIN", "Danke fuer gestern")))
    }

    @Test fun `looks through PayPal`() {
        assertEquals(Brand.NETFLIX, Brands.of(tx("PayPal Europe S.a.r.l. et Cie S.C.A", "104/PP.1234.PP/. Netflix, Ihr Einkauf bei Netflix")))
        assertEquals(Brand.STEAM, Brands.of(tx("PAYPAL *STEAM GAMES")))
    }

    @Test fun `merged rows need one brand in common`() {
        val txs = listOf(tx("REWE 1"), tx("REWE 2"), tx("Netflix"), tx("Lidl"), tx("Trattoria"), tx("Aral"))
        fun merged(a: Int, b: Int) = Overview(Ledger(txs = txs, groups = listOf(TxGroup(listOf(txs[a].id, txs[b].id))))).entry(txs[a].id)!!.brand
        assertEquals(Brand.REWE, merged(0, 1))
        assertNull(merged(2, 3))
        assertNull(merged(5, 4))
    }

    @Test fun `no phrase is claimed twice`() {
        val all = Brand.entries.flatMap { b -> b.phrases.map { it.trim('?', '*') } }
        assertEquals(all.distinct(), all)
    }
}
