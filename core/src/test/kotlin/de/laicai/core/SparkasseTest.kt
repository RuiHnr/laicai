package de.laicai.core

import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class SparkasseTest {
    private val day = LocalDate.of(2026, 12, 20)
    private fun row(amount: Long, name: String, purpose: String = "", iban: String? = null, date: LocalDate = day) = Statement.Row(date = date, amount = amount, name = name, purpose = purpose, iban = iban)
    private fun statement(iban: String, vararg rows: Statement.Row) = Statement(AccountKind.SPARKASSE_GIRO, iban, "Sparkasse account", rows.toList(), 5000, day)

    @Test fun readingTheSameDaysTwiceAddsNothing() {
        val s = statement("DE12370501980000001234", row(-450, "Bäckerei"), row(-450, "Bäckerei"), row(-9900, "Vermieter", "Miete"))
        val once = Importer.import(Ledger(), s).ledger
        assertEquals(3, once.txs.size)
        assertEquals(once, Importer.import(once, s).ledger)
        assertEquals("DE12370501980000001234", once.accounts.single().iban)
        assertEquals("Sparkasse account", once.accounts.single().name)
    }

    @Test fun moneyMovedFromDkbIsNoSpending() {
        val dkb = Statement(AccountKind.DKB_GIRO, "DE02120300000000202051", "DKB account", listOf(row(-10000, "Ich", iban = "DE12370501980000001234")), 0, day)
        val both = Importer.import(Importer.import(Ledger(), dkb).ledger, statement("DE12370501980000001234", row(10000, "Ich", iban = "DE02120300000000202051"))).ledger
        assertEquals(1, both.pairs.size)
    }

    @Test fun aPayPalPurchasePaidThroughTheSparkasseCountsOnce() {
        val payPal = Statement(AccountKind.PAYPAL, "paypal", "PayPal", listOf(row(-1999, "Buchladen").copy(externalId = "1")), 0, day)
        val both = Importer.import(Importer.import(Ledger(), payPal).ledger, statement("DE12370501980000001234", row(-1999, "PayPal Europe S.a.r.l.", "Ihr Einkauf bei Buchladen", date = day.plusDays(1)))).ledger
        assertEquals(1, both.pairs.size)
    }

    @Test fun olderLedgersStayTheSame() {
        val old = """{"accounts":[{"id":"DKB_GIRO:1","name":"DKB account","kind":"DKB_GIRO"},{"id":"DKB_CARD:2","name":"Karte","kind":"DKB_CARD"},{"id":"PAYPAL:paypal","name":"PayPal","kind":"PAYPAL"}]}"""
        val ledger = Json.decodeFromString(Ledger.serializer(), old)
        assertEquals(listOf(AccountKind.DKB_GIRO, AccountKind.DKB_CARD, AccountKind.PAYPAL), ledger.accounts.map { it.kind })
        assertEquals(old, Json.encodeToString(Ledger.serializer(), ledger))
    }
}
