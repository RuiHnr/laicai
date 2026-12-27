package de.laicai.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import de.laicai.app.bank.BankAnswer
import de.laicai.app.bank.BankConnection
import de.laicai.app.bank.BankConnections
import de.laicai.app.bank.BankException
import de.laicai.app.bank.BankLogin
import de.laicai.app.bank.BankQuestions
import de.laicai.app.data.BankData
import de.laicai.app.data.BankStorage
import de.laicai.app.data.LoginStorage
import de.laicai.app.data.freshness
import de.laicai.app.ui.BankScreen
import de.laicai.app.ui.LaicaiTheme
import de.laicai.core.AccountKind
import de.laicai.core.Bank
import de.laicai.core.BankBrand
import de.laicai.core.Importer
import de.laicai.core.Ledger
import de.laicai.core.Statement
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Connects, reads and disconnects a made-up Sparkasse. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class DirectBanksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val koeln = Bank("37050198", "Sparkasse KölnBonn", "Köln", "bank.example/fints30", BankBrand.SPARKASSE)
    private val bremen = Bank("29050101", "Die Sparkasse Bremen", "Bremen", "bank.example/fints30", BankBrand.SPARKASSE)

    private var asks: (BankQuestions) -> Unit = {}
    private var unread = emptyList<String>()
    private val used = mutableListOf<BankLogin>()
    private val from = mutableListOf<LocalDate>()
    private val forgotten = mutableListOf<String>()
    private val connection = object : BankConnection {
        override val brand = BankBrand.SPARKASSE
        override var isReady = true
        override fun banks() = listOf(koeln, bremen)
        override fun fetch(bank: Bank, login: BankLogin, since: (AccountKind, String) -> LocalDate, questions: BankQuestions): BankAnswer {
            used += login
            asks(questions)
            val iban = "DE12${bank.code}0000001234"
            from += since(AccountKind.SPARKASSE_GIRO, iban)
            val row = Statement.Row(date = LocalDate.now().minusDays(1), amount = -450, name = "Bäckerei", purpose = "")
            return BankAnswer(listOf(Statement(AccountKind.SPARKASSE_GIRO, iban, "Sparkasse account", listOf(row), 1000, LocalDate.now())), unread)
        }
        override fun cancel() = Unit
        override fun forget(code: String) { forgotten += code }
    }
    private val storage = object : BankStorage {
        @Volatile var data: BankData? = null
        override fun load() = data
        override fun save(data: BankData) { this.data = data }
        override fun delete() { data = null }
    }
    private val saved = mutableMapOf<String, BankLogin>()
    private val logins = object : LoginStorage {
        override fun save(code: String, login: BankLogin) { saved[code] = login }
        override fun load(code: String) = saved.getValue(code)
        override fun delete(code: String) { saved.remove(code) }
    }
    @Volatile private var ledger = Ledger()
    private val said = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val banks by lazy {
        DirectBanks(
            connection, storage, logins, CoroutineScope(SupervisorJob() + Dispatchers.Default),
            add = { all -> ledger = all.fold(ledger) { l, s -> Importer.import(l, s).ledger }; true },
            newest = { ledger.txs.groupBy { it.accountId }.mapValues { (_, t) -> t.maxOf { it.date } } },
            say = { said += it },
        )
    }

    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) { assertTrue("still waiting: $what, said $said", System.currentTimeMillis() < end); Thread.sleep(10) }
    }
    private fun finished() = until("the end") { !banks.isBusy }
    private fun connect() { banks.connect(koeln, " anna ", "12345"); finished() }

    @Test fun connectsAndReadsOnlyWhatIsNew() {
        connect()
        assertEquals(listOf("Sparkasse KölnBonn"), storage.data!!.links.map { it.name })
        assertEquals("anna", used.single().user)
        assertEquals(LocalDate.now().minusDays(89), from.last())
        assertEquals(1, ledger.txs.size)
        assertFalse(banks.data.value.freshness()!!.problem)
        banks.refresh()
        finished()
        assertEquals(LocalDate.now().minusDays(11), from.last())
        assertEquals(1, ledger.txs.size)
        assertEquals("the session stays readable", used[0].sessionKey, used[1].sessionKey)
    }

    @Test fun asksForATanAndTheDeviceOnlyOnce() {
        val got = mutableListOf<String?>()
        asks = { got += it.device(listOf("Altes Handy", "Pixel")); got += it.tan("Bitte TAN eingeben", null) }
        banks.connect(koeln, "anna", "12345")
        until("the devices") { banks.step.value is BankStep.Device }
        banks.answer("Pixel")
        until("the TAN") { banks.step.value is BankStep.Tan }
        banks.answer("654321")
        finished()
        banks.refresh()
        until("the second TAN") { banks.step.value is BankStep.Tan }
        banks.answer("111111")
        finished()
        assertEquals(listOf<String?>("Pixel", "654321", "Pixel", "111111"), got)
    }

    @Test fun waitsWhileYouApproveInTheOtherApp() {
        val done = java.util.concurrent.atomic.AtomicBoolean()
        asks = { it.approve(); done.set(true) }
        banks.onScreen = false
        banks.connect(koeln, "anna", "12345")
        until("the approval") { banks.step.value is BankStep.Approve }
        Thread.sleep(500)
        assertFalse(done.get())
        banks.onScreen = true
        finished()
        assertTrue(done.get())
        assertEquals(1, ledger.txs.size)
    }

    @Test fun cancellingChangesNothing() {
        connect()
        val before = storage.data
        asks = { if (it.tan("TAN", null) == null) throw BankException("Cancelled.", false, cancelled = true) }
        banks.refresh()
        until("the TAN") { banks.step.value is BankStep.Tan }
        said.clear()
        banks.cancel()
        finished()
        assertEquals(before, storage.data)
        assertEquals(emptyList<String>(), said.toList())
        assertNotNull(saved["37050198"])
    }

    @Test fun aRejectedLoginIsNeverTriedAgain() {
        connect()
        asks = { throw BankException("Rejected.", true) }
        banks.refresh()
        finished()
        assertNull(saved["37050198"])
        assertTrue(storage.data!!.links.single().loginGone)
        assertTrue(banks.data.value.freshness()!!.needsApproval)
        val tries = used.size
        banks.refresh()
        finished()
        assertEquals(tries, used.size)
        // Entering it again repairs the connection.
        asks = {}
        connect()
        assertFalse(storage.data!!.links.single().loginGone)
    }

    @Test fun aWrongFirstLoginLeavesNothingBehind() {
        asks = { throw BankException("Rejected.", true) }
        connect()
        assertNull(storage.data)
        assertEquals(emptyMap<String, BankLogin>(), saved)
        assertEquals(listOf("Rejected."), said.toList())
    }

    @Test fun oneRefusedAccountDoesNotStopTheOthers() {
        unread = listOf("9999")
        connect()
        assertEquals(1, ledger.txs.size)
        assertTrue(said.any { "9999" in it })
        assertTrue(banks.data.value.freshness()!!.problem)
    }

    @Test fun disconnectingKeepsTheTransactions() {
        connect()
        banks.delete("37050198")
        until("the end") { storage.data == null }
        assertEquals(emptyMap<String, BankLogin>(), saved)
        assertTrue("37050198" in forgotten)
        assertEquals(1, ledger.txs.size)
    }

    /** The library's list has to be readable from inside the app, too. */
    @Test fun theOnlineVersionKnowsTheSparkassen() {
        val real = BankConnections.create(RuntimeEnvironment.getApplication())!!
        assertTrue(real.banks().size > 300)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun withoutARegistrationNumberItOnlySaysSo() {
        connection.isReady = false
        connect()
        banks.refresh()
        assertEquals(emptyList<BankLogin>(), used)
        assertEquals(emptyMap<String, BankLogin>(), saved)
        assertTrue(said.all { "doesn't work yet" in it })
        rule.setContent { LaicaiTheme { Surface { Column { BankScreen(banks, true, { _, action -> action() }) {} } } } }
        rule.onNodeWithText("Doesn't work yet").assertExists()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        shot("sparkasse-not-yet")
    }

    @Test fun screenFindsYourSparkasseAndConnectsIt() {
        rule.setContent { LaicaiTheme { Surface { Column { BankScreen(banks, true, { _, action -> action() }) {} } } } }
        rule.waitUntil(5000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextInput("koln")
        rule.waitUntil(5000) { rule.onAllNodes(hasText("Sparkasse KölnBonn")).fetchSemanticsNodes().isNotEmpty() }
        shot("sparkasse-search")
        rule.onNodeWithText("Sparkasse KölnBonn").performClick()
        rule.onNode(hasSetTextAction() and hasText("User name")).performTextInput("anna")
        rule.onNode(hasSetTextAction() and hasText("Online banking PIN")).performTextInput("12345")
        shot("sparkasse-login")
        rule.onNodeWithText("Connect").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Updated just now", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        shot("sparkasse-connected")
        assertEquals("12345", used.single().password)
    }
}
