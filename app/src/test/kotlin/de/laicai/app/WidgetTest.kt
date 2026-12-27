package de.laicai.app

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import de.laicai.app.widget.BarWidget
import de.laicai.app.widget.LeftWidget
import de.laicai.app.widget.OverviewWidget
import de.laicai.app.widget.RingWidget
import de.laicai.app.widget.SpentWidget
import de.laicai.app.widget.WidgetArt
import de.laicai.app.widget.WidgetData
import de.laicai.app.widget.WidgetKind
import de.laicai.app.widget.Widgets
import de.laicai.core.Importer
import de.laicai.core.Ledger
import de.laicai.core.Money
import de.laicai.core.Overview
import de.laicai.core.StatementParser
import java.io.File
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home screen widgets, with made-up bank files moved to the current month. Pictures land in app/build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class WidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun sample(limit: Long? = 60000): Ledger {
        val months = ChronoUnit.MONTHS.between(YearMonth.of(2026, 12), YearMonth.now())
        val read = listOf("dkb.csv", "paypal.csv").fold(Ledger()) { l, f ->
            Importer.import(l, StatementParser.parse(javaClass.getResourceAsStream("/$f")!!.readBytes())).ledger
        }
        val txs = read.txs.map { it.copy(date = it.date.plusMonths(months)) }
        return read.copy(
            txs = txs, monthlyLimit = limit,
            txFixed = txs.filter { t -> listOf("Hausverwaltung", "Netflix").any { it in t.name || it in t.purpose } }.associate { it.id to true },
        )
    }

    private fun data(limit: Long? = 60000) = sample(limit).let { WidgetData(it, Overview(it).summary(YearMonth.now())) }

    /** The same spending, only larger. */
    private fun WidgetData.times(n: Long) = WidgetData(ledger, month.copy(
        spent = month.spent * n, received = month.received * n, fixed = month.fixed * n, spentByCategory = month.spentByCategory.map { (c, cents) -> c to cents * n },
    ))

    private fun save(name: String, bitmap: Bitmap) =
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }

    private val sizes = listOf(
        WidgetKind.LEFT to SizeF(172f, 86f), WidgetKind.LEFT to SizeF(172f, 184f), WidgetKind.LEFT to SizeF(110f, 50f),
        WidgetKind.RING to SizeF(172f, 184f), WidgetKind.RING to SizeF(110f, 110f), WidgetKind.RING to SizeF(356f, 184f),
        WidgetKind.SPENT to SizeF(356f, 184f), WidgetKind.SPENT to SizeF(180f, 100f),
        WidgetKind.BAR to SizeF(356f, 86f), WidgetKind.BAR to SizeF(260f, 50f), WidgetKind.BAR to SizeF(180f, 60f),
        WidgetKind.OVERVIEW to SizeF(356f, 282f), WidgetKind.OVERVIEW to SizeF(220f, 170f),
    )

    private fun sheet(name: String, data: WidgetData?, dark: Boolean) {
        val art = WidgetArt(context, dark, 2f)
        val bitmap = Bitmap.createBitmap(1500, 2350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(if (dark) Color.rgb(60, 72, 96) else Color.rgb(188, 204, 226)) }
        var x = 24f
        var y = 24f
        var tallest = 0f
        for ((kind, size) in sizes) {
            if (x + size.width * 2 > 1480) { x = 24f; y += tallest + 24; tallest = 0f }
            canvas.drawBitmap(art.draw(kind, data, size.width, size.height, 24f), x, y, null)
            x += size.width * 2 + 24
            tallest = maxOf(tallest, size.height * 2)
        }
        save(name, bitmap)
    }

    @Test fun drawsEverySize() {
        val data = data()
        sheet("widgets", data, false)
        sheet("widgets-dark", data, true)
        sheet("widgets-over", data(60000).times(4), false)
        sheet("widgets-over-dark", data(60000).times(4), true)
        sheet("widgets-no-limit", data(null), false)
        sheet("widgets-unread", null, false)
        sheet("widgets-empty", WidgetData(Ledger(), Overview(Ledger()).summary(YearMonth.now())), false)
    }

    /** For the list where Android offers the widgets. Copy them to res/drawable-nodpi after changing a widget's look. */
    @Test fun drawsPreviews() {
        val art = WidgetArt(context, false, 2f)
        val data = data()
        for ((kind, size) in listOf(
            WidgetKind.LEFT to SizeF(172f, 86f), WidgetKind.SPENT to SizeF(356f, 184f), WidgetKind.RING to SizeF(184f, 184f),
            WidgetKind.BAR to SizeF(356f, 86f), WidgetKind.OVERVIEW to SizeF(356f, 282f),
        )) save("widget_${kind.name.lowercase()}_preview", art.draw(kind, data, size.width, size.height, 24f))
    }

    @Test fun showsTheSameNumbersAsTheApp() {
        val data = data()
        val spoken = data.spoken(WidgetKind.OVERVIEW)
        assertTrue(spoken, Money.format(data.month.spent) in spoken && Money.format(60000 - data.month.spent) in spoken && Money.format(data.month.fixed) in spoken)
        assertTrue("Over the limit" in data(100).spoken(WidgetKind.LEFT))
        assertTrue(data(100).reached && data(data.month.spent).reached)
        assertFalse(data.reached || data(null).reached || data(data.month.spent + 1).reached)
        assertEquals("Set a monthly limit in Laicai", data(null).spoken(WidgetKind.LEFT))
    }

    private fun shown(kind: WidgetKind, data: WidgetData?): ImageView {
        val parent = FrameLayout(context)
        return Widgets.views(context, kind, data, listOf(SizeF(172f, 86f))).apply(context, parent) as ImageView
    }

    private fun opensTheApp(view: ImageView) {
        assertNotNull(view.drawable)
        view.performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(context as android.app.Application).nextStartedActivity.component?.className)
    }

    @Test fun showsAPictureThatOpensTheApp() {
        for (kind in WidgetKind.entries) opensTheApp(shown(kind, data()))
        assertEquals("Open Laicai", shown(WidgetKind.LEFT, null).contentDescription)
    }

    @Test @Config(sdk = [28]) fun worksOnOlderPhones() = opensTheApp(shown(WidgetKind.SPENT, data()))

    @Test fun hugeWidgetsStayWithinAndroidsLimit() {
        val view = Widgets.views(context, WidgetKind.OVERVIEW, data(), listOf(SizeF(800f, 800f), SizeF(400f, 880f))).apply(context, FrameLayout(context)) as ImageView
        val screen = context.resources.displayMetrics
        assertTrue(view.drawable.intrinsicWidth.toLong() * view.drawable.intrinsicHeight <= screen.widthPixels.toLong() * screen.heightPixels / 2)
    }

    /** The phone's keystore is missing here, so the widgets have nothing to show and offer to open the app. */
    @Test fun updatesTheOnesOnTheHomeScreenAndWakesUpNextMonth() {
        Widgets.refresh(context)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertTrue(alarms.scheduledAlarms.isEmpty())

        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val ids = listOf(LeftWidget::class.java, SpentWidget::class.java, RingWidget::class.java, BarWidget::class.java, OverviewWidget::class.java)
            .map { manager.createWidget(it, R.layout.widget) }
        Widgets.refresh(context)
        for (id in ids) assertEquals("Open Laicai", manager.getViewFor(id).findViewById<View>(android.R.id.background).contentDescription)
        val next = YearMonth.now().plusMonths(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(listOf(next), alarms.scheduledAlarms.map { it.triggerAtMs })
    }

    @Test fun areOfferedButNotForTheLockScreen() {
        val receivers = context.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName), android.content.pm.PackageManager.GET_META_DATA)
        assertEquals(5, receivers.size)
        for (r in receivers) {
            val xml = r.activityInfo.loadXmlMetaData(context.packageManager, AppWidgetManager.META_DATA_APPWIDGET_PROVIDER)
            while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) continue
            val category = xml.getAttributeIntValue("http://schemas.android.com/apk/res/android", "widgetCategory", 0)
            assertEquals(1 or 8, category)
            assertFalse(r.activityInfo.exported)
        }
    }
}
