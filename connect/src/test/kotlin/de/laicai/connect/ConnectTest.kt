package de.laicai.connect

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import de.laicai.connect.ConnectException.Reason
import de.laicai.core.AccountKind
import de.laicai.core.EuroSource
import de.laicai.core.Foreign
import de.laicai.core.Importer
import de.laicai.core.Ledger
import de.laicai.core.Overview
import de.laicai.core.Statement
import de.laicai.core.StatementParser
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs against a made-up Enable Banking on this computer. No real service or account is involved. */
class ConnectTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val pem = "-----BEGIN PRIVATE KEY-----\n${Base64.getMimeEncoder().encodeToString(pair.private.encoded)}\n-----END PRIVATE KEY-----\n"
    private val appId = "0a1b2c3d-1111-2222-3333-444455556666"
    private val today = LocalDate.of(2026, 12, 24)
    private val giro = OnlineAccount("u1", AccountKind.DKB_GIRO, IBAN)
    private val payPal = OnlineAccount("p1", AccountKind.PAYPAL, "paypal")
    private val requests = mutableListOf<String>()
    private var answer: (String, Map<String, String>, String) -> Pair<Int, String> = { _, _, _ -> 200 to "{}" }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x: HttpExchange ->
            val query = x.requestURI.rawQuery.orEmpty().split("&").filter { it.isNotEmpty() }
                .associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }
            val body = x.requestBody.readBytes().decodeToString()
            requests += "${x.requestMethod} ${x.requestURI.path} $body"
            val (status, text) = if (signed(x.requestHeaders.getFirst("Authorization"))) answer(x.requestURI.path, query, body) else 401 to "{}"
            val bytes = text.toByteArray()
            x.sendResponseHeaders(status, bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val client = EnableBanking(AccessKey(appId, pem), "http://127.0.0.1:${server.address.port}")

    @After fun stop() = server.stop(0)

    private fun signed(header: String?): Boolean {
        val parts = header.orEmpty().removePrefix("Bearer ").split(".")
        if (parts.size != 3) return false
        val head = String(Base64.getUrlDecoder().decode(parts[0]))
        return appId in head && Signature.getInstance("SHA256withRSA").run {
            initVerify(pair.public)
            update("${parts[0]}.${parts[1]}".toByteArray())
            verify(Base64.getUrlDecoder().decode(parts[2]))
        }
    }

    private fun tx(date: String, amount: String, direction: String, name: String?, text: String, ref: String? = null, status: String = "BOOK", currency: String = "EUR"): String {
        val party = if (direction == "DBIT") "creditor" else "debtor"
        return """{"entry_reference":${ref?.let { "\"$it\"" }},"status":"$status","credit_debit_indicator":"$direction","booking_date":"$date",
            "transaction_amount":{"currency":"$currency","amount":"$amount"},"$party":${name?.let { """{"name":"$it"}""" }},
            "${party}_account":{"iban":"DE00"},"remittance_information":["$text"]}"""
    }

    private fun serve(vararg rows: String, balance: String = "100.50") {
        answer = { path, _, _ ->
            200 to if (path.endsWith("balances")) """{"balances":[{"name":"x","balance_type":"ITAV","balance_amount":{"currency":"EUR","amount":"999"}},
                {"name":"x","balance_type":"CLBD","balance_amount":{"currency":"EUR","amount":"$balance"},"reference_date":"2026-12-24"}]}"""
            else """{"transactions":[${rows.joinToString(",")}],"continuation_key":null}"""
        }
    }

    private fun read(account: OnlineAccount) = client.statement(account, LocalDate.of(2026, 12, 1), today = today)
    private fun Ledger.add(s: Statement) = Importer.import(this, s).ledger

    @Test fun approvalFromStartToEnd() {
        answer = { path, _, _ ->
            200 to when (path) {
                "/application" -> """{"name":"Laicai","active":true,"redirect_urls":["https://laicai.invalid/back"]}"""
                "/aspsps" -> """{"aspsps":[{"name":"Sparkasse","country":"DE"},{"name":"Deutsche Kreditbank AG (DKB)","country":"DE","bic":"BYLADEM1001","maximum_consent_validity":15552000}]}"""
                "/auth" -> """{"url":"https://tilisy.enablebanking.com/welcome?sessionid=1"}"""
                "/sessions" -> """{"session_id":"s1","access":{"valid_until":"2027-06-22T10:00:00.000000+00:00"},"accounts":[
                    {"uid":"u1","cash_account_type":"CACC","currency":"EUR","account_id":{"iban":"DE02 1203 0000 0000 2020 51"}},
                    {"uid":"u2","cash_account_type":"CARD","currency":"EUR","account_id":{"iban":null,"other":{"identification":"4930XXXXXXXX1234"}}},
                    {"uid":"u3","cash_account_type":"LOAN","currency":"EUR","account_id":{"iban":"DE99"}}]}"""
                else -> "{}"
            }
        }
        assertEquals(listOf("https://laicai.invalid/back"), client.application().redirectUrls)
        val bank = client.bank(Provider.DKB)
        assertEquals("https://tilisy.enablebanking.com/welcome?sessionid=1", client.startApproval(bank, "https://laicai.invalid/back", "abc", Instant.parse("2026-12-24T10:00:00Z")))
        val sent = requests.last()
        assertTrue(sent, "\"valid_until\":\"2027-06-22T09:55:00Z\"" in sent && "\"state\":\"abc\"" in sent && "Deutsche Kreditbank" in sent)
        val session = client.finishApproval(Provider.DKB, "code1")
        assertEquals(listOf(giro, OnlineAccount("u2", AccountKind.DKB_CARD, "4930XXXXXXXX1234")), session.accounts)
        assertEquals(Instant.parse("2027-06-22T10:00:00Z"), session.validUntil)
    }

    @Test fun anApprovalWithoutAccountsSaysWhatToDo() {
        answer = { _, _, _ -> 200 to """{"session_id":"s1","accounts":[]}""" }
        assertTrue("Link it" in assertThrows(ConnectException::class.java) { client.finishApproval(Provider.PAYPAL, "c") }.message!!)
    }

    @Test fun readsAllPagesAndTheBookedBalance() {
        answer = { path, query, _ ->
            200 to when {
                path.endsWith("balances") -> """{"balances":[{"balance_type":"CLBD","balance_amount":{"currency":"EUR","amount":"12.500"}}]}"""
                query["continuation_key"] == null -> """{"transactions":[${tx("2026-12-21", "80.00", "DBIT", "Trattoria Roma", "Danke")}],"continuation_key":"a b&c"}"""
                query["continuation_key"] == "a b&c" -> """{"transactions":[${tx("2026-12-22", "20.0", "CRDT", "Max Muster", "Essen")},
                    ${tx("2026-12-23", "5", "DBIT", "Rewe", "x", status = "PDNG")},${tx("2026-12-23", "5", "DBIT", "Shop", "x", currency = "USD")}]}"""
                else -> error("unexpected")
            }
        }
        val s = read(giro)
        assertEquals(listOf(-8000L to "Trattoria Roma", 2000L to "Max Muster"), s.rows.map { it.amount to it.name })
        assertEquals(1250L, s.balance)
        assertEquals(listOf(1, 1, 0), listOf(s.pendingSkipped, s.foreignSkipped, s.unreadable))
    }

    @Test fun aPageThatRepeatsForeverIsAnError() {
        answer = { _, _, _ -> 200 to """{"transactions":[],"continuation_key":"same"}""" }
        assertThrows(ConnectException::class.java) { read(giro) }
    }

    @Test fun fallsBackTo90DaysWhenOlderRowsAreRefused() {
        val asked = mutableListOf<String>()
        answer = { path, query, _ ->
            if (path.endsWith("balances")) 200 to "{}"
            else {
                asked += "${query["strategy"]} ${query["date_from"]}"
                if (query["strategy"] == "longest") 422 to """{"error":"WRONG_TRANSACTIONS_PERIOD"}""" else 200 to """{"transactions":[]}"""
            }
        }
        client.statement(giro, today.minusYears(1), asMuchAsPossible = true, today = today)
        assertEquals(listOf("longest 2025-12-24", "null 2026-09-26"), asked)
    }

    @Test fun problemsAreTold() {
        fun reason(status: Int, body: String): Reason {
            answer = { _, _, _ -> status to body }
            return assertThrows(ConnectException::class.java) { client.statement(giro, today, asMuchAsPossible = true) }.reason
        }
        assertEquals(Reason.APPROVAL_ENDED, reason(401, """{"error":"EXPIRED_SESSION"}"""))
        assertEquals(Reason.TOO_OFTEN, reason(429, """{"error":"ASPSP_RATE_LIMIT_EXCEEDED"}"""))
        assertEquals(Reason.KEY_REJECTED, reason(401, "{}"))
        assertEquals(Reason.OTHER, reason(500, "<html>"))
        server.stop(0)
        assertEquals(Reason.OFFLINE, assertThrows(ConnectException::class.java) { client.application() }.reason)
    }

    @Test fun readsBothKeyForms() {
        assertEquals(appId, AccessKey.findId("$appId (1).pem"))
        assertThrows(ConnectException::class.java) { AccessKey(appId, "hello") }
        // The older form is the inner part of the newer one, which starts 26 bytes in for a 2048 bit key.
        val inner = pair.private.encoded.copyOfRange(26, pair.private.encoded.size)
        val old = "-----BEGIN RSA PRIVATE KEY-----\n${Base64.getMimeEncoder().encodeToString(inner)}\n-----END RSA PRIVATE KEY-----"
        answer = { _, _, _ -> 200 to """{"active":false}""" }
        assertFalse(EnableBanking(AccessKey(appId, old), "http://127.0.0.1:${server.address.port}").application().active)
    }

    // --- Together with files ---

    @Test fun dkbRowsAreNotDuplicatedByAFile() {
        serve(tx("2026-12-21", "80.00", "DBIT", "TRATTORIA ROMA", "VISA Debit", "r1"), tx("2026-12-22", "20.00", "CRDT", "Max Muster", "Essen", "r2"))
        val file = StatementParser.parse(DKB_FILE)
        val fromFile = Ledger().add(file)
        val both = fromFile.add(read(giro))
        assertEquals(1, both.accounts.size)
        assertEquals(2, both.txs.size)
        assertEquals(2, Ledger().add(read(giro)).add(file).txs.size)
        assertEquals(both, both.add(read(giro)))
    }

    @Test fun payPalRowsAreNotDuplicatedByAFile() {
        serve(
            tx("2026-12-21", "15.99", "DBIT", "Spotify AB", "Zahlung", "e1"), tx("2026-12-21", "20.00", "CRDT", "Anna Beispiel", "Zahlung", "e2"),
            tx("2026-12-23", "20.00", "CRDT", "Ben Beispiel", "Zahlung", "e3"),
        )
        val file = StatementParser.parse(PAYPAL_FILE)
        for (ledger in listOf(Ledger().add(file).add(read(payPal)), Ledger().add(read(payPal)).add(file))) {
            // Spotify, its top-up from the bank, Anna (a day apart in the two sources) and Ben, who is only online.
            assertEquals(4, ledger.txs.size)
            assertEquals(listOf(-1599L, 2000L, 2000L), Overview(ledger).entries.filter { it.gross != 1599L }.map { it.gross }.sorted())
            assertEquals(ledger, ledger.add(read(payPal)))
            assertEquals(ledger, ledger.add(file))
        }
    }

    @Test fun aPayPalPurchaseAlsoSeenAtDkbCountsOnce() {
        serve(tx("2026-12-23", "15.99", "DBIT", "PayPal Europe S.a.r.l. et Cie S.C.A", "Ihr Einkauf bei Spotify AB"))
        val bank = Ledger().add(read(giro))
        serve(tx("2026-12-21", "15.99", "DBIT", "Spotify AB", "Zahlung", "e1"))
        val ledger = bank.add(read(payPal))
        assertEquals(1, ledger.pairs.size)
        assertEquals(-1599L, Overview(ledger).visible.sumOf { it.net })
    }

    @Test fun payPalKeepsPaymentsInOtherCurrencies() {
        val rate = { currency: String, amount: String -> ""","exchange_rate":{"unit_currency":"USD","exchange_rate":"0.93","instructed_amount":{"currency":"$currency","amount":"$amount"}}}""" }
        val plain = tx("2026-12-21", "20.00", "DBIT", "Indie Games", "Zahlung", "e1", currency = "USD")
        serve(
            plain,
            tx("2026-12-21", "20.00", "CRDT", null, "Allgemeine Währungsumrechnung", "e2", currency = "USD"),
            tx("2026-12-22", "10.00", "DBIT", "Big Shop", "Zahlung", "e3", currency = "USD").trimEnd().removeSuffix("}") + rate("EUR", "9.30"),
            tx("2026-12-23", "9.30", "DBIT", "Other Shop", "Zahlung", "e4").trimEnd().removeSuffix("}") + rate("USD", "10.00"),
        )
        val s = read(payPal)
        assertEquals(listOf(0L, -930L, -930L), s.rows.map { it.amount })
        assertEquals(listOf(Foreign("USD", -2000), Foreign("USD", -1000, EuroSource.PAYPAL), Foreign("USD", -1000, EuroSource.PAYPAL)), s.rows.map { it.foreign })
        assertEquals(0, s.foreignSkipped)
        val once = Ledger().add(s)
        assertEquals(3, once.txs.size)
        assertEquals(once, once.add(read(payPal)))
    }

    @Test fun paymentsWithoutAReferenceStayTheSame() {
        serve(tx("2026-12-21", "3.00", "DBIT", "Kiosk", "Zahlung"), tx("2026-12-21", "3.00", "DBIT", "Kiosk", "Zahlung"))
        val once = Ledger().add(read(payPal))
        assertEquals(2, once.txs.size)
        assertEquals(once, once.add(read(payPal)))
    }

    @Test fun aCardIsRecognizedByItsLastDigits() {
        val known = Ledger().add(Statement(AccountKind.DKB_CARD, "4930••••••••1234", "DKB credit card", emptyList()))
        serve()
        assertEquals(known.accounts.map { it.id }, known.add(read(OnlineAccount("u2", AccountKind.DKB_CARD, "4930XXXXXXXX1234"))).accounts.map { it.id })
        assertEquals(2, known.add(read(OnlineAccount("u2", AccountKind.DKB_CARD, "4930XXXXXXXX9999"))).accounts.size)
    }

    private companion object {
        const val IBAN = "DE02120300000000202051"
        const val DKB_FILE = "\"Girokonto\";\"$IBAN\"\n\"Kontostand vom 24.12.2026:\";\"1,00 €\"\n\"\"\n" +
            "\"Buchungsdatum\";\"Status\";\"Zahlungspflichtige*r\";\"Zahlungsempfänger*in\";\"Verwendungszweck\";\"Umsatztyp\";\"IBAN\";\"Betrag (€)\"\n" +
            "\"21.12.26\";\"Gebucht\";\"Ich\";\"Trattoria Roma\";\"Danke\";\"Ausgang\";\"DE00\";\"-80,00\"\n" +
            "\"22.12.26\";\"Gebucht\";\"Max Muster\";\"Ich\";\"Essen\";\"Eingang\";\"DE00\";\"20,00\"\n"
        const val PAYPAL_FILE = "\"Datum\",\"Uhrzeit\",\"Beschreibung\",\"Währung\",\"Netto\",\"Guthaben\",\"Transaktionscode\",\"Name\",\"Zugehöriger Transaktionscode\"\n" +
            "\"21.12.2026\",\"10:00:00\",\"PayPal Express-Zahlung\",\"EUR\",\"-15,99\",\"0,00\",\"P1\",\"Spotify AB\",\"\"\n" +
            "\"21.12.2026\",\"10:00:00\",\"Bankgutschrift auf PayPal-Konto\",\"EUR\",\"15,99\",\"15,99\",\"F1\",\"\",\"P1\"\n" +
            "\"22.12.2026\",\"00:30:00\",\"Handyzahlung\",\"EUR\",\"20,00\",\"20,00\",\"A1\",\"Anna Beispiel\",\"\"\n"
    }
}
