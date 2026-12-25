package de.laicai.core

import de.laicai.core.Fixtures.add
import de.laicai.core.Fixtures.day
import de.laicai.core.Fixtures.giro
import de.laicai.core.Fixtures.payPal
import de.laicai.core.Fixtures.pp
import de.laicai.core.Fixtures.row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ImportTest {
    @Test fun moneyParsing() {
        mapOf(
            "1.234,56 €" to 123456L, "-19,99" to -1999L, "−5,00 €" to -500L, "1,234.56" to 123456L, "12.5" to 1250L,
            "1.000" to 100000L, "7" to 700L, "-1.234.567,89" to -123456789L, "0,07" to 7L,
        ).forEach { (text, cents) -> assertEquals(text, cents, Money.parse(text)) }
        assertNull(Money.parse(""))
        assertNull(Money.parse("abc"))
        assertEquals("−1.234.567,89\u00a0€", Money.format(-123456789))
        assertEquals("0,07\u00a0€", Money.format(7))
        assertEquals("+20,00\u00a0€", Money.format(2000, sign = true))
    }

    @Test fun readsDkbGiro() {
        val s = StatementParser.parse(
            giro(
                row("21.12.26", "Trattoria Roma", "Danke; bis \"\"bald\"\"", "-80,00"),
                row("22.12.26", "Max Muster", "Essen", "20,00"),
                row("23.12.26", "Rewe", "x", "-5,00", status = "Vorgemerkt"),
            ),
        )
        assertEquals(AccountKind.DKB_GIRO, s.kind)
        assertEquals(Fixtures.IBAN, s.accountKey)
        assertEquals(123456L, s.balance)
        assertEquals(day("2026-12-24"), s.balanceDate)
        assertEquals(1, s.pendingSkipped)
        assertEquals(listOf("Trattoria Roma", "Max Muster"), s.rows.map { it.name })
        assertEquals("Danke; bis \"bald\"", s.rows[0].purpose)
        assertEquals(-8000L, s.rows[0].amount)
    }

    @Test fun readsDkbCard() {
        val s = StatementParser.parse(
            "\"Karte\";\"Visa Kreditkarte\";\"4930 •••• •••• 1234\"\n\"\"\n\"Saldo vom 24.12.2026:\";\"-50,00 €\"\n\"\"\n" +
                "\"Belegdatum\";\"Wertstellung\";\"Status\";\"Beschreibung\";\"Umsatztyp\";\"Betrag (€)\";\"Fremdwährungsbetrag\"\n" +
                "\"20.12.26\";\"21.12.26\";\"Gebucht\";\"Hotel Wien\";\"Im Geschäft\";\"-50,00\";\"\"\n",
        )
        assertEquals(AccountKind.DKB_CARD, s.kind)
        assertEquals(-5000L, s.rows.single().amount)
        assertEquals(-5000L, s.balance)
    }

    @Test fun readsWindows1252() {
        val bytes = giro(row("21.12.26", "Bäckerei Größe", "Brötchen", "-3,20")).removePrefix("\uFEFF").toByteArray(charset("windows-1252"))
        assertEquals("Bäckerei Größe", StatementParser.parse(bytes).rows.single().name)
    }

    @Test fun rejectsOtherFiles() {
        assertThrows(UnknownFormatException::class.java) { StatementParser.parse("a;b\n1;2") }
        assertThrows(UnknownFormatException::class.java) { StatementParser.parse("") }
    }

    @Test fun payPalForeignCurrencyUsesTheEuroConversion() {
        val s = StatementParser.parse(
            payPal(
                pp("20.12.2026", "10:00:00", "Zahlung im Einzugsverfahren", "Indie Games Inc", "-20,00", "-20,00", "P1", currency = "USD"),
                pp("20.12.2026", "10:00:00", "Allgemeine Währungsumrechnung", "", "-18,70", "0,00", "C1", "P1"),
                pp("20.12.2026", "10:00:00", "Allgemeine Währungsumrechnung", "", "20,00", "0,00", "C2", "P1", currency = "USD"),
                pp("20.12.2026", "10:00:00", "Bankgutschrift auf PayPal-Konto", "", "18,70", "18,70", "F1", "P1"),
            ),
        )
        assertEquals(listOf(-1870L to TxRole.NORMAL, 1870L to TxRole.INTERNAL), s.rows.map { it.amount to it.role })
    }

    @Test fun payPalSkipsAuthorisationsAndReadsTheLatestBalance() {
        val s = StatementParser.parse(
            payPal(
                pp("19.12.2026", "09:00:00", "Allgemeine Autorisierung", "Shop", "-10,00", "5,00", "A1"),
                pp("20.12.2026", "09:00:00", "Handyzahlung", "Anna Beispiel", "15,00", "20,00", "A2"),
                pp("21.12.2026", "09:00:00", "Handyzahlung", "Ben Beispiel", "5,00", "25,00", "A3"),
            ),
        )
        assertEquals(2, s.rows.size)
        assertEquals(2500L, s.balance)
    }

    @Test fun importingTwiceAddsNothing() {
        val csv = giro(row("21.12.26", "Kaffee", "x", "-3,00"), row("21.12.26", "Kaffee", "x", "-3,00"))
        val once = Ledger().add(csv)
        assertEquals("two identical coffees both count", 2, once.txs.size)
        assertEquals(once, once.add(csv))
        assertEquals(2, once.txs.map { it.id }.toSet().size)
    }

    @Test fun overlappingImportOnlyAddsTheNewRows() {
        val a = Ledger().add(giro(row("21.12.26", "Kaffee", "x", "-3,00")))
        val b = a.add(giro(row("22.12.26", "Rewe", "y", "-9,00"), row("21.12.26", "Kaffee", "x", "-3,00"), row("21.12.26", "Kaffee", "x", "-3,00")))
        assertEquals(3, b.txs.size)
    }

    @Test fun sameBookingWithDifferentTextIsNotDuplicated() {
        val a = Ledger().add(giro(row("21.12.26", "REWE Markt GmbH", "Einkauf 123", "-9,00")))
        val fints = Statement(
            AccountKind.DKB_GIRO, Fixtures.IBAN, "DKB account",
            listOf(
                Statement.Row(day("2026-12-21"), -900, "REWE MARKT", "EINKAUF 123 KREF+"),
                Statement.Row(day("2026-12-21"), -900, "Kino", "Film"),
            ),
        )
        val b = Importer.import(a, fints)
        assertEquals(1, b.added)
        assertEquals(setOf("REWE Markt GmbH", "Kino"), b.ledger.txs.map { it.name }.toSet())
    }

    @Test fun olderFileDoesNotOverwriteANewerBalance() {
        val a = Ledger().add(giro(balance = "100,00 €", balanceDate = "24.12.2026"))
        assertEquals(10000L, a.add(giro(balance = "50,00 €", balanceDate = "01.12.2026")).accounts.single().balance)
        assertEquals(7000L, a.add(giro(balance = "70,00 €", balanceDate = "25.12.2026")).accounts.single().balance)
    }
}
