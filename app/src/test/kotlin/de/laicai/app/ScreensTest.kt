package de.laicai.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.laicai.app.ui.App
import de.laicai.app.ui.CardChoices
import de.laicai.app.ui.BrandLogo
import de.laicai.app.ui.FilterControls
import de.laicai.app.ui.LaicaiTheme
import de.laicai.app.ui.NoticeBar
import de.laicai.app.ui.NoticeVisuals
import de.laicai.app.ui.header
import de.laicai.app.ui.label
import de.laicai.app.ui.title
import de.laicai.core.AccountKind
import de.laicai.core.Brand
import de.laicai.core.CardKind
import de.laicai.core.Category
import de.laicai.core.CategoryStyle
import de.laicai.core.EntryFilter
import de.laicai.core.Importer
import de.laicai.core.InsightCard
import de.laicai.core.Money
import de.laicai.core.Overview
import de.laicai.core.Ledger
import de.laicai.core.Merging
import de.laicai.core.SplitPart
import de.laicai.core.StatementParser
import de.laicai.core.Foreign
import de.laicai.core.Tx
import de.laicai.core.titleOf
import de.laicai.core.withCategory
import de.laicai.core.cards
import de.laicai.core.categories
import de.laicai.core.incomeCategories
import de.laicai.core.mainCategories
import de.laicai.core.nameOf
import de.laicai.core.subcategories
import java.io.File
import java.time.LocalDate
import de.laicai.core.Period
import de.laicai.core.Span
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Walks through the screens on the computer, with made-up bank files moved to the current month.
 * Pictures of every step land in app/build/shots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val model by lazy { ViewModelProvider(rule.activity)[AppModel::class.java] }
    private val ledger get() = (model.state.value as Loaded.Ready).shown.ledger
    private var prefix = ""

    @org.junit.Before fun giveUpSoon() = androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(15, java.util.concurrent.TimeUnit.SECONDS)

    private fun start(dark: Boolean = false, change: (Ledger) -> Ledger = { it }) {
        prefix = if (dark) "dark-" else ""
        rule.setContent { LaicaiTheme(dark) { App(model, false, true, {}) { _, action -> action() } } }
        // Loading ends on the main thread, which only moves on here when told to.
        rule.waitUntil(20_000) { ShadowLooper.idleMainLooper(); model.state.value != Loaded.Loading }
        rule.runOnUiThread { model.replace(change(sample())) }
        settle()
    }

    /** The phone's keystore is missing here, so saving fails with a notice. This waits until it is gone. */
    private fun settle() {
        repeat(2) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(11_000) }
        rule.waitForIdle()
    }

    private fun sample(): Ledger {
        val months = ChronoUnit.MONTHS.between(YearMonth.of(2026, 12), YearMonth.now())
        val read = listOf("dkb.csv", "paypal.csv").fold(Ledger()) { l, f ->
            Importer.import(l, StatementParser.parse(javaClass.getResourceAsStream("/$f")!!.readBytes())).ledger
        }
        return read.copy(txs = read.txs.map { it.copy(date = it.date.plusMonths(months)) }, monthlyLimit = 60000)
    }

    private fun Ledger.fixed(vararg names: String) = copy(txFixed = txs.filter { t -> names.any { it in t.name || it in t.purpose } }.associate { it.id to true })

    private fun shot(name: String) {
        if (rule.mainClock.autoAdvance) settle()
        val dir = File("build/shots").apply { mkdirs() }
        // Dialogs live in windows of their own, drawn here in the middle of the dimmed screen.
        val windows = Class.forName("android.view.WindowManagerGlobal").let { c ->
            val views = c.getDeclaredField("mViews").apply { isAccessible = true }.get(c.getMethod("getInstance").invoke(null)) as List<*>
            views.map { it as android.view.View }.filter { it.width > 0 }
        }
        val bitmap = Bitmap.createBitmap(windows[0].width, windows[0].height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        rule.runOnUiThread {
            windows.forEachIndexed { i, view ->
                if (i > 0) canvas.drawColor(0x66000000)
                canvas.save()
                canvas.translate((bitmap.width - view.width) / 2f, (bitmap.height - view.height) / 2f)
                view.draw(canvas)
                canvas.restore()
            }
        }
        File(dir, "$prefix$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** Dialogs keep the clock busy here, so it is moved by hand while one is open. */
    private fun dialog(open: () -> Unit, block: () -> Unit) {
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        open()
        repeat(4) { rule.mainClock.advanceTimeBy(200); ShadowLooper.idleMainLooper() }
        block()
        rule.mainClock.advanceTimeBy(800)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun tap(label: String) = rule.onNodeWithContentDescription(label).performClick()
    private fun block() = rule.onNode(hasContentDescription("Spent in", substring = true))
    private fun shape() = block().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test fun monthBlockOpensAndCloses() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        shot("home")
        assertEquals("Bar", shape())
        rule.mainClock.autoAdvance = false
        block().performClick()
        for (i in 1..6) { rule.mainClock.advanceTimeBy(48); shot("opening-$i") }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("Ring", shape())
        shot("home-open")
        rule.mainClock.autoAdvance = true
        block().performTouchInput { swipeUp(startY = 700f, endY = 230f) }
        rule.waitForIdle()
        assertEquals("Bar", shape())
        block().performTouchInput { swipeDown(startY = 10f, endY = 900f) }
        rule.waitForIdle()
        assertEquals("Ring", shape())
        block().performClick()
        rule.waitForIdle()
        assertEquals("Bar", shape())
    }

    @Test fun ringPartsLeadToTheirTransactions() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        block().performClick()
        rule.waitForIdle()
        // Just right of the ring's lowest point, on its last part or the free rest; just left is the first one's end of the circle.
        block().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f - 60.dp.toPx(), height - 34.dp.toPx())) }
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
        shot("list-from-ring")
        back()
        rule.waitForIdle()
        assertEquals("Ring", shape())
        tap("Insights")
        settle()
        block().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f - 60.dp.toPx(), height - 34.dp.toPx())) }
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
        back()
        rule.waitForIdle()
        rule.onNodeWithText("Months").assertExists()
    }

    @Test fun ringLeavesRoomForLargeAmounts() {
        start { l -> l.copy(monthlyLimit = 500000, txs = l.txs.map { if (it.name == "Trattoria Roma") it.copy(amount = -1234567) else it }) }
        block().performClick()
        rule.waitForIdle()
        shot("home-open-large")
    }

    @Test fun tabsMoveSmoothly() {
        start()
        rule.mainClock.autoAdvance = false
        tap("Insights")
        for (i in 1..6) { rule.mainClock.advanceTimeBy(64); shot("tab-$i") }
        rule.mainClock.autoAdvance = true
    }

    @Test fun ownCategories() {
        start()
        tap("Insights")
        tap("Edit categories")
        tap("New category")
        settle()
        val gifts = ledger.ownCategories.single()
        rule.onNode(hasSetTextAction()).performTextInput("Gifts")
        rule.waitForIdle()
        assertEquals("Gifts", ledger.categoryNames[gifts])
        rule.onAllNodesWithContentDescription("gift").onFirst().performScrollTo().performClick()
        shot("categories-own")
        back()
        tap("Transactions")
        rule.onAllNodesWithText("Trattoria Roma").onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Gifts").onLast().performScrollTo().performClick()
        rule.waitForIdle()
        shot("detail-own-category")
        assertTrue(gifts in ledger.merchantCategory.values)
        rule.onAllNodesWithContentDescription("New category").onLast().assertExists()
        back()
        tap("Insights")
        tap("Edit categories")
        tap("Gifts")
        rule.waitForIdle()
        tap("Delete this category")
        rule.onNodeWithText("Delete Gifts?").assertExists()
        shot("categories-delete")
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(mapOf(gifts to Category.OTHER), ledger.deletedCategories)
        rule.onNodeWithContentDescription("Bring back Gifts").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(ledger.deletedCategories.isEmpty())
    }

    @Test fun subcategories() {
        start()
        tap("Settings")
        rule.onNodeWithText("Categories").performScrollTo().performClick()
        settle()
        tap("Eating out")
        settle()
        shot("subcategories")
        rule.onNodeWithText("Coffee").performClick()
        settle()
        shot("subcategory")
        rule.onNodeWithText("Color").assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performTextReplacement("Café")
        rule.waitForIdle()
        assertEquals("Café", ledger.categoryNames[Category.COFFEE])
        tap("Delete this subcategory")
        rule.onNodeWithText("Delete Café?").assertExists()
        shot("subcategory-delete")
        rule.onNodeWithText("Delete").performClick()
        settle()
        assertEquals(mapOf(Category.COFFEE to Category.EATING_OUT), ledger.deletedCategories)
        rule.onNodeWithContentDescription("Bring back Café").performScrollTo().performClick()
        settle()
        assertTrue(ledger.deletedCategories.isEmpty())
        rule.onNodeWithText("Add one").performScrollTo().performClick()
        settle()
        rule.onNode(hasSetTextAction()).performTextInput("Ice cream")
        rule.waitForIdle()
        val ice = ledger.subcategories(Category.EATING_OUT).last()
        assertEquals("Ice cream", ledger.nameOf(ice))
        back()

        tap("Transactions")
        settle()
        rule.onAllNodesWithText("Trattoria Roma").onFirst().performClick()
        settle()
        rule.onNodeWithText("Eating out · Restaurant").assertExists()
        shot("detail-subcategory")
        rule.onNodeWithText("Ice cream").performScrollTo().performClick()
        settle()
        assertTrue(ice in ledger.merchantCategory.values)
        back()
        settle()
        rule.onAllNodesWithContentDescription("Eating out").onFirst().performScrollTo().performClick()
        settle()
        shot("list-subcategories")
        rule.onNodeWithText("Ice cream").performClick()
        settle()
        rule.onAllNodesWithText("Trattoria Roma").onFirst().assertExists()
        rule.onNodeWithText("Restaurant").performClick()
        rule.onNodeWithText("Ice cream").performClick()
        settle()
        rule.onNodeWithText("Trattoria Roma").assertDoesNotExist()
        tap("Insights")
        settle()
        rule.onNodeWithContentDescription("Show subcategories of Eating out").performScrollTo().performClick()
        settle()
        shot("insights-subcategories")
        // Far enough that it isn't behind the tabs.
        rule.onNodeWithText("Net summary").performScrollTo()
        rule.onNodeWithText("Ice cream").performClick()
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
        rule.onAllNodesWithText("Trattoria Roma").onFirst().assertExists()
    }

    @Test fun incomeCategories() {
        start { l ->
            fun got(id: String, name: String, purpose: String, amount: Long) = l.txs[0].copy(id = id, date = LocalDate.now(), amount = amount, name = name, purpose = purpose)
            l.copy(txs = listOf(got("mum", "Erika Beispiel", "Für dich", 30000), got("pay", "Muster GmbH", "Lohn/Gehalt", 210000)) + l.txs)
        }
        tap("Transactions")
        settle()
        shot("list-income")
        rule.onNodeWithText("Erika Beispiel").performClick()
        settle()
        rule.onNodeWithText("Other income").performScrollTo().assertExists()
        rule.onAllNodesWithContentDescription("Allowance").onLast().performScrollTo().performClick()
        settle()
        shot("detail-income")
        assertEquals(setOf(Category.ALLOWANCE), ledger.merchantIncome.values.toSet())
        back()
        tap("Insights")
        settle()
        // Scrolling only as far as the row itself would leave it behind the tabs.
        rule.onNodeWithText("Accounts").performScrollTo()
        rule.onNodeWithText("Salary").assertExists()
        shot("insights-income")
        rule.onNodeWithText("Allowance").performClick()
        settle()
        rule.onNodeWithText("Erika Beispiel").assertExists()
        rule.onNodeWithText("Muster GmbH").assertDoesNotExist()
        back()
        rule.onNodeWithContentDescription("Edit categories").performScrollTo().performClick()
        settle()
        rule.onAllNodesWithText("Income").onLast().performClick()
        settle()
        shot("categories-income")
        tap("New category")
        settle()
        assertTrue(ledger.incomeCategories.last() in ledger.ownCategories)
    }

    @Test fun categoriesCanBeDragged() {
        start()
        tap("Insights")
        tap("Edit categories")
        settle()
        // Shopping, the fifth, goes to the front.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Shopping").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        val shopping = rule.onNodeWithContentDescription("Shopping")
        val step = with(rule.density) { 62.dp.toPx() }
        repeat(16) { shopping.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(-step / 4, 0f)) }; rule.mainClock.advanceTimeBy(48) }
        shot("categories-dragging")
        shopping.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
        assertEquals(listOf(Category.SHOPPING, Category.GROCERIES, Category.EATING_OUT), ledger.categories.take(3))
        assertEquals(12, ledger.categories.size)
        shot("categories-ordered")
    }

    @Test fun purchasesCanBeSplit() {
        start { l -> l.copy(txs = listOf(l.txs[0].copy(id = "shirts", date = LocalDate.now(), amount = -4000, name = "Zalando SE", purpose = "Zwei T-Shirts")) + l.txs) }
        tap("Transactions")
        rule.onAllNodes(hasText("Zalando", substring = true)).onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Split").performScrollTo().performClick()
        settle()
        shot("split-new")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        // A category made on the way keeps what was typed so far.
        rule.onNodeWithContentDescription("Amount for part 1").performTextReplacement("15,50")
        rule.onAllNodesWithContentDescription("New category").onLast().performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("Gifts")
        rule.onAllNodesWithContentDescription("gift").onFirst().performScrollTo().performClick()
        back()
        settle()
        shot("split-gifts")
        rule.onNodeWithText("Save").performClick()
        settle()
        val gifts = ledger.ownCategories.single()
        assertEquals(listOf(SplitPart(Category.CLOTHES, 1550), SplitPart(gifts, 2450)), ledger.splits["shirts"])
        shot("split-detail")

        rule.onNodeWithText("Change").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Add a part").performScrollTo().performClick()
        rule.onAllNodesWithContentDescription("Leisure").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Same for each").performScrollTo().performClick()
        settle()
        shot("split-three")
        rule.onNodeWithText("Save").performClick()
        settle()
        assertEquals(listOf(1334L, 1333L, 1333L), ledger.splits.getValue("shirts").map { it.share })

        rule.onNodeWithText("Change").performScrollTo().performClick()
        settle()
        tap("Remove part 1")
        rule.onNodeWithContentDescription("Amount for part 1").performTextReplacement("40")
        settle()
        shot("split-too-much")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Amount for part 1").performTextReplacement("25")
        // Taking the other part's category swaps the two.
        rule.onAllNodesWithContentDescription("Leisure").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        settle()
        assertEquals(listOf(SplitPart(Category.LEISURE, 2500), SplitPart(gifts, 1500)), ledger.splits["shirts"])
        back()
        settle()
        shot("split-list")
        rule.onAllNodesWithContentDescription("Gifts").onFirst().performScrollTo().performClick()
        settle()
        rule.onNodeWithText("of \u221240,00\u00a0€").assertExists()
        assertEquals("two parts and the total of the day", 3, rule.onAllNodesWithText("\u221215,00\u00a0€").fetchSemanticsNodes().size)
        shot("split-list-gifts")
        tap("Insights")
        settle()
        rule.onAllNodesWithText("Gifts").onFirst().performScrollTo().assertExists()
        shot("split-insights")

        tap("Transactions")
        settle()
        rule.onAllNodes(hasText("Zalando", substring = true)).onFirst().performClick()
        settle()
        rule.onNodeWithText("Change").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Don't split").performClick()
        settle()
        assertTrue(ledger.splits.isEmpty())
        rule.onNodeWithText("Shopping · Clothes").performScrollTo().assertExists()
    }

    private fun twoGiros(l: Ledger): Ledger {
        val giro = l.accounts.first { it.kind == AccountKind.DKB_GIRO }
        return l.copy(accounts = l.accounts + giro.copy(id = "DKB_GIRO:DE02120300000000209999", iban = "DE02120300000000209999"), txs = l.txs.mapIndexed { i, t -> if (i % 4 == 2 && t.accountId == giro.id) t.copy(accountId = "DKB_GIRO:DE02120300000000209999") else t })
    }

    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun accountsCanBeRenamed() {
        start(change = ::twoGiros)
        tap("Settings")
        rule.onNodeWithText("DKB account 2051").assertExists()
        shot("settings-accounts")
        dialog({ tap("Rename DKB account 9999") }) {
            rule.onNode(hasSetTextAction()).performTextReplacement("Holiday")
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithText("Save").performClick()
        }
        rule.onNodeWithText("Holiday").assertExists()
        assertEquals("Holiday", ledger.accounts.last().name)
        tap("Transactions")
        shot("list-accounts")
    }

    /** Holds something down and moves it by [x] and [y] in small steps. */
    private fun move(node: androidx.compose.ui.test.SemanticsNodeInteraction, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp, meanwhile: () -> Unit = {}) {
        val by = with(rule.density) { androidx.compose.ui.geometry.Offset(x.toPx(), y.toPx()) / 16f }
        rule.mainClock.autoAdvance = false
        node.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        repeat(16) { node.performTouchInput { moveBy(by) }; rule.mainClock.advanceTimeBy(48) }
        meanwhile()
        node.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
    }

    @Test fun accountsCanBeMoved() {
        start(change = ::twoGiros)
        val (first, payPal, second) = ledger.accounts.map { it.id }
        fun order() = ledger.accounts.map { it.id }
        tap("Settings")
        settle()
        move(rule.onNodeWithText("DKB account 9999"), 0.dp, (-132).dp) { shot("settings-moving") }
        assertEquals(listOf(second, first, payPal), order())
        for (screen in listOf("Transactions", "Insights")) {
            val before = order()
            tap(screen)
            settle()
            move(rule.onAllNodesWithContentDescription("DKB account 9999").onFirst(), 130.dp, 0.dp) { shot("moving-in-$screen") }
            assertEquals(screen, listOf(before[1], before[0], before[2]), order())
            // Letting go after holding is no tap.
            rule.onNodeWithText("Clear filters").assertDoesNotExist()
            move(rule.onAllNodesWithContentDescription("DKB account 9999").onFirst(), (-130).dp, 0.dp) { shot("moving-back-in-$screen") }
            assertEquals(screen, before, order())
            move(rule.onAllNodesWithContentDescription("DKB account 9999").onFirst(), 0.dp, 0.dp)
            assertEquals(screen, before, order())
        }
        tap("Transactions")
        settle()
        rule.onAllNodesWithContentDescription("DKB account 9999").onFirst().performClick()
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
    }

    @Test fun categoriesCanBeMovedInTheList() {
        start()
        tap("Transactions")
        settle()
        fun badge(c: Category) = rule.onAllNodesWithContentDescription(ledger.nameOf(c), useUnmergedTree = true).onFirst()
        fun shown() = ledger.mainCategories.map { it to runCatching { badge(it).fetchSemanticsNode().positionInRoot.x }.getOrDefault(-1f) }.sortedBy { it.second }.map { it.first }
        val before = shown()
        move(badge(before[0]), 120.dp, 0.dp) { shot("list-category-moving") }
        assertEquals(listOf(before[1], before[2], before[0]) + before.drop(3), ledger.mainCategories)
        rule.onNodeWithText("Clear filters").assertDoesNotExist()
        assertEquals(ledger.mainCategories, shown())
        // Waiting at the edge moves the others along, so that it gets to the very end.
        rule.mainClock.autoAdvance = false
        val first = badge(before[1])
        first.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        repeat(16) { first.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(20.dp.toPx(), 0f)) }; rule.mainClock.advanceTimeBy(48) }
        rule.mainClock.advanceTimeBy(6000)
        shot("list-category-edge")
        first.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
        assertEquals(before[1], ledger.mainCategories.last())
        assertEquals(ledger.mainCategories.filter { !it.isIncome }, ledger.categories)
        // A tap still filters, and its subcategories move the same way.
        badge(Category.EATING_OUT).performScrollTo().performClick()
        settle()
        val subs = ledger.subcategories(Category.EATING_OUT)
        move(rule.onNodeWithText(ledger.nameOf(subs[0])), 110.dp, 0.dp)
        assertEquals(subs[0], ledger.subcategories(Category.EATING_OUT)[1])
    }

    @Test fun choicesGlide() {
        start()
        fun gliding(name: String, word: String) {
            rule.mainClock.autoAdvance = false
            rule.onNodeWithText(word).performClick()
            repeat(4) { rule.mainClock.advanceTimeBy(32); ShadowLooper.idleMainLooper() }
            shot("glide-$name")
            rule.mainClock.autoAdvance = true
            settle()
        }
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performClick()
        settle()
        rule.onNodeWithText("New rule").performClick()
        settle()
        gliding("merge", "Merge")
        gliding("categorize", "Categorize")
        rule.onNodeWithText("Add a condition").performScrollTo().performClick()
        settle()
        gliding("or", "or")
        gliding("and", "and")
    }

    @Test fun daysCanBeClosed() {
        start()
        tap("Transactions")
        settle()
        val day = LocalDate.now().let { ledger.txs.first { t -> t.name.startsWith("REWE") }.date }.header()
        rule.onNodeWithText("REWE").assertExists()
        val below = { rule.onNodeWithText("Cinestar Berlin").fetchSemanticsNode().boundsInRoot.top }
        val from = below()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(day).performClick()
        val seen = List(10) { n -> rule.mainClock.advanceTimeBy(48); if (n == 2) shot("day-closing"); below() }
        rule.mainClock.autoAdvance = true
        settle()
        assertTrue("$seen", seen.count { it < from - 2 && it > below() + 2 } >= 3)
        rule.onNodeWithText("REWE").assertDoesNotExist()
        rule.onNodeWithText("Max Muster").assertExists()
        shot("day-closed")
        // What is hidden isn't selected along with the rest.
        hold("Max Muster")
        settle()
        rule.onNodeWithContentDescription("Select all").performClick()
        settle()
        rule.onNodeWithText(day).performClick()
        settle()
        rule.onNodeWithText("REWE").assertExists()
        shot("day-opened")
        rule.onNodeWithContentDescription("Select all").performClick()
        settle()
        val all = Overview(ledger).visible.count { it.month == YearMonth.now() }
        rule.onNodeWithText("$all selected").assertExists()
    }

    @Test fun recentOnesCanBeSelected() {
        start()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        settle()
        hold("REWE")
        settle()
        shot("home-select")
        rule.onNodeWithText("1 selected").assertExists()
        rule.onNodeWithText("In total").assertDoesNotExist()
        rule.onNodeWithText("Netflix").performClick()
        settle()
        rule.onNodeWithText("2 selected").assertExists()
        rule.onNodeWithText("Delete").performClick()
        settle()
        assertEquals(2, ledger.deleted.size)
        back()
        settle()
        hold("Max Muster")
        settle()
        back()
        settle()
        rule.onNodeWithText("1 selected").assertDoesNotExist()
        rule.onNodeWithText("Recent").assertExists()
    }

    @Test fun swipingBetweenTabs() {
        start()
        fun swipe(left: Boolean) { rule.onRoot().performTouchInput { if (left) swipeLeft() else swipeRight() }; settle() }
        fun open(tab: String) = rule.onNode(hasText(tab) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertIsSelected()
        swipe(left = false)
        open("Home")
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(center); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-40f, 0f)) } }
        rule.mainClock.advanceTimeBy(64)
        shot("swiping-home")
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
        open("Transactions")
        // Here it changes the month.
        swipe(left = false)
        open("Transactions")
        rule.onNodeWithText(YearMonth.now().minusMonths(1).label()).assertExists()
        tap("Settings")
        settle()
        swipe(left = true)
        open("Settings")
        swipe(left = false)
        open("Insights")
        tap("Home")
        settle()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        settle()
        hold("REWE")
        settle()
        swipe(left = true)
        rule.onNodeWithText("1 selected").assertExists()
    }

    @Config(sdk = [35], qualifiers = "w411dp-h2400dp-xhdpi")
    @Test fun cardsOpenAndCloseSmoothly() {
        start(change = { manyMonths(it).copy(insightCards = listOf(CardKind.NET, CardKind.AVERAGE, CardKind.PER_DAY, CardKind.PACE, CardKind.RING, CardKind.MONTHS).map { k -> InsightCard.of(k) }) })
        tap("Insights")
        settle()
        fun top(name: String) = rule.onAllNodesWithText(name).onFirst().fetchSemanticsNode().boundsInRoot
        fun steps(name: String, watched: () -> Float): List<Float> {
            rule.mainClock.autoAdvance = false
            rule.onNodeWithText(name).performClick()
            return List(12) { n -> rule.mainClock.advanceTimeBy(48); if (n == 2) shot("card-toggle-${name.take(3)}-${top("On track").top.toInt()}"); watched() }.also { rule.mainClock.autoAdvance = true; settle() }
        }
        fun glides(s: List<Float>, from: Float, to: Float) = assertTrue("$from to $to: $s", s.count { it > minOf(from, to) + 2 && it < maxOf(from, to) - 2 } >= 3)
        for (name in listOf("Net summary", "Net summary")) {
            val from = top("On track").top
            val seen = steps(name) { top("On track").top }
            glides(seen, from, top("On track").top)
        }
        // The second small one gets a line of its own, and comes back.
        shot("cards-pair")
        val beside = top("Left per day")
        val left = steps("Average month") { top("Left per day").left }
        shot("cards-alone")
        assertTrue(top("Left per day").left < beside.left - 100)
        glides(left, beside.left, top("Left per day").left)
        steps("Average month") { 0f }
        assertEquals(beside, top("Left per day"))
        val months = top("Months").top
        rule.mainClock.autoAdvance = false
        tap("Collapse ${CardKind.RING.title}")
        val ring = List(12) { rule.mainClock.advanceTimeBy(48); if (it == 2) shot("card-toggle-ring"); top("Months").top }
        rule.mainClock.autoAdvance = true
        settle()
        glides(ring, months, top("Months").top)
    }

    private fun dollars(l: Ledger): Ledger {
        val payPal = l.accounts.first { it.kind == AccountKind.PAYPAL }
        return l.copy(txs = listOf(Tx("usd", payPal.id, LocalDate.now(), 0, "Indie Games Inc", "Zahlung", externalId = "USD1", foreign = Foreign("USD", -2000))) + l.txs)
    }

    @Test @Config(qualifiers = "w700dp-h1000dp-xhdpi") fun eurosForDollars() {
        start(change = ::dollars)
        val before = Overview(ledger).summary(YearMonth.now()).spent
        shot("dollars-home")
        rule.onNodeWithText("in euros?", substring = true).performClick()
        settle()
        shot("dollars-detail")
        rule.onNodeWithText("Enter the amount in €").performScrollTo()
        dialog({ rule.onNodeWithText("Enter the amount in €").performClick() }) {
            rule.onNodeWithText("Save").assertIsNotEnabled()
            rule.onNodeWithText("1 € = … $").performClick()
            rule.mainClock.advanceTimeBy(400)
            rule.onNode(hasSetTextAction()).performTextInput("1,0876")
            rule.mainClock.advanceTimeBy(400)
            shot("dollars-rate")
            rule.onNodeWithText("Makes 18,39", substring = true).assertExists()
            rule.onNodeWithText("Save").performClick()
        }
        settle()
        assertEquals(-1839L, ledger.txs.first { it.id == "usd" }.amount)
        assertEquals(before + 1839, Overview(ledger).summary(YearMonth.now()).spent)
        shot("dollars-known")
    }

    @Test fun dollarsOnAPhone() {
        start(change = ::dollars)
        shot("dollars-phone-home")
        rule.onNodeWithText("in euros?", substring = true).performClick()
        settle()
        shot("dollars-phone-detail")
        rule.onNodeWithText("Split").assertDoesNotExist()
        rule.onNodeWithText("Merge").assertDoesNotExist()
    }

    @Test fun recentCanBeHidden() {
        start()
        rule.onAllNodesWithText("Trattoria Roma").onFirst().assertExists()
        tap("Hide recent transactions")
        rule.waitForIdle()
        rule.onNodeWithText("Netflix").assertDoesNotExist()
        shot("home-recent-hidden")
        tap("Show recent transactions")
        rule.onNodeWithContentDescription("Hide recent transactions").assertExists()
    }

    @Test fun filters() {
        start { it.fixed("Hausverwaltung") }
        tap("Transactions")
        shot("list")
        rule.onAllNodes(hasContentDescription("PayPal")).onFirst().performClick()
        rule.onNodeWithText("Ben Beispiel").assertExists()
        rule.onNodeWithText("Cinestar Berlin").assertDoesNotExist()
        rule.onNodeWithText("Clear filters").performClick()
        rule.onAllNodesWithText("Cinestar Berlin").onFirst().assertExists()
        rule.onAllNodes(hasContentDescription("Leisure")).onFirst().performScrollTo().performClick()
        rule.onNodeWithText("REWE").assertDoesNotExist()
        shot("list-leisure")
        rule.onNodeWithText("Clear filters").performClick()
        tap("Search")
        rule.onNode(hasSetTextAction()).performTextInput("hausverw")
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Hausverwaltung Nord").fetchSemanticsNodes().size >= 4)
        val dates = SemanticsMatcher("shows a date") { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("\\d+ [A-Z][a-z]{2}( \\d{4})?") in it.text } }
        assertTrue(rule.onAllNodes(dates, useUnmergedTree = true).fetchSemanticsNodes().size >= 4)
        shot("list-search")
    }

    /** Two years of rent, so there is more than fits next to each other. */
    @Test fun monthsCanBeBrowsedBothWays() {
        start { l ->
            val rent = l.txs.first { "Hausverwaltung" in it.name }
            l.copy(txs = l.txs + (6L..23L).map { rent.copy(id = "old$it", date = rent.date.minusMonths(it), amount = -50000 - 1000 * it) })
        }
        tap("Insights")
        val now = YearMonth.now()
        fun bar(m: YearMonth) = hasContentDescription(m.label() + ":", substring = true) and !hasContentDescription("Spent in", substring = true)
        rule.onNodeWithText("PayPal").performScrollTo()
        rule.onNode(bar(now.minusMonths(5))).performClick()
        rule.waitForIdle()
        // The later months stay in view, so there is a way back.
        rule.onNode(bar(now.minusMonths(5))).assertIsSelected()
        rule.onNode(bar(now)).assertIsDisplayed()
        shot("insights-months-earlier")
        val chart = rule.onNodeWithContentDescription("Spending by month")
        chart.performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNode(bar(now)).assertDoesNotExist()
        shot("insights-months-swiped")
        chart.performScrollToIndex(0)
        rule.onNode(bar(now.minusMonths(23))).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(now.minusMonths(23).label()).onFirst().assertExists()
        rule.onNodeWithContentDescription("Next month").performScrollTo()
        repeat(7) { tap("Next month"); rule.waitForIdle() }
        rule.onNode(bar(now.minusMonths(16))).assertIsSelected()
    }

    @Test fun insightsForOneAccount() {
        start()
        tap("Insights")
        val payPal = hasContentDescription("PayPal") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        rule.onNode(hasText("All") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertIsSelected()
        assertTrue(rule.onAllNodesWithText("Housing").fetchSemanticsNodes().isNotEmpty())
        rule.onNode(payPal).performClick()
        rule.waitForIdle()
        rule.onNode(payPal).assertIsSelected()
        rule.onNodeWithText("Housing").assertDoesNotExist()
        shot("insights-paypal")
        rule.onNodeWithText("Accounts").performScrollTo()
        shot("insights-paypal-accounts")
        // A category opens with the same account chosen.
        rule.onAllNodesWithText("Subscriptions").onFirst().performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Netflix").assertExists()
        rule.onNode(hasContentDescription("PayPal") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).assertIsSelected()
        shot("insights-paypal-list")
        back()
        settle()
        // The account row scrolls sideways itself, so the page is scrolled up first.
        rule.onNodeWithContentDescription("Edit cards").performScrollTo()
        rule.onNode(payPal).performScrollTo().assertIsSelected().performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Housing").fetchSemanticsNodes().isNotEmpty())
    }

    /** Draws every logo once, so a broken drawing fails here and not on the phone. */
    @Test fun brandLogos() {
        rule.setContent { LaicaiTheme { Surface { FlowRow { Brand.entries.forEach { BrandLogo(it, Modifier.padding(4.dp), 40.dp) } } } } }
        Brand.entries.forEach { rule.onNodeWithContentDescription(it.label).assertExists() }
        shot("brands")
    }

    @Test fun brandsInListAndDetail() {
        val names = listOf("REWE SAGT DANKE 4711", "DIRK ROSSMANN GMBH", "ANTHROPIC* CLAUDE SUB", "DB Vertrieb GmbH", "KFC Alexanderplatz", "Trattoria Roma", "Otto Beispiel", "Amazon EU S.a.r.l.", "Netflix")
        start { l -> l.copy(txs = names.mapIndexed { i, n -> l.txs[0].copy(id = "b$i", date = LocalDate.now(), amount = -1000L - i, name = n, purpose = "") }) }
        tap("Transactions")
        listOf("REWE", "Rossmann", "Anthropic", "Deutsche Bahn", "KFC", "Amazon", "Netflix").forEach { rule.onNodeWithContentDescription(it).assertExists() }
        rule.onNodeWithContentDescription("OTTO").assertDoesNotExist()
        shot("list-brands")
        rule.onNodeWithText("KFC Alexanderplatz").performClick()
        rule.onNode(hasContentDescriptionExactly("KFC")).assertExists()
        shot("detail-brand")
    }

    @Test fun moreFilters() {
        var filter by mutableStateOf(EntryFilter())
        rule.setContent { LaicaiTheme { Surface { FilterControls(filter, { filter = it }, false) {} } } }
        rule.onNodeWithText("Spent").performClick()
        rule.onNodeWithText("Not fixed").performClick()
        rule.onNodeWithText("Only merged").performClick()
        rule.onNodeWithText("From €").performTextInput("12,50")
        rule.waitForIdle()
        assertEquals(EntryFilter(direction = EntryFilter.Direction.SPENT, fixed = false, mergedOnly = true, min = 1250), filter)
        shot("filters")
    }

    @Test fun tilesLeadToTheirTransactions() {
        start { it.fixed("Hausverwaltung") }
        rule.onNodeWithText("Fixed").performClick()
        rule.onNodeWithText("Hausverwaltung Nord").assertExists()
        rule.onNodeWithText("Cinestar Berlin").assertDoesNotExist()
        shot("list-fixed")
    }

    @Test fun insightsAndCategoryLooks() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        tap("Insights")
        shot("insights")
        rule.onNodeWithText("Months").performScrollTo()
        rule.onAllNodesWithText("Fixed costs").onFirst().performScrollTo().performClick()
        rule.onNodeWithText("Housing").assertExists()
        shot("insights-fixed")
        rule.onNodeWithText("Accounts").performScrollTo()
        shot("insights-accounts")
        rule.onNodeWithContentDescription("Edit categories").performScrollTo().performClick()
        shot("categories")
        rule.onNodeWithContentDescription("Color 7").performScrollTo().performClick()
        settle()
        rule.onNodeWithContentDescription("carrot").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(CategoryStyle(6, "carrot"), ledger.categoryStyles[Category.GROCERIES])
        shot("categories-changed")
        rule.onNodeWithText("Reset").performClick()
        rule.waitForIdle()
        assertTrue(ledger.categoryStyles.isEmpty())
        back()
        tap("Settings")
        shot("settings")
    }

    /** On a wider screen, because a dialog with a text field never settles at phone width in Robolectric, even a bare one. */
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun merging() {
        start()
        rule.onAllNodes(hasContentDescription("into Trattoria Roma", substring = true)).onFirst().performClick()
        rule.waitForIdle()
        assertEquals(1, ledger.allocations.size)
        tap("Transactions")
        rule.onAllNodesWithText("Trattoria Roma").onFirst().performClick()
        shot("detail-payback")
        rule.onNodeWithText("Merge more").performClick()
        shot("pick")
        rule.onAllNodesWithText("Anna Beispiel").onFirst().performClick()
        dialog({ rule.onNodeWithText("Merge 1 selected").performClick() }) {
            rule.onNodeWithText("20,00").performTextReplacement("15,50")
            rule.mainClock.advanceTimeBy(300)
            shot("pick-amount")
            rule.onNodeWithText("Merge").performClick()
        }
        assertEquals(3550L, ledger.allocations.sumOf { it.amount })
        back()
        settle()

        tap("Search")
        rule.onNode(hasSetTextAction()).performTextInput("hausverw")
        rule.onAllNodesWithText("Hausverwaltung Nord").onFirst().performClick()
        rule.onNodeWithText("Merge").performClick()
        rule.onNode(hasSetTextAction() and hasText("Search")).performTextInput("netflix")
        rule.onAllNodesWithText("Netflix").onFirst().performClick()
        dialog({ rule.onNodeWithText("Merge 1 selected").performClick() }) {
            shot("pick-combine")
            rule.onNodeWithText("Merge").performClick()
        }
        assertEquals(1, ledger.groups.size)
        shot("detail-group")
        dialog({ tap("Rename") }) {
            rule.onNode(hasSetTextAction() and hasText("Hausverwaltung Nord + Netflix")).performTextReplacement("Home")
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithText("Save").performClick()
        }
        assertEquals("Home", ledger.groups[0].name)
        rule.onNodeWithText("Netflix").performClick()
        rule.onNodeWithText("Part of Home").assertExists()
        shot("detail-part")
        back()
        rule.onNodeWithText("Between my own accounts").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(2, ledger.ownTransfers.size)
        rule.onNodeWithText("Between my own accounts").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Separate all").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(ledger.groups.isEmpty())
    }

    @Test fun suggestionsShowBothSides() {
        val long = "Restaurant Zum Goldenen Hirschen am Alten Marktplatz Berlin"
        start { l ->
            val roma = l.txs.first { it.name == "Trattoria Roma" }
            l.copy(txs = l.txs.map { if (it.id == roma.id) it.copy(name = long) else it } + roma.copy(id = "other", date = roma.date.minusDays(1), amount = -4000, name = "Pizzeria Napoli", purpose = "Tisch 12", externalId = null))
        }
        shot("suggestions")
        rule.onAllNodes(hasText("Anna Beispiel") and hasClickAction()).onFirst().performClick()
        settle()
        rule.onNodeWithText("Merge these?").assertExists()
        rule.onNodeWithText("Pizza danke!").assertExists()
        shot("suggestion")
        rule.onNode(hasScrollAction() and hasAnyDescendant(hasText("You pay"))).performTouchInput { swipeUp() }
        settle()
        shot("suggestion-others")
        val before = ledger
        rule.onAllNodesWithText("Pizzeria Napoli").onLast().performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Tisch 12").performScrollTo().performClick()
        settle()
        // The bill itself is one more tap away, and going back leads here again with the same choice.
        rule.onNodeWithText("Fixed cost").assertExists()
        back()
        settle()
        rule.onNodeWithText("Tisch 12").assertExists()
        shot("suggestion-other-bill")
        rule.onNodeWithText("Merge").performClick()
        settle()
        assertEquals("other", ledger.allocations.single().billId)
        rule.onNodeWithText("Merge these?").assertDoesNotExist()
        rule.runOnUiThread { model.replace(before) }
        settle()
        rule.onAllNodes(hasText("Anna Beispiel") and hasClickAction()).onFirst().performClick()
        settle()
        rule.onNodeWithText("Not a payback").performClick()
        settle()
        assertEquals(1, ledger.dismissed.size)
        rule.onNodeWithText("Merge these?").assertDoesNotExist()
    }

    /** Rent and electricity over some months, with the last month's merged already. */
    private fun rentAndPower(l: Ledger): Ledger {
        val one = l.txs[0]
        fun row(id: String, ago: Long, day: Int, amount: Long, name: String) = one.copy(id = id, date = YearMonth.now().minusMonths(ago).atDay(day), amount = amount, name = name, purpose = "", externalId = null)
        val rows = (1L..4L).flatMap { listOf(row("rent$it", it, 1, -70000, "Hausverwaltung Nord"), row("power$it", it, 5, -9000 + it * 100, "Stadtwerke Berlin")) }
        return l.copy(txs = rows, allocations = emptyList(), pairs = emptyList(), groups = listOf(de.laicai.core.TxGroup(listOf("rent1", "power1"))))
    }

    @Test fun mergeRules() {
        start(change = ::rentAndPower)
        tap("Transactions")
        tap("Previous month")
        settle()
        rule.onNodeWithText("Hausverwaltung Nord + Stadtwerke Berlin").performClick()
        settle()
        shot("rule-offer")
        rule.onNodeWithText("Always merge these").performScrollTo().performClick()
        settle()
        shot("rule-new")
        assertEquals("nothing happens before it is confirmed", 1, ledger.groups.size)
        rule.onNodeWithText(YearMonth.now().minusMonths(3).let { it.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) }, substring = true).performClick()
        rule.onNodeWithText("Merge these and new ones").performClick()
        settle()
        assertEquals(3, ledger.groups.size)
        assertEquals(setOf("power3"), ledger.mergeRules.single().skip)
        shot("rule-active")
        rule.onNodeWithText("Merged every time").performScrollTo().performClick()
        settle()
        shot("rule-screen")
        back()
        rule.onNodeWithText("Separate all").performScrollTo().performClick()
        settle()
        assertEquals(setOf("power3", "rent1", "power1"), ledger.mergeRules.single().skip)
        back()
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performScrollTo().performClick()
        settle()
        shot("rules")
        rule.onNodeWithText("Merge").performClick()
        settle()
        rule.onNodeWithText("Merged 2 times").performClick()
        settle()
        rule.onNodeWithText("Delete this rule").performClick()
        settle()
        assertTrue(ledger.mergeRules.isEmpty())
        assertEquals(2, ledger.groups.size)
        shot("rules-empty")
    }

    private fun shows(text: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun rulesFromConditions() {
        start { l -> rentAndPower(l).copy(groups = emptyList()) }
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performScrollTo().performClick()
        settle()
        shot("rules-first")
        rule.onNodeWithText("New rule").performClick()
        settle()
        rule.onNodeWithText("Merge").performClick()
        settle()
        shot("rule-edit-empty")
        rule.onNodeWithText("Save rule").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Name to look for").performTextInput("hausv")
        settle()
        shot("rule-edit-ideas")
        rule.onNodeWithText("Hausverwaltung Nord").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Name contains \u201cHausverwaltung Nord\u201d").assertExists()
        rule.onNodeWithText("Name\u2026").performClick()
        rule.onNodeWithContentDescription("Name to look for").performTextInput("Netflix")
        rule.onNodeWithContentDescription("Add a condition to the second transaction").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Name to look for").performScrollTo().performTextInput("stadtwerke")
        rule.onNodeWithText("or").performScrollTo().performClick()
        rule.waitForIdle()
        shows("Save and merge 4")
        shot("rule-edit")
        rule.onNodeWithText("Custom").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("At most this many days apart").performTextReplacement("4")
        shows("Save and merge 4")
        rule.onNodeWithText("At most this many days apart").performTextReplacement("x")
        rule.waitForIdle()
        rule.onNodeWithText("Save rule").assertIsNotEnabled()
        rule.onNodeWithText("Month").performScrollTo().performClick()
        rule.onNodeWithText("Only the closest").performScrollTo().performClick()
        shows("Save and merge 4")
        rule.onAllNodesWithText("\u2212700,00\u00a0€ Hausverwaltung Nord", substring = true).onLast().performScrollTo().performClick()
        settle()
        shot("rule-edit-matches")
        assertTrue("nothing happens before it is saved", ledger.groups.isEmpty() && ledger.mergeRules.isEmpty())
        rule.onNodeWithText("Save and merge 3").performClick()
        settle()
        assertEquals(3, ledger.groups.size)
        assertEquals(setOf("power4"), ledger.mergeRules.single().skip)
        shot("rules-own")
        rule.onNodeWithText("Merged 3 times").performClick()
        settle()
        shot("rule-own")
        rule.onNodeWithText("Change rule").performClick()
        settle()
        shows("Nothing yet.")
        rule.onNodeWithText("Name (optional)").performScrollTo().performTextInput("Home")
        settle()
        rule.onNodeWithText("Save rule").performClick()
        settle()
        assertEquals("Home", ledger.mergeRules.single().name)
        assertEquals(3, ledger.groups.size)
    }

    private fun of(name: String) = Loaded.Ready::class.java.cast(model.state.value)!!.shown.overview.visible.filter { name in it.title }.map { it.category }.toSet()

    @Test fun categoriesFromConditions() {
        start { l ->
            val one = l.txs[0].copy(accountId = l.accounts[0].id, purpose = "", externalId = null)
            fun row(id: String, ago: Long, amount: Long, name: String) = one.copy(id = id, date = LocalDate.now().minusDays(ago), amount = amount, name = name)
            l.copy(txs = l.txs + listOf(row("cheap", 1, -1299, "Amazon"), row("laptop", 2, -89900, "Amazon"), row("tv", 40, -45000, "Amazon"), row("anna", 3, 4000, "Anna Beispiel")))
        }
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("New rule").performClick()
        settle()
        shot("sort-empty")
        rule.onNodeWithText("Save rule").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Name to look for").performTextInput("Amazon")
        rule.onNodeWithText("Name contains \u201cAmazon\u201d").performClick()
        rule.onNodeWithContentDescription("Add a condition to the transaction").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("In or out").assertDoesNotExist()
        rule.onAllNodesWithText("Amount").onLast().performScrollTo().performClick()
        rule.onNodeWithText("From €").performTextInput("100")
        shows("2 matches")
        // Switching to merging and back keeps the conditions.
        rule.onNodeWithText("Merge").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("At least 100,00\u00a0€").assertExists()
        rule.onNodeWithText("Second transaction").assertExists()
        rule.onNodeWithText("Categorize").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Choose a category to see it here.").assertExists()
        rule.onNodeWithContentDescription("Shopping").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Electronics").performScrollTo().performClick()
        shows("Save and sort 2")
        shot("sort-edit")
        rule.onAllNodesWithText("instead of Shopping", substring = true).onLast().performScrollTo()
        settle()
        shot("sort-edit-matches")
        assertTrue("nothing happens before it is saved", ledger.categoryRules.isEmpty())
        rule.onNodeWithText("Save and sort 2").performClick()
        settle()
        assertEquals(setOf(Category.SHOPPING, Category.ELECTRONICS), of("Amazon"))
        rule.onNodeWithText("Shopping \u00b7 Electronics, 2 transactions").assertExists()

        // One for received money, in a category made on the way.
        rule.onNodeWithText("New rule").performClick()
        settle()
        rule.onNodeWithContentDescription("Name to look for").performTextInput("anna")
        rule.onNodeWithText("Received").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("New category").performScrollTo().performClick()
        settle()
        rule.onNodeWithContentDescription("Category name").performTextInput("Flat share")
        back()
        settle()
        rule.onNodeWithText("Goes into Flat share").assertExists()
        rule.onNodeWithText("Name contains \u201canna\u201d").assertExists()
        shows("Save and sort")
        rule.onNodeWithText("Save and sort", substring = true).performClick()
        settle()
        assertEquals("sort2", ledger.categoryRules.first().id)
        assertEquals("Flat share", ledger.categoryNames[of("Anna Beispiel").single()])
        shot("sort-rules")

        // The order can be changed, also without dragging.
        val move = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.CustomActions) and androidx.compose.ui.test.hasAnyDescendant(hasText("anna", substring = true))).onFirst()
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].single { it.label == "Move back" }
        rule.runOnUiThread { move.action() }
        settle()
        assertEquals(listOf("sort1", "sort2"), ledger.categoryRules.map { it.id })

        // Leaving one out, and deleting the rule.
        rule.onNodeWithText("Name contains \u201cAmazon\u201d", substring = true).performClick()
        settle()
        rule.onNodeWithText("Save rule").assertExists()
        rule.onAllNodesWithText("instead of Shopping", substring = true).onLast().performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Save rule").performClick()
        settle()
        assertEquals(setOf("tv"), ledger.categoryRules.first().skip)
        rule.onNodeWithText("Name contains \u201cAmazon\u201d", substring = true).performClick()
        settle()
        tap("Delete this rule")
        settle()
        assertEquals(setOf(Category.SHOPPING), of("Amazon"))
    }

    private fun openRules() { tap("Settings"); settle(); rule.onNodeWithText("Rules").performScrollTo().performClick(); settle() }

    @Test fun choicesForAShopAreRules() {
        start { l -> l.withCategory(l.txs.first { "REWE" in it.name }, Category.EATING_OUT, everywhere = true) }
        openRules()
        shot("rules-shops")
        rule.onNodeWithText("Automatic").assertExists()
        rule.onNodeWithText("REWE").performClick()
        settle()
        shot("rule-shop")
        rule.onNodeWithText("Everything from here goes into Eating out, and new ones too.").assertExists()
        rule.onAllNodesWithContentDescription("Leisure").onLast().performClick()
        settle()
        assertEquals(setOf(Category.LEISURE), of("REWE"))
        rule.onNodeWithText("Set your own conditions").performClick()
        settle()
        rule.onNodeWithText("Name contains \u201cREWE\u201d").assertExists()
        back()
        settle()
        tap("Delete this rule")
        settle()
        rule.onNodeWithText("Automatic").assertDoesNotExist()
        assertTrue(ledger.merchantCategory.isEmpty())
    }

    @Test fun rulesAreInGroups() {
        start { l ->
            val shops = rentAndPower(l).let { it.copy(txs = l.txs + it.txs, accounts = l.accounts) }.withCategory(l.txs.first { "REWE" in it.name }, Category.EATING_OUT, everywhere = true)
            val sorted = listOf("Amazon" to Category.TRAVEL, "Netflix" to Category.LEISURE).fold(shops) { it, (name, c) ->
                de.laicai.core.CategoryRules.save(it, de.laicai.core.CategoryRules.blank(it).copy(where = listOf(listOf(de.laicai.core.Condition(text = name))), category = c))
            }
            val repeated = de.laicai.core.MergeRules.add(sorted, de.laicai.core.MergeRules.from(sorted, "rent1")!!)
            val own = de.laicai.core.MergeRules.blank(repeated).let { r -> r.copy(parts = listOf("Trattoria", "Cinestar").map { de.laicai.core.MergeRules.blankPart().copy(where = listOf(listOf(de.laicai.core.Condition(text = it)))) }) }
            de.laicai.core.MergeRules.add(repeated, own)
        }
        openRules()
        shot("rules-category")
        rule.onNodeWithText("Always merge these", substring = true).assertDoesNotExist()
        rule.onNodeWithText("REWE").assertExists()
        rule.onNodeWithText("Automatic").performClick()
        settle()
        rule.onNodeWithText("REWE").assertDoesNotExist()
        rule.onNodeWithText("Name contains \u201cAmazon\u201d").assertExists()
        shot("rules-closed")
        rule.onNodeWithText("Your own").performClick()
        settle()
        rule.onNodeWithText("Name contains \u201cAmazon\u201d").assertDoesNotExist()
        rule.onNodeWithText("Your own").performClick()
        settle()
        // What is closed stays closed while a rule is open.
        rule.onNodeWithText("Name contains \u201cAmazon\u201d").performClick()
        settle()
        back()
        settle()
        rule.onNodeWithText("REWE").assertDoesNotExist()
        rule.onNodeWithText("Merge").performClick()
        settle()
        shot("rules-merge")
        rule.onNodeWithText("Trattoria + Cinestar").assertExists()
        rule.onNodeWithText("Automatic").performClick()
        settle()
        rule.onNodeWithText("Hausverwaltung Nord + Stadtwerke Berlin").assertDoesNotExist()
        // A new rule is of the kind that is open.
        rule.onNodeWithText("New rule").performClick()
        settle()
        rule.onNodeWithText("Second transaction").assertExists()
        rule.onNodeWithText("Categorize").performClick()
        settle()
        rule.onNodeWithText("Second transaction").assertDoesNotExist()
        back()
        settle()
        rule.onNodeWithText("Name contains \u201cAmazon\u201d").assertExists()
    }

    @Test fun typingSuggestsCleanNames() {
        start()
        openRules()
        rule.onNodeWithText("New rule").performClick()
        settle()
        rule.onNodeWithContentDescription("Name to look for").performTextInput("rewe")
        settle()
        shot("rule-names")
        rule.onAllNodesWithText("REWE").onFirst().performClick()
        settle()
        rule.onNodeWithText("Name contains \u201cREWE\u201d").assertExists()
        rule.onNodeWithContentDescription("Name to look for").assertDoesNotExist()
        shows("5 matches")
    }

    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun namesInSettings() {
        start { l -> l.copy(txs = l.txs + (1..3).map { l.txs[0].copy(id = "elb$it", externalId = null, name = "sp.elbenwald/cottbus", purpose = "", amount = -2000L - it) }) }
        tap("Settings")
        settle()
        rule.onNodeWithText("Names").performScrollTo().performClick()
        settle()
        rule.onNodeWithContentDescription("Search names").performTextInput("elben")
        settle()
        dialog({ rule.onNodeWithText("sp.elbenwald/cottbus").performClick() }) {
            shot("names-dialog")
            rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Elbenwald")
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithText("Save").performClick()
        }
        settle()
        assertEquals(3, ledger.txs.count { ledger.titleOf(it) == "Elbenwald" })
        rule.onNodeWithText("Was sp.elbenwald/cottbus").assertExists()
        rule.onNodeWithContentDescription("Search names").performTextReplacement("")
        settle()
        shot("names")
        tap("Use the original name of Elbenwald")
        settle()
        assertTrue(ledger.merchantNames.isEmpty())
    }

    @Test fun aRuleFromATransaction() {
        start()
        toList()
        rule.onAllNodesWithText("REWE").onFirst().performClick()
        settle()
        rule.onNodeWithText("Categorize by conditions").performScrollTo()
        settle()
        shot("sort-from-detail")
        rule.onNodeWithText("Categorize by conditions").performClick()
        settle()
        rule.onNodeWithText("Name contains \u201cREWE\u201d").assertExists()
        shows("Nothing changes now.")
        rule.onAllNodesWithContentDescription("Eating out").onLast().performScrollTo().performClick()
        shows("Save and sort")
        rule.onNodeWithText("Save and sort", substring = true).performClick()
        settle()
        assertEquals(setOf(Category.EATING_OUT), of("REWE"))
        rule.onNodeWithText("Categorized by your rule").performScrollTo().assertExists()
        // Choosing by hand still works, here for the whole shop.
        rule.onAllNodesWithContentDescription("Leisure").onLast().performScrollTo().performClick()
        settle()
        assertEquals(1, ledger.txCategory.size)
        assertEquals(setOf(Category.EATING_OUT, Category.LEISURE), of("REWE"))
        rule.onNodeWithText("Categorize by conditions").performScrollTo().assertExists()
    }

    @Test fun everyKindOfCondition() {
        start { l -> rentAndPower(l).copy(groups = emptyList(), accounts = l.accounts) }
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("New rule").performClick()
        settle()
        rule.onNodeWithText("Merge").performClick()
        settle()
        tap("Remove second transaction")
        rule.waitForIdle()
        rule.onNodeWithText("Everything that matches is merged into one.").assertExists()
        rule.onNodeWithText("Name\u2026").performClick()
        rule.waitForIdle()
        fun kind(label: String) { rule.onAllNodesWithText(label).onLast().performScrollTo().performClick(); rule.waitForIdle() }
        kind("Amount")
        rule.onNodeWithText("From €").performTextInput("80")
        rule.onNodeWithText("To €").performTextInput("70")
        rule.waitForIdle()
        rule.onNodeWithText("Amount\u2026").assertExists()
        rule.onNodeWithText("To €").performTextReplacement("700")
        shows("8 matches")
        shows("Save and merge 4")
        rule.onAllNodesWithText("Day").onFirst().performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("From day").performTextInput("28")
        rule.onNodeWithText("To day").performTextInput("3")
        shows("Day 28 to 3 of the month")
        shows("4 matches")
        kind("In or out")
        shows("Money you spent")
        shot("rule-edit-direction")
        rule.onAllNodesWithText("Received").onLast().performClick()
        shows("0 matches")
        kind("Account")
        shot("rule-edit-account")
        kind("IBAN")
        rule.onNodeWithContentDescription("IBAN to look for").performTextInput("DE99")
        shows("0 matches")
        kind("Purpose")
        rule.onNodeWithText("Without").performClick()
        rule.onNodeWithContentDescription("Purpose to look for").performTextInput("miete")
        shows("8 matches")
    }

    @Test fun anOlderRuleCanBeChanged() {
        start { l -> rentAndPower(l).let { r -> de.laicai.core.MergeRules.add(r, de.laicai.core.MergeRules.from(r, "rent1")!!) } }
        val before = ledger
        tap("Settings")
        settle()
        rule.onNodeWithText("Rules").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Merge").performClick()
        settle()
        rule.onNodeWithText("Merged 4 times").performClick()
        settle()
        rule.onNodeWithText("Change rule").performClick()
        settle()
        shot("rule-edit-older")
        rule.onNodeWithText("Name contains \u201cStadtwerke Berlin\u201d").assertExists()
        shows("Nothing yet.")
        rule.onNodeWithText("Save rule").performClick()
        settle()
        assertEquals(before.groups, ledger.groups)
        assertTrue(ledger.mergeRules.single().isCustom)
        rule.onNodeWithText("Merged so far").assertExists()
    }

    /** On a wider screen for the same reason as [merging]. */
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun aPaybackCanBeLargerThanTheBill() {
        start { l ->
            val one = l.txs[0].copy(date = LocalDate.now(), purpose = "", externalId = null)
            l.copy(txs = listOf(one.copy(id = "bill", amount = -5000, name = "Cinestar Berlin"), one.copy(id = "back", amount = 7500, name = "Max Muster")), pairs = emptyList())
        }
        tap("Transactions")
        rule.onNodeWithText("Cinestar Berlin").performClick()
        rule.onNodeWithText("Merge").performClick()
        rule.onAllNodesWithText("Max Muster").onLast().performClick()
        dialog({ rule.onNodeWithText("Merge 1 selected").performClick() }) {
            rule.onNodeWithText("Cinestar Berlin then shows as +25,00\u00a0€.").assertExists()
            shot("payback-larger")
            rule.onNodeWithText("Merge").performClick()
        }
        assertEquals(7500L, ledger.allocations.single().amount)
        shot("payback-larger-detail")
        // The rest of a payback that covered the bill exactly can be added from its side too.
        rule.runOnUiThread { model.merge("back", "bill", 5000) }
        rule.waitForIdle()
        rule.onNodeWithText("Paid back").assertExists()
        rule.onAllNodesWithText("Max Muster").onLast().performClick()
        settle()
        rule.onNodeWithText("Merge the rest").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Cinestar Berlin").onLast().performClick()
        dialog({ rule.onNodeWithText("Merge 1 selected").performClick() }) { rule.onNodeWithText("Merge").performClick() }
        assertEquals(7500L, ledger.allocations.single().amount)
        back()
        settle()
        rule.onNodeWithText("Paid back").assertExists()
        rule.onNodeWithText("Merge more").assertExists()
        back()
        settle()
        rule.onNodeWithText("Max Muster").assertDoesNotExist()
        shot("payback-larger-list")
    }

    @Test fun emptyAndOverLimit() {
        start { Ledger() }
        rule.onNodeWithText("Start with your bank's file").assertExists()
        shot("empty")
        rule.runOnUiThread { model.replace(sample().copy(monthlyLimit = 20000)) }
        rule.waitForIdle()
        rule.onNodeWithText("Over").assertExists()
        shot("over")
        block().performClick()
        settle()
        shot("over-open")
        block().performClick()
        // Exactly used up is a warning too.
        val spent = (model.state.value as Loaded.Ready).shown.overview.summary(YearMonth.now()).spent
        rule.runOnUiThread { model.replace(sample().copy(monthlyLimit = spent)) }
        settle()
        rule.onNodeWithText("Left").assertExists()
        rule.onNode(hasContentDescription("limit reached", substring = true)).assertExists()
        shot("limit-reached")
    }

    // --- Holding things down ---

    private fun hold(text: String) { rule.onAllNodesWithText(text).onFirst().performTouchInput { longClick() }; rule.waitForIdle() }
    /** In the sheet, and not in the filters behind it. */
    private fun pick(category: String) = rule.onAllNodesWithContentDescription(category).onLast().performClick()
    private fun closeSheet() { rule.onNodeWithContentDescription("Close").performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, 40f)) }; settle() }

    @Test fun holdingTheBigNumber() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        block().performTouchInput { longClick() }
        shot("hold-month")
        assertEquals("holding doesn't also open the ring", "Bar", shape())
        rule.onNodeWithText("Show in Insights").performClick()
        settle()
        rule.onNodeWithText("Months").assertExists()
        block().performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width / 2f - 60.dp.toPx(), height - 34.dp.toPx())) }
        shot("hold-slice")
        rule.onNodeWithText("Edit this category").assertExists()
        back()
        settle()
        rule.onNodeWithText("Edit this category").assertDoesNotExist()
        block().performTouchInput { longClick() }
        settle()
        rule.onNodeWithText("Show the transactions").performClick()
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
    }

    @Config(sdk = [35], qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun holdingInTheCards() {
        start(change = ::manyMonths)
        tap("Insights")
        settle()
        // A shop, a month in a chart, and a whole card.
        hold("Zalando")
        rule.onNodeWithText("Rename").assertExists()
        closeSheet()
        rule.onAllNodesWithContentDescription(YearMonth.now().minusMonths(1).label() + ":", substring = true).onLast().performTouchInput { longClick() }
        shot("hold-in-cards")
        rule.onNodeWithText("Show in Insights").assertExists()
        closeSheet()
        // Holding the card itself edits the cards instead.
        hold("Paid back by friends")
        settle()
        rule.onNodeWithContentDescription("Done").performClick()
        settle()
        block().performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width * 0.03f, height * 0.9f)) }
        settle()
        rule.onNodeWithContentDescription("Done").performClick()
        settle()
        hold("on 1 shared bill, taken off your spending")
        settle()
        rule.onNodeWithContentDescription("Remove Paid back by friends").assertExists()
        back()
        settle()
        rule.onNodeWithContentDescription("Edit cards").assertExists()
        rule.onNodeWithContentDescription("Done").assertDoesNotExist()
    }

    @Test fun holdingASuggestion() {
        start()
        rule.onAllNodes(hasText("Anna Beispiel") and hasClickAction()).onFirst().performTouchInput { longClick() }
        settle()
        shot("hold-suggestion")
        rule.onNodeWithText("Rename").assertExists()
    }

    private val view get() = (model.state.value as Loaded.Ready).shown.overview
    private fun toList() { tap("Transactions"); settle() }

    @Test fun holdingARow() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        toList()
        shot("list-day-totals")
        hold("REWE")
        shot("select-one")
        // All that holding a row offered before is one tap further now.
        tap2("More")
        shot("hold-row")
        pick("Shopping")
        rule.waitForIdle()
        settle()
        val rewe = { view.entries.filter { it.title == "REWE" }.map { it.category } }
        assertEquals(setOf(Category.SHOPPING), rewe().toSet())
        closeSheet()
        rule.onNodeWithContentDescription("Home").assertExists()
        hold("REWE")
        tap2("More")
        pick("Health")
        rule.waitForIdle()
        assertEquals(setOf(Category.HEALTH), rewe().toSet())
    }

    private fun tap2(text: String) { rule.onAllNodesWithText(text).onLast().performClick(); settle() }

    @Test fun selectingSeveral() {
        start()
        toList()
        hold("REWE")
        rule.onNodeWithText("1 selected").assertExists()
        rule.onNodeWithText("Cinestar Berlin").performClick()
        settle()
        shot("select-two")
        rule.onNodeWithText("2 selected").assertExists()
        rule.onNodeWithText("More").assertDoesNotExist()
        // The month before can be searched for more, and what is selected stays.
        rule.onNodeWithContentDescription("Previous month").performClick()
        settle()
        shot("select-other-month")
        rule.onNodeWithText("2 not in this list", substring = true).assertExists()
        rule.onNodeWithContentDescription("Next month").performClick()
        settle()
        tap2("Category")
        shot("select-category")
        pick("Health")
        settle()
        fun of(name: String, month: YearMonth = YearMonth.now()) = view.visible.filter { name in it.title && it.month == month }.map { it.category.top }.toSet()
        assertEquals(setOf(Category.HEALTH), of("REWE"))
        assertEquals(setOf(Category.HEALTH), of("Cinestar"))
        assertEquals("others from the shop keep theirs", setOf(Category.GROCERIES), of("REWE", YearMonth.now().minusMonths(1)))
        rule.onNodeWithText("2 selected").assertDoesNotExist()
        closeSheet()

        hold("REWE")
        tap("Select all")
        settle()
        shot("select-all")
        val listed = view.visible.count { it.month == YearMonth.now() }
        rule.onNodeWithText("$listed selected").assertExists()
        // Money in and out have different categories.
        rule.onNodeWithText("Category").assertIsNotEnabled()
        tap("Select all")
        settle()
        rule.onNodeWithContentDescription("Home").assertExists()

        hold("REWE")
        rule.onNodeWithText("Cinestar Berlin").performClick()
        tap2("Fixed")
        assertEquals(2, view.visible.count { it.fixed })
        hold("REWE")
        back()
        settle()
        rule.onNodeWithText("1 selected").assertDoesNotExist()
        rule.onAllNodesWithText("Transactions").onFirst().assertIsDisplayed()
    }

    @Test fun deletingAndRestoring() {
        start()
        toList()
        val before = view.summary(YearMonth.now()).spent
        hold("REWE")
        rule.onNodeWithText("Cinestar Berlin").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        shot("deleted")
        rule.onNodeWithText("REWE").assertDoesNotExist()
        assertEquals(before - 4317 - 3600, view.summary(YearMonth.now()).spent)

        tap("More filters")
        settle()
        shot("delete-filter")
        rule.onNodeWithText("Show the 2 deleted ones").performClick()
        rule.onNodeWithContentDescription("Close sheet").performClick()
        settle()
        shot("deleted-list")
        rule.onNodeWithText("REWE").performClick()
        settle()
        shot("deleted-detail")
        back()
        settle()
        hold("REWE")
        rule.onNodeWithText("Merge").assertDoesNotExist()
        tap2("Restore")
        rule.onNodeWithText("REWE").assertDoesNotExist()
        rule.onNodeWithText("Cinestar Berlin").performClick()
        settle()
        tap2("Restore")
        assertEquals(before, view.summary(YearMonth.now()).spent)
        assertTrue(ledger.deleted.isEmpty())
    }

    @Config(sdk = [35], qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun mergingTheSelected() {
        start()
        toList()
        // Two friends and the dinner they pay back.
        hold("Max Muster")
        rule.onNodeWithText("Anna Beispiel").performClick()
        rule.onNodeWithText("Trattoria Roma").performClick()
        settle()
        shot("select-to-merge")
        dialog({ rule.onNodeWithText("Merge").performClick() }) {
            shot("select-merge-dialog")
            rule.onNodeWithText("Together they cost you 40,00", substring = true).assertExists()
            rule.onAllNodesWithText("Merge").onLast().performClick()
        }
        settle()
        assertEquals(-4000L, view.visible.first { it.title == "Trattoria Roma" }.net)
        rule.onNodeWithText("3 selected").assertDoesNotExist()
        rule.onNodeWithText("Max Muster").assertDoesNotExist()
        // One alone goes on to choosing what it belongs to.
        hold("REWE")
        tap2("Merge")
        rule.onNodeWithText("Merge with").assertExists()
        shot("select-merge-with")
    }

    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun selectingInTheDark() {
        start(dark = true)
        toList()
        // Anna's row is the first one, right where the bar comes in.
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(6)
        settle()
        hold("Anna Beispiel")
        settle()
        rule.onNodeWithText("Ben Beispiel").performClick()
        shot("select")
        val bar = rule.onNodeWithContentDescription("Select all").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(rule.onNodeWithText("Anna Beispiel").fetchSemanticsNode().boundsInRoot.top > bar)
    }

    @Config(sdk = [35], qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun shopsCanBeRenamed() {
        start()
        tap("Transactions")
        settle()
        hold("REWE")
        tap2("More")
        dialog({ rule.onNodeWithText("Rename").performClick() }) {
            shot("rename-shop")
            rule.onNode(hasSetTextAction()).performTextReplacement("Rewe am Eck")
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithText("Save").performClick()
        }
        settle()
        assertEquals(listOf("Rewe am Eck"), ledger.merchantNames.values.toList())
        hold("Rewe am Eck")
        tap2("More")
        rule.onNodeWithText("Open").performClick()
        settle()
        rule.onNodeWithText("REWE SAGT DANKE 4711").assertExists()
        shot("detail-renamed")
        rule.onAllNodesWithText("Rewe am Eck").onLast().performTouchInput { longClick() }
        settle()
        rule.onNodeWithText("In total").assertExists()
        rule.onNodeWithText("Open").assertDoesNotExist()
    }

    @Test fun holdingTilesAndCategories() {
        start { it.fixed("Hausverwaltung", "Netflix") }
        hold("Fixed")
        shot("hold-fixed")
        rule.onNodeWithText("Show all 2").performClick()
        settle()
        rule.onNodeWithText("Clear filters").performClick()
        settle()
        tap("Home")
        settle()
        hold("Income")
        shot("hold-income")
        closeSheet()
        hold("Left")
        rule.onNodeWithText("Left per day").assertExists()
        closeSheet()
        tap("Transactions")
        settle()
        tap("Insights")
        settle()
        hold("Eating out")
        shot("hold-category")
        rule.onNodeWithText("Edit this category").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Categories").assertExists()
    }

    @Test fun theSheetFollowsTheFinger() {
        start()
        // On Home the line can be behind the tabs, depending on the backup reminder.
        tap("Transactions")
        settle()
        hold("REWE")
        tap2("More")
        rule.onNodeWithText("In total").performTouchInput { swipeDown(startY = 0f, endY = 900f) }
        settle()
        rule.onNodeWithText("In total").assertDoesNotExist()
    }

    /** Without the app around it, whose own notice about the missing keystore would come in between. */
    @Test fun noticesSayHowMuchChanged() {
        rule.runOnUiThread { model }
        rule.waitUntil(20_000) { ShadowLooper.idleMainLooper(); model.state.value != Loaded.Loading }
        val said = mutableListOf<Notice>()
        rule.runOnUiThread { model.viewModelScope.launch { model.notices.collect { if (!it.text.startsWith("Couldn't save")) said += it } } }
        rule.runOnUiThread { model.replace(sample()) }
        val rewe = ledger.txs.first { it.name.startsWith("REWE") }
        fun count(c: Category) = Loaded.Ready::class.java.cast(model.state.value)!!.shown.overview.entries.count { it.title == "REWE" && it.category == c }
        fun last(): Notice { ShadowLooper.idleMainLooper(); return said.last() }

        rule.runOnUiThread { model.setCategory(rewe, Category.HEALTH, true) }
        assertEquals("All 5 from REWE are now Health", last().text)
        rule.runOnUiThread { model.onlyThis(last()) }
        assertEquals("Changed only for this one", last().text)
        assertEquals(1, count(Category.HEALTH))
        rule.runOnUiThread { model.undo(last()) }
        assertEquals("back to before the first change", 5, count(Category.SUPERMARKET))
        rule.runOnUiThread { model.setCategory(rewe, Category.HEALTH, false) }
        assertEquals("Now Health", last().text)
        rule.runOnUiThread { model.setCategory(rewe, Category.SHOPPING, true) }
        assertEquals("All 5 from REWE are now Shopping", last().text)
        val single = ledger.txs.first { it.name.startsWith("Zalando") }
        rule.runOnUiThread { model.setFixed(single, true, true) }
        assertEquals("Now a fixed cost, like new ones from Zalando", last().text)
        assertEquals(null, last().onlyThis)

        rule.setContent { LaicaiTheme { androidx.compose.foundation.layout.Column(Modifier.padding(vertical = 80.dp)) {
            for (n in said.filter { it.onlyThis != null }.take(1) + said.last() + Notice("Backup saved")) NoticeBar(object : SnackbarData {
                override val visuals = NoticeVisuals(n) {}
                override fun performAction() {}
                override fun dismiss() {}
            })
        } } }
        rule.waitForIdle()
        rule.onNodeWithText("Only this one").assertExists()
        shot("notices")
    }

    @Test fun swipingChangesTheMonth() {
        start()
        tap("Transactions")
        settle()
        val now = YearMonth.now()
        rule.onNodeWithText("Cinestar Berlin").performTouchInput { swipeRight() }
        settle()
        rule.onNodeWithText(now.minusMonths(1).label()).assertExists()
        rule.onNodeWithText("Cinestar Berlin").assertDoesNotExist()
        rule.onNodeWithText("REWE").performTouchInput { swipeLeft() }
        settle()
        rule.onNodeWithText(now.label()).assertExists()
        rule.onNodeWithText("Cinestar Berlin").performTouchInput { swipeLeft() }
        settle()
        rule.onNodeWithText(now.label()).assertExists()
        tap("Insights")
        settle()
        rule.onAllNodesWithText("Eating out").onFirst().performTouchInput { swipeRight() }
        settle()
        rule.onAllNodesWithText(now.minusMonths(1).label()).onFirst().assertExists()
    }

    @Test fun tappingTheOpenTabGoesToTheTop() {
        start()
        tap("Transactions")
        settle()
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(14)
        settle()
        rule.onNodeWithContentDescription("More filters").assertDoesNotExist()
        rule.onNodeWithText("Transactions").performClick()
        settle()
        rule.onNodeWithContentDescription("More filters").assertIsDisplayed()
    }

    @Test fun theBackupReminderCanBePutOff() {
        start()
        rule.onNodeWithText("Save a backup").assertIsDisplayed()
        shot("home-backup")
        tap("Remind me in a month")
        settle()
        rule.onNodeWithText("Save a backup").assertDoesNotExist()
        val month = AppModel.MONTH_MS
        assertTrue(AppModel.BackupState(savedAt = 0, quietUntil = 5).isDue(now = month + 1))
        assertTrue(!AppModel.BackupState(savedAt = month, quietUntil = 0).isDue(now = month * 2))
        assertTrue(AppModel.BackupState(savedAt = month, quietUntil = 0).isDue(now = month * 2 + 1))
    }

    @Test fun holdingInTheDark() {
        start(dark = true)
        tap("Transactions")
        settle()
        hold("REWE")
        shot("hold-row")
    }

    @Test fun darkMode() {
        start(dark = true) { it.fixed("Hausverwaltung", "Netflix") }
        shot("home")
        tap("Insights")
        shot("insights")
        tap("Transactions")
        shot("list")
        rule.onAllNodesWithText("Cinestar Berlin").onFirst().performClick()
        shot("detail")
        rule.runOnUiThread { model.replace(sample().copy(monthlyLimit = 20000)) }
        back()
        tap("Home")
        shot("over")
        rule.onAllNodes(hasText("Anna Beispiel") and hasClickAction()).onFirst().performClick()
        shot("suggestion")
    }

    /** Enough of everything for each card: a year of regular payments, a new price and a payback. */
    private fun manyMonths(l: Ledger): Ledger {
        val one = l.txs.first { it.amount < 0 }
        fun row(ago: Long, day: Int, amount: Long, name: String) = one.copy(id = "more-$ago-$day-$name", date = YearMonth.now().minusMonths(ago).atDay(day), amount = amount, name = name, purpose = "", externalId = null)
        val more = (0L..11L).flatMap { m ->
            listOf(row(m, 1, if (m < 2) -1599 else -1399, "Disney Plus"), row(m, 1, -2500 - m * 130, "Edeka Center"), row(m, 1, 80000, "Muster GmbH Gehalt"))
        } + (1L..11L).map { row(it, 28, -1099, "Spotify AB") }
        val with = l.copy(txs = l.txs + more, insightCards = CardKind.entries.map(InsightCard::of))
        val bill = with.txs.first { it.name == "Trattoria Roma" }
        return Merging.merge(with, with.txs.first { it.name == "Anna Beispiel" }.id, bill.id).fixed("Hausverwaltung")
    }

    private fun everyCard(dark: Boolean) {
        start(dark, ::manyMonths)
        tap("Insights")
        shot("cards-all")
        for (kind in CardKind.entries - CardKind.RING - CardKind.CATEGORY) rule.onNodeWithText(kind.title).assertExists()
        rule.onNodeWithText("2,00\u00a0€ more since", substring = true).assertExists()
        rule.onNodeWithText("on 1 shared bill, taken off your spending").assertExists()
    }

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun everyCardShows() = everyCard(false)

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun everyCardShowsInDark() = everyCard(true)

    @Config(qualifiers = "w360dp-h4900dp-xhdpi")
    @Test fun everyCardShowsOnASmallPhone() {
        start { l -> manyMonths(l).let { m -> m.copy(txs = m.txs.map { it.copy(amount = it.amount * 20) }, allocations = emptyList(), insightCards = m.insightCards!!.reversed()) } }
        tap("Insights")
        shot("cards-small")
    }

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun cardsWithoutAnyData() {
        start { Ledger(insightCards = CardKind.entries.map(InsightCard::of)) }
        tap("Insights")
        shot("cards-empty")
        rule.onNodeWithText("Set a monthly limit to see this.").assertExists()
    }

    /** Sheets never settle here, so time only moves on when told to. */
    private fun addCard(kind: CardKind) {
        rule.onNodeWithText("Add a card").performScrollTo()
        // Out from behind the tabs.
        rule.onRoot().performTouchInput { swipeUp(centerY, centerY - 300f) }
        settle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Add a card").performClick()
        fun wait() = repeat(20) { rule.mainClock.advanceTimeBy(48); ShadowLooper.idleMainLooper() }
        wait()
        shot("cards-add-$kind")
        rule.onNodeWithContentDescription("Add ${kind.title}").performClick()
        wait()
        rule.mainClock.autoAdvance = true
    }

    @Test fun cardsCanBeChosen() {
        start(change = ::manyMonths)
        rule.runOnUiThread { model.setCards(InsightCard.START) }
        tap("Insights")
        // Holding a card starts it, and the cards stay where and what they are.
        rule.onNodeWithText("On track").performScrollTo()
        rule.onNodeWithText("Average month").performTouchInput { longClick() }
        settle()
        shot("cards-choose")
        rule.onNodeWithContentDescription("Done").assertExists()
        rule.onNodeWithText("Reset").assertDoesNotExist()
        rule.onNodeWithContentDescription("Remove Left per day").performScrollTo().performClick()
        settle()
        assertEquals(InsightCard.START.filter { it.kind != CardKind.PER_DAY }, ledger.cards)
        // Their insides only show for now, but they still open and close.
        rule.onNodeWithText("Received").performScrollTo().performClick()
        settle()
        rule.onNodeWithContentDescription("Done").assertExists()
        rule.onNodeWithText("Net summary").performClick()
        settle()
        assertTrue(ledger.cards[1].collapsed)
        shot("cards-choose-collapsed")
        addCard(CardKind.SHOPS)
        settle()
        shot("cards-added")
        assertEquals(CardKind.SHOPS, ledger.cards.last().kind)
        rule.onNodeWithText("Reset").performScrollTo().performClick()
        settle()
        assertEquals(null, ledger.insightCards)
        rule.onNodeWithContentDescription("Done").performClick()
        settle()
        rule.onNodeWithContentDescription("Remove Net summary").assertDoesNotExist()
        rule.onNodeWithText("Average month").performScrollTo()
        rule.onNodeWithText("Received").performClick()
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
    }

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun insightsForAYearAndAllTime() = periods(false)

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun insightsForAYearAndAllTimeInDark() = periods(true)

    private fun periods(dark: Boolean) {
        start(dark) { l -> manyMonths(l).let { m -> m.copy(txs = m.txs + m.txs.filter { it.id.startsWith("more-") }.map { it.copy(id = "older-" + it.id, date = it.date.minusYears(1)) }) } }
        tap("Insights")
        val now = YearMonth.now()
        rule.onNodeWithText("Year").performClick()
        settle()
        shot("insights-year")
        rule.onNodeWithText("Left per day").assertDoesNotExist()
        rule.onNodeWithText("Only for a month: Left per day, On track, More or less than usual.").assertExists()
        rule.onNodeWithText("over ${now.monthValue - 1} full months").assertExists()
        tap("Previous year")
        settle()
        rule.onAllNodesWithText("${now.year - 1}").onFirst().assertExists()
        shot("insights-year-before")
        rule.onAllNodesWithText("All time").onFirst().performClick()
        settle()
        shot("insights-all")
        rule.onNodeWithText("Years").assertExists()
        rule.onNodeWithContentDescription("Previous year").assertDoesNotExist()
        // A bar leads into its year, and there one leads into its month.
        rule.onAllNodes(hasContentDescription("${now.year - 1}: ", substring = true)).onLast().performClick()
        settle()
        rule.onNodeWithText("Months").assertExists()
        rule.onNodeWithContentDescription("Next year").assertExists()
        // The whole year's transactions.
        rule.onAllNodesWithText("Received").onFirst().performClick()
        settle()
        shot("list-year")
        rule.onNodeWithText("Clear filters").assertExists()
        rule.onNodeWithContentDescription("Previous year").assertExists()
        rule.onNodeWithText(Money.format(Overview(ledger).summary(Period(now.minusYears(1), Span.YEAR)).received)).assertExists()
        rule.onNodeWithText("Clear filters").performClick()
        settle()
        rule.onNodeWithContentDescription("Previous month").assertExists()
    }

    @Config(qualifiers = "w411dp-h4900dp-xhdpi")
    @Test fun cardsCanBeCollapsed() {
        start(change = ::manyMonths)
        tap("Insights")
        settle()
        rule.onNodeWithText("Average month").performClick()
        settle()
        assertEquals(listOf(CardKind.AVERAGE), ledger.cards.filter { it.collapsed }.map { it.kind })
        rule.onNodeWithText("than usual by today", substring = true).assertDoesNotExist()
        shot("cards-one-collapsed")
        rule.onNodeWithText("Average month").performClick()
        settle()
        rule.onNodeWithText("than usual by today", substring = true).assertExists()
        // All of them, each still with its main number.
        tap("Collapse By category")
        for (c in CardKind.entries - CardKind.RING) rule.onAllNodesWithText(if (c == CardKind.CATEGORY) "Eating out" else c.title).onFirst().performClick()
        settle()
        assertTrue(ledger.cards.all { it.collapsed })
        shot("cards-all-collapsed")
        rule.onNodeWithText("By category").performClick()
        settle()
        block().assertExists()
    }

    @Test fun cardsCanBeDragged() {
        start()
        tap("Insights")
        tap("Edit cards")
        settle()
        fun first() = ledger.cards.take(3).map { it.kind }
        rule.onNodeWithText("Average month").performScrollTo()
        settle()
        shot("cards-editing")
        val title = rule.onNodeWithText("Net summary")
        rule.mainClock.autoAdvance = false
        val top = title.fetchSemanticsNode().boundsInRoot.top
        title.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        repeat(12) { if (it == 5) shot("cards-dragging-first"); title.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 24.dp.toPx())) }; rule.mainClock.advanceTimeBy(48) }
        shot("cards-dragging")
        assertTrue("$top ${title.fetchSemanticsNode().boundsInRoot.top}", title.fetchSemanticsNode().boundsInRoot.top > top + 200)
        title.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
        assertEquals(CardKind.RING, first()[0])
        assertTrue("${first()}", ledger.cards.indexOfFirst { it.kind == CardKind.NET } > 1)
        shot("cards-dragged")
        rule.onNodeWithContentDescription("Done").assertExists()
    }

    /** The hold that begins the editing goes right on to move the card. */
    @Test fun aCardCanBeMovedInOneGo() {
        start()
        tap("Insights")
        rule.onNodeWithText("Average month").performScrollTo()
        settle()
        val title = rule.onNodeWithText("Net summary")
        rule.mainClock.autoAdvance = false
        title.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        repeat(12) { title.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 24.dp.toPx())) }; rule.mainClock.advanceTimeBy(48) }
        title.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        settle()
        rule.onNodeWithContentDescription("Done").assertExists()
        assertTrue(ledger.cards.indexOfFirst { it.kind == CardKind.NET } > 1)
    }

    @Test fun cardsLeadToTheirTransactions() {
        start(change = ::manyMonths)
        tap("Insights")
        // Far enough that the line isn't behind the tabs.
        rule.onNodeWithText("Months").performScrollTo()
        rule.onNodeWithText("Expected around", substring = true).performClick()
        settle()
        shot("list-from-card")
        rule.onNodeWithText("Clear filters").assertExists()
        assertTrue(rule.onAllNodesWithText("Spotify", substring = true).fetchSemanticsNodes().size > 3)
        back()
        rule.onNodeWithText("Left per day").performScrollTo().assertExists()
    }

    @Test fun theNetIsIncomeMinusAllSpending() {
        start { it.fixed("Hausverwaltung") }
        val s = Overview(ledger).summary(YearMonth.now())
        assertTrue(s.fixed > 0)
        assertEquals(s.received - s.spent - s.fixed, s.net)
        tap("Insights")
        rule.onNodeWithText("Net summary").performScrollTo()
        rule.onNodeWithText(Money.format(s.net, sign = true)).assertExists()
        rule.onNodeWithText("More or less than usual").performScrollTo()
        shot("card-net")
        rule.onNodeWithText("Received").performClick()
        settle()
        rule.onNodeWithText("Clear filters").assertExists()
        shot("list-net")
        rule.onNodeWithText(Money.format(s.received)).assertExists()
    }

    /** The sheet's content without the sheet, which never settles here. */
    @Test fun cardsCanBeSet() {
        var card by mutableStateOf(InsightCard.of(CardKind.CATEGORY))
        rule.setContent { LaicaiTheme { Surface { CardChoices(card, { card = it }, {}, {}) } } }
        shot("card-category")
        rule.onNodeWithContentDescription("Groceries").performClick()
        rule.onNodeWithText("Supermarket").performClick()
        assertEquals(Category.SUPERMARKET, card.category)
        card = InsightCard.of(CardKind.AVERAGE)
        rule.waitForIdle()
        rule.onNodeWithText("12").performClick()
        assertEquals(12, card.months)
        card = InsightCard.of(CardKind.SHOPS)
        rule.waitForIdle()
        rule.onNodeWithText("Year").performClick()
        assertEquals(Span.YEAR, card.ownSpan)
        rule.onNodeWithText("Same").performClick()
        assertEquals(null, card.ownSpan)
    }
}
