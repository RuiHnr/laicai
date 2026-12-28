package de.laicai.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.sun.net.httpserver.HttpServer
import de.laicai.app.data.Freshness
import de.laicai.app.data.OnlineData
import de.laicai.app.data.freshness
import de.laicai.app.data.OnlineStorage
import de.laicai.app.ui.LaicaiTheme
import de.laicai.app.ui.OnlineScreen
import de.laicai.connect.AccessKey
import de.laicai.connect.EnableBanking
import de.laicai.connect.OnlineAccount
import de.laicai.connect.Provider
import de.laicai.core.AccountKind
import de.laicai.core.Importer
import de.laicai.core.Ledger
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.time.LocalDate
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Connects, updates and disconnects against a made-up Enable Banking on this computer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class OnlineTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder()
        .encodeToString(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private.encoded) + "\n-----END PRIVATE KEY-----"
    private val storage = object : OnlineStorage {
        var data: OnlineData? = null
        override fun load() = data
        override fun save(data: OnlineData) { this.data = data }
        override fun delete() { data = null }
    }
    private var ledger = Ledger()
    private var hasLedger = true
    private val said = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var status = 200
    private var error = ""

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val path = x.requestURI.path
            asked += "${x.requestMethod} $path ${URLDecoder.decode(x.requestURI.rawQuery.orEmpty(), "UTF-8")}"
            val sent = x.requestBody.readBytes().decodeToString()
            val fails = path.startsWith("/accounts") && status != 200
            val text = if (fails) """{"error":"$error"}""" else when {
                path == "/application" -> """{"active":true,"redirect_urls":["https://other.example/x","https://laicai.invalid/laicai"]}"""
                path == "/aspsps" -> """{"aspsps":[{"name":"DKB","country":"DE","maximum_consent_validity":15552000},{"name":"PayPal","country":"DE"}]}"""
                path == "/auth" -> """{"url":"https://bank.example/approve"}"""
                path == "/sessions" && "PP" in sent -> """{"session_id":"s2","access":{"valid_until":"2099-01-01T00:00:00Z"},"accounts":[{"uid":"p1","cash_account_type":"CACC","currency":"EUR"}]}"""
                path == "/sessions" -> """{"session_id":"s1","access":{"valid_until":"2099-01-01T00:00:00Z"},"accounts":[{"uid":"u1","cash_account_type":"CACC","currency":"EUR","account_id":{"iban":"DE021203"}}]}"""
                path.endsWith("balances") -> """{"balances":[{"balance_type":"CLBD","balance_amount":{"currency":"EUR","amount":"10.00"}}]}"""
                path.endsWith("transactions") -> """{"transactions":[{"entry_reference":"e1","status":"BOOK","credit_debit_indicator":"DBIT","booking_date":"${LocalDate.now().minusDays(1)}","transaction_amount":{"currency":"EUR","amount":"5.00"},"creditor":{"name":"Kiosk"}}]}"""
                else -> "{}"
            }.toByteArray().decodeToString()
            x.sendResponseHeaders(if (fails) status else 200, text.toByteArray().size.toLong())
            x.responseBody.use { it.write(text.toByteArray()) }
        }
        start()
    }

    private val online by lazy {
        Online(
            storage, CoroutineScope(SupervisorJob() + Dispatchers.Default),
            add = { all, _ -> if (hasLedger) ledger = all.fold(ledger) { l, s -> Importer.import(l, s).ledger }; hasLedger },
            newest = { a -> ledger.txs.filter { it.accountId == Importer.accountId(ledger, a.kind, a.key) }.maxOfOrNull { it.date } },
            say = { said += it },
            service = { EnableBanking(AccessKey(it.appId, it.pem), "http://127.0.0.1:${server.address.port}") },
        )
    }

    @After fun stop() = server.stop(0)

    private fun <T> now(block: suspend () -> T): T = runBlocking { withTimeout(20_000) { block() } }
    private fun setUp() = now { online.setUp("app-1", pem).join() }

    private fun approve(provider: Provider, code: String) = now {
        online.connect(provider).join()
        assertEquals("https://bank.example/approve", online.pages.first())
        online.comeBack("https://laicai.invalid/laicai?state=${storage.data!!.pending!!.state}&code=$code").join()
    }

    @Test fun anUpdatedAppReadsPayPalFromTheStartOnce() {
        setUp()
        approve(Provider.DKB, "D1")
        approve(Provider.PAYPAL, "PP")
        // As an older version saved it, which left out payments in dollars.
        val old = Json.encodeToString(OnlineData.serializer(), storage.data!!.copy(connections = storage.data!!.connections.map { it.copy(currenciesRead = false) }))
        assertFalse("currenciesRead" in old)
        storage.data = Json.decodeFromString(OnlineData.serializer(), old)
        online.also { asked.clear() }
        val again = Online(storage, CoroutineScope(SupervisorJob() + Dispatchers.Default), { all, _ -> ledger = all.fold(ledger) { l, s -> Importer.import(l, s).ledger }; true },
            { a -> ledger.txs.filter { it.accountId == Importer.accountId(ledger, a.kind, a.key) }.maxOfOrNull { it.date } }, { said += it },
            { EnableBanking(AccessKey(it.appId, it.pem), "http://127.0.0.1:${server.address.port}") })
        now { again.refresh().join() }
        assertEquals(1, asked.count { "strategy=longest" in it && "/p1/" in it })
        assertEquals(0, asked.count { "strategy=longest" in it && "/u1/" in it })
        assertEquals(2, ledger.txs.size)
        asked.clear()
        now { again.refresh().join() }
        assertEquals(0, asked.count { "strategy" in it })
    }

    @Test fun connectsBothAndReadsThem() {
        setUp()
        assertEquals("https://laicai.invalid/laicai", storage.data!!.redirectUrl)
        approve(Provider.DKB, "D1")
        approve(Provider.PAYPAL, "PP")
        val data = storage.data!!
        assertNull(data.pending)
        assertEquals(listOf(Provider.DKB, Provider.PAYPAL), data.connections.map { it.provider })
        assertEquals(setOf(AccountKind.DKB_GIRO, AccountKind.PAYPAL), ledger.accounts.map { it.kind }.toSet())
        assertEquals(2, ledger.txs.size)
        assertTrue(asked.any { "strategy=longest" in it && "date_from=${LocalDate.now().minusYears(1)}" in it })
        asked.clear()
        now { online.refresh().join() }
        assertEquals(2, ledger.txs.size)
        assertEquals(2, asked.count { "date_from=${LocalDate.now().minusDays(11)}" in it && "strategy" !in it })
    }

    @Test fun anAnswerThatWasNotAskedForIsRefused() {
        setUp()
        now { online.comeBack("https://laicai.invalid/laicai?state=x&code=y").join() }
        now { online.connect(Provider.DKB).join() }
        now { online.comeBack("https://laicai.invalid/laicai?state=x&code=y").join() }
        now { online.comeBack("not an address").join() }
        assertFalse(asked.any { "/sessions" in it })
        assertTrue(said.last(), "doesn't belong" in said.last())
        now { online.comeBack("https://laicai.invalid/laicai?state=${storage.data!!.pending!!.state}&error=access_denied").join() }
        assertTrue(said.last(), "wasn't connected" in said.last())
        assertNull(storage.data!!.pending)
    }

    @Test fun openingTheAppAsksOnlyWhenTheLastTryIsLongAgo() {
        setUp()
        approve(Provider.DKB, "D1")
        asked.clear()
        said.clear()
        now { online.refreshIfDue().join() }
        assertTrue(asked.isEmpty())
        val later = System.currentTimeMillis() + Online.PAUSE_MS + 60_000
        status = 429
        now { online.refreshIfDue(later).join() }
        assertEquals(1, asked.size)
        assertTrue("a failed quiet update says nothing", said.isEmpty())
        now { online.refresh().join() }
        assertTrue(said.last(), "few updates" in said.last())
    }

    @Test fun anEndedApprovalIsToldAndKeepsTheTransactions() {
        setUp()
        approve(Provider.DKB, "D1")
        status = 401
        error = "EXPIRED_SESSION"
        now { online.refresh().join() }
        assertTrue(storage.data!!.connections.single().ended)
        assertTrue(said.last(), "has ended" in said.last())
        assertEquals(1, ledger.txs.size)
        status = 200
        approve(Provider.DKB, "D1")
        assertFalse(storage.data!!.connections.single().ended)
    }

    @Test fun rowsThatCouldNotBeStoredAreReadAgain() {
        setUp()
        hasLedger = false
        approve(Provider.DKB, "D1")
        assertTrue(storage.data!!.connections.single().readAt.isEmpty())
        hasLedger = true
        now { online.refresh().join() }
        assertEquals(1, ledger.txs.size)
    }

    @Test fun deletingEndsTheApprovals() {
        setUp()
        approve(Provider.DKB, "D1")
        now { online.delete().join() }
        assertNull(storage.data)
        assertTrue(asked.any { it.startsWith("DELETE /sessions/s1") })
        assertEquals(1, ledger.txs.size)
    }

    @Test fun homeSaysHowFreshTheNumbersAre() {
        val hour = 3_600_000L
        val now = 1000 * 24 * hour
        val account = OnlineAccount("u1", AccountKind.DKB_GIRO, "DE021203")
        fun said(read: Long?, tried: Long, until: Long = now + 90 * 24 * hour, ended: Boolean = false) =
            OnlineData("a", "", "", listOf(OnlineData.Connection(Provider.DKB, "s", until, listOf(account), read?.let { mapOf(account.key to it) }.orEmpty(), tried, ended))).freshness(now)!!
        assertEquals(Freshness("Updated 2 hours ago", false), said(now - 2 * hour, now - 2 * hour))
        assertEquals(Freshness("DKB couldn't be updated. Last read 3 days ago.", true), said(now - 72 * hour, now - hour))
        assertEquals("being offline doesn't count as a try", Freshness("Updated 3 days ago", false), said(now - 72 * hour, 0))
        assertEquals(Freshness("DKB couldn't be updated.", true), said(null, now - hour))
        assertEquals(Freshness("The approval for DKB ends in 5 days", true, true), said(now, now, until = now + 5 * 24 * hour + 1))
        assertEquals(Freshness("DKB needs a new approval", true, true), said(now, now, ended = true))
        assertNull(OnlineData("a", "", "").freshness(now))
    }

    // --- The screen ---

    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun show() = rule.setContent { LaicaiTheme(false) { Surface { OnlineScreen(online) {} } } }

    @Test fun setUpScreen() {
        show()
        rule.onNodeWithText("Check and save").performScrollTo().assertIsNotEnabled()
        shot("online-setup")
    }

    @Test fun connectedScreen() {
        val until = System.currentTimeMillis() + 180L * 24 * 3600 * 1000
        storage.data = OnlineData(
            "app-1", pem, Online.RETURN_ADDRESSES[0],
            listOf(OnlineData.Connection(Provider.DKB, "s1", until, listOf(OnlineAccount("u1", AccountKind.DKB_GIRO, "DE021203")))),
            OnlineData.Pending(Provider.PAYPAL, "st", 0),
        )
        now { online.data.first { it != null } }
        show()
        rule.onNodeWithText("Waiting for PayPal").assertExists()
        shot("online-connected")
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput("https://laicai.invalid/laicai?state=st&code=PP")
        rule.onNodeWithText("Finish connecting").performScrollTo().performClick()
        rule.waitUntil(20_000) { storage.data!!.connections.size == 2 && ledger.txs.size == 1 }
    }
}
