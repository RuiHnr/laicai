package de.laicai.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import de.laicai.app.MainActivity
import de.laicai.app.R
import de.laicai.app.data.LedgerStore
import de.laicai.core.Overview
import java.time.YearMonth
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.sqrt

class LeftWidget : BudgetWidget()
class SpentWidget : BudgetWidget()
class RingWidget : BudgetWidget()
class BarWidget : BudgetWidget()
class OverviewWidget : BudgetWidget()

/** Android calls these when a widget is added or resized, once a day, and after a restart or an update of the app. */
abstract class BudgetWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Widgets.NEW_MONTH) draw(context) else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, ids.toSet())
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context, setOf(id))

    private fun draw(context: Context, only: Set<Int>? = null) {
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        thread {
            try {
                runCatching { Widgets.refresh(context.applicationContext, only) }
            } finally {
                pending?.finish()
            }
        }
    }
}

object Widgets {
    internal const val NEW_MONTH = "de.laicai.app.NEW_MONTH"

    private class Type(val kind: WidgetKind, val provider: Class<out BudgetWidget>, val usual: SizeF)

    /** With the size to use when the home screen doesn't tell the real one. */
    private val types = listOf(
        Type(WidgetKind.LEFT, LeftWidget::class.java, SizeF(160f, 76f)),
        Type(WidgetKind.SPENT, SpentWidget::class.java, SizeF(340f, 160f)),
        Type(WidgetKind.RING, RingWidget::class.java, SizeF(160f, 160f)),
        Type(WidgetKind.BAR, BarWidget::class.java, SizeF(340f, 76f)),
        Type(WidgetKind.OVERVIEW, OverviewWidget::class.java, SizeF(340f, 250f)),
    )

    /**
     * Draws the widgets on the home screen again, or [only] some of them. Not on the main thread.
     * One at a time and always from the saved file, so the last one to finish shows the newest numbers.
     */
    @Synchronized
    fun refresh(context: Context, only: Set<Int>? = null) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val placed = types.flatMap { type -> manager.getAppWidgetIds(ComponentName(context, type.provider)).map { it to type } }
        if (placed.isEmpty()) return
        val data = runCatching { LedgerStore(context).load() }.getOrNull()?.let { WidgetData(it, Overview(it).summary(YearMonth.now())) }
        for ((id, type) in placed) if (only == null || id in only) {
            manager.updateAppWidget(id, views(context, type.kind, data, sizes(manager.getAppWidgetOptions(id), type.usual)))
        }
        wakeNextMonth(context, placed.first().second.provider)
    }

    /** The sizes this widget can have, such as upright and sideways. */
    private fun sizes(options: Bundle, usual: SizeF): List<SizeF> {
        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val exact = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }
            if (exact.isNotEmpty()) return exact.distinct()
        }
        fun size(width: String, height: String) = SizeF(options.getInt(width).toFloat(), options.getInt(height).toFloat()).takeIf { it.width > 0 && it.height > 0 }
        val upright = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: return listOf(usual)
        return listOfNotNull(upright, size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)).distinct()
    }

    internal fun views(context: Context, kind: WidgetKind, data: WidgetData?, sizes: List<SizeF>): RemoteViews {
        val screen = context.resources.displayMetrics
        val themes = if (Build.VERSION.SDK_INT >= 31) 2 else 1
        // Android refuses widgets whose pictures take more than one and a half screens.
        val wanted = sizes.sumOf { it.width.toDouble() * it.height } * screen.density * screen.density * themes
        val density = screen.density * minOf(1.0, sqrt(screen.widthPixels.toDouble() * screen.heightPixels / wanted)).toFloat()
        val corner = if (Build.VERSION.SDK_INT >= 31) context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) / screen.density else 22f
        fun view(size: SizeF) = RemoteViews(context.packageName, R.layout.widget).apply {
            fun picture(dark: Boolean) = WidgetArt(context, dark, density).draw(kind, data, size.width, size.height, corner)
            if (Build.VERSION.SDK_INT >= 31) {
                setIcon(android.R.id.background, "setImageIcon", Icon.createWithBitmap(picture(false)), Icon.createWithBitmap(picture(true)))
            } else {
                val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                setImageViewBitmap(android.R.id.background, picture(night))
            }
            setContentDescription(android.R.id.background, data?.spoken(kind) ?: "Open Laicai")
            setOnClickPendingIntent(android.R.id.background, openApp(context))
        }
        return when {
            sizes.size == 1 -> view(sizes[0])
            Build.VERSION.SDK_INT >= 31 -> RemoteViews(sizes.take(16).associateWith(::view))
            else -> RemoteViews(view(sizes[1]), view(sizes[0]))
        }
    }

    /** Like tapping the app's icon, so the app stays locked until you unlock it. */
    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The numbers start again on the 1st, even if the app isn't opened. */
    private fun wakeNextMonth(context: Context, provider: Class<out BudgetWidget>) {
        val start = YearMonth.now().plusMonths(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val wake = PendingIntent.getBroadcast(context, 0, Intent(NEW_MONTH).setClass(context, provider), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, start, wake)
    }
}
