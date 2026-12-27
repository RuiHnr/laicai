package de.laicai.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.laicai.app.data.LedgerStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Walks through the app on a device without a screen lock, with made-up bank files. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val model get() = ViewModelProvider(rule.activity)[AppModel::class.java]
    private val ledger get() = (model.state.value as Loaded.Ready).shown.ledger

    private fun file(name: String): Uri {
        val out = File(context.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> out.outputStream().use { i.copyTo(it) } }
        return Uri.fromFile(out)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(500)
        val dir = File(context.filesDir, "shots").apply { mkdirs() }
        // Drawn in software, because the small test images of Android can't take real screenshots.
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun idle(timeout: Long = 240_000, until: () -> Boolean) = rule.waitUntil(timeout) { until() }

    @Test fun wholeWalk() {
        idle { model.state.value is Loaded.Ready }
        rule.runOnUiThread { model.replace(de.laicai.core.Ledger()) }
        rule.onNodeWithText("Start with your bank's file").assertExists()
        shot("1-empty")

        rule.runOnUiThread { model.importFiles(listOf(file("dkb.csv"), file("paypal.csv"))) }
        idle { !model.busy.value && ledger.txs.isNotEmpty() }
        assertEquals(1, ledger.pairs.size)
        rule.runOnUiThread { model.setLimit(60000) }
        shot("2-home")

        rule.onAllNodesWithContentDescription("into Trattoria Roma", substring = true).onFirst().performClick()
        idle { ledger.allocations.isNotEmpty() }
        shot("3-merged")

        rule.onNodeWithContentDescription("Transactions").performClick()
        shot("4-list")
        rule.onAllNodesWithText("Trattoria Roma").onFirst().performClick()
        shot("5-bill")
        rule.onNodeWithText("Merge more").performClick()
        shot("6-pick")
        rule.onAllNodesWithText("Anna Beispiel").onFirst().performClick()
        rule.onNodeWithText("Merge 1 selected").performClick()
        rule.onNodeWithText("20,00").performTextReplacement("15,50")
        shot("7-amount")
        rule.onNodeWithText("Merge").performClick()
        idle { ledger.allocations.size == 2 }
        assertEquals(3550L, ledger.allocations.sumOf { it.amount })
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithText("Search all months").performTextInput("hausverw")
        rule.onAllNodesWithText("Hausverwaltung Nord").onFirst().performClick()
        rule.onNodeWithText("Fixed cost").performScrollTo().performClick()
        idle { ledger.merchantFixed.values.contains(true) }
        shot("8-fixed")
        rule.onNodeWithText("Merge").performScrollTo().performClick()
        rule.onNodeWithText("Search").performTextInput("netflix")
        rule.onAllNodesWithText("Netflix").onFirst().performClick()
        rule.onNodeWithText("Merge 1 selected").performClick()
        rule.onNodeWithText("Merge").performClick()
        idle { ledger.groups.isNotEmpty() }
        shot("8b-group")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        rule.onNodeWithContentDescription("Insights").performClick()
        shot("9-insights")
        rule.onNodeWithContentDescription("Settings").performClick()
        shot("a-settings")

        // Backup, then wipe, then restore.
        val before = ledger
        val backup = Uri.fromFile(File(context.cacheDir, "test.laicai"))
        rule.runOnUiThread { model.exportBackup(backup, "richtig-geheim") }
        idle { !model.busy.value }
        rule.runOnUiThread { model.replace(de.laicai.core.Ledger()); model.restoreBackup(backup, "falsch") }
        idle { !model.busy.value }
        assertTrue(ledger.txs.isEmpty())
        rule.runOnUiThread { model.restoreBackup(backup, "richtig-geheim") }
        idle { !model.busy.value }
        assertEquals(before, ledger)

        // What is on disk is encrypted and complete.
        idle { LedgerStore(context).load() == before }
        val raw = File(context.noBackupFilesDir, "ledger.bin").readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("Trattoria"))
    }
}
