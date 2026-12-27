package de.laicai.app

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.SizeF
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.laicai.app.data.LedgerStore
import de.laicai.app.widget.BarWidget
import de.laicai.app.widget.LeftWidget
import de.laicai.app.widget.OverviewWidget
import de.laicai.app.widget.RingWidget
import de.laicai.app.widget.SpentWidget
import de.laicai.core.Importer
import de.laicai.core.Ledger
import de.laicai.core.StatementParser
import java.io.File
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Puts every widget on a stand-in for the home screen. Replaces what is saved in the app. */
@RunWith(AndroidJUnit4::class)
class WidgetOnPhoneTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext

    private fun sample(): Ledger {
        val months = ChronoUnit.MONTHS.between(YearMonth.of(2026, 12), YearMonth.now())
        val read = listOf("dkb.csv", "paypal.csv").fold(Ledger()) { l, f ->
            Importer.import(l, StatementParser.parse(test.context.assets.open(f).use { it.readBytes() })).ledger
        }
        return read.copy(txs = read.txs.map { it.copy(date = it.date.plusMonths(months)) }, monthlyLimit = 200000)
    }

    @Test fun showSavedNumbers() {
        LedgerStore(context).save(sample())
        test.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 1)
        host.deleteHost()
        host.startListening()
        val places = listOf(
            LeftWidget::class.java to SizeF(160f, 80f), SpentWidget::class.java to SizeF(320f, 160f), RingWidget::class.java to SizeF(160f, 160f),
            BarWidget::class.java to SizeF(320f, 80f), OverviewWidget::class.java to SizeF(320f, 250f),
        )
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(188, 204, 226)) }
        val density = context.resources.displayMetrics.density
        val views = places.map { (provider, size) ->
            val id = host.allocateAppWidgetId()
            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, provider)))
            lateinit var view: View
            test.runOnMainSync {
                view = host.createView(context, id, manager.getAppWidgetInfo(id)).apply { setPadding(0, 0, 0, 0); updateAppWidgetSize(android.os.Bundle(), listOf(size)) }
                column.addView(view, LinearLayout.LayoutParams((size.width * density).toInt(), (size.height * density).toInt()).apply { bottomMargin = 20 })
            }
            view
        }

        fun picture(view: View) = view.findViewById<ImageView>(android.R.id.background)
        val end = System.currentTimeMillis() + 480_000
        while (System.currentTimeMillis() < end && views.any { picture(it)?.contentDescription?.contains("€") != true }) Thread.sleep(500)
        for (view in views) assertTrue("${picture(view)?.contentDescription}", picture(view)?.contentDescription?.contains("€") == true && picture(view).drawable != null)
        Thread.sleep(2000)
        test.runOnMainSync {
            column.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            column.layout(0, 0, column.measuredWidth, column.measuredHeight)
            val bitmap = Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
            column.draw(Canvas(bitmap))
            File(context.filesDir, "widgets.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
        host.deleteHost()
        test.uiAutomation.dropShellPermissionIdentity()
    }
}
