package de.laicai.app.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import de.laicai.app.ui.AppIcons
import de.laicai.app.ui.Slice
import de.laicai.app.ui.drawBand
import de.laicai.app.ui.flap
import de.laicai.app.ui.label
import de.laicai.app.ui.monthWaves
import de.laicai.app.ui.laicaiColors
import de.laicai.app.ui.laicaiScheme
import de.laicai.app.ui.outfit
import de.laicai.core.Ledger
import de.laicai.core.Money
import de.laicai.core.MonthSummary
import de.laicai.core.nameOf
import de.laicai.core.styleOf
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

enum class WidgetKind { LEFT, SPENT, RING, BAR, OVERVIEW }

/** What the widgets show: one month of a ledger. */
class WidgetData(val ledger: Ledger, val month: MonthSummary) {
    val limit: Long? get() = month.limit?.takeIf { it > 0 }
    val left: Long? get() = limit?.minus(month.spent)
    val reached: Boolean get() = month.limitReached

    /** Read aloud in place of the picture. */
    fun spoken(kind: WidgetKind): String {
        val spent = "Spent in ${month.month.label()}: ${Money.format(month.spent)}" + limit?.let { " of ${Money.format(it)}" }.orEmpty()
        val rest = left?.let { if (it < 0) "Over the limit: ${Money.format(-it)}" else "Left to spend: ${Money.format(it)}" }
        return when (kind) {
            WidgetKind.LEFT -> rest ?: "Set a monthly limit in Laicai"
            WidgetKind.SPENT, WidgetKind.RING -> spent
            WidgetKind.BAR -> listOfNotNull(rest, spent).joinToString(". ")
            WidgetKind.OVERVIEW -> listOfNotNull(spent, rest, "Fixed costs: ${Money.format(month.fixed)}", "Income: ${Money.format(month.received)}").joinToString(". ")
        }
    }
}

/** Part of capital letters and digits in the size of the font. */
private const val CAP = 0.7f

/** Draws the widgets as pictures, with the app's own font, colors and shapes. */
class WidgetArt(context: Context, dark: Boolean, private val density: Float) {
    private val colors = laicaiColors(dark)
    private val scheme = laicaiScheme(dark)
    // Widgets have a fixed size, so their text follows that and not the phone's font size.
    private val measurer = TextMeasurer(createFontFamilyResolver(context), Density(density), LayoutDirection.Ltr, 0)

    /** [width], [height] and [corner] are in dp. Without [data] there is nothing to show yet, or it can't be read. */
    fun draw(kind: WidgetKind, data: WidgetData?, width: Float, height: Float, corner: Float): Bitmap {
        val size = Size((width * density).coerceAtLeast(1f), (height * density).coerceAtLeast(1f))
        val bitmap = Bitmap.createBitmap(size.width.toInt(), size.height.toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), size) {
            val all = Rect(Offset.Zero, size)
            val round = corner.dp.toPx()
            if (data == null) empty(all, round)
            else when (kind) {
                WidgetKind.LEFT -> left(data, all, round, roomy = true)
                WidgetKind.SPENT -> spent(data, all, round)
                WidgetKind.RING -> ring(data, all, round)
                WidgetKind.BAR -> slim(data, all, round)
                WidgetKind.OVERVIEW -> overview(data, all, round)
            }
        }
        return bitmap
    }

    private fun DrawScope.empty(r: Rect, round: Float) {
        block(r, round, colors.block)
        val line = fit("Open Laicai", 18f, r.width - 24.dp.toPx(), 600)
        val icon = 26.dp.toPx()
        val top = r.center.y - (icon + 10.dp.toPx() + line.cap) / 2
        if (r.height >= 70.dp.toPx()) {
            glyph("coins", Offset(r.center.x - icon / 2, top), icon, Color.White)
            text(line, r.center.x - line.size.width / 2f, top + icon + 10.dp.toPx() + line.cap, Color.White)
        } else text(line, r.center.x - line.size.width / 2f, r.center.y + line.cap / 2, Color.White)
    }

    /** The green tile, red once the limit is reached. */
    private fun DrawScope.left(data: WidgetData, r: Rect, round: Float, roomy: Boolean) {
        val left = data.left
        val value = if (left == null) "Set" else Money.format(kotlin.math.abs(left))
        val name = if (left == null) "Limit" else if (left < 0) "Over" else "Left"
        val below = data.limit?.takeIf { roomy && r.height >= 116.dp.toPx() }?.let { "of ${whole(it)}" }
        tile(r, round, if (data.reached) colors.bad else colors.good, Color.White, if (left == null) "lantern" else "coins", name, value, if (left == null) 34f else 56f, 700, below)
    }

    private fun DrawScope.tile(r: Rect, round: Float, color: Color, ink: Color, icon: String, name: String, value: String, largest: Float, weight: Int, below: String? = null) {
        block(r, round, color)
        val pad = min(r.height * 0.16f, r.width * 0.13f).coerceIn(10.dp.toPx(), 18.dp.toPx())
        val inner = r.width - pad * 2
        val label = fit(name, if (r.height < 84.dp.toPx()) 14f else 16f, inner - 24.dp.toPx(), 500)
        val glyph = label.cap * 1.9f
        val middle = r.top + pad + label.cap / 2
        glyph(icon, Offset(r.left + pad - 2.dp.toPx(), middle - glyph / 2), glyph, ink)
        text(label, r.left + pad + glyph + 3.dp.toPx(), middle + label.cap / 2, ink)

        var bottom = r.bottom - pad
        if (below != null) {
            val line = fit(below, 16f, inner, 500)
            text(line, r.left + pad, bottom, ink)
            bottom -= line.cap + 14.dp.toPx()
        }
        val room = bottom - (middle + label.cap / 2) - 8.dp.toPx()
        val number = fit(value, min(largest, room / CAP / density), inner, weight)
        // The flap hangs between the name and the number, if there is room for it.
        val edge = middle + label.cap
        val tip = min(edge + 16.dp.toPx(), bottom - number.cap - 8.dp.toPx())
        if (color != scheme.surfaceVariant && icon == "coins" && tip - edge >= 5.dp.toPx()) flap(r.left, r.right, edge, tip, color)
        text(number, r.left + pad, bottom, ink)
    }

    /** The app's black block: month, number and the bar split by category. */
    private fun DrawScope.spent(data: WidgetData, r: Rect, round: Float) {
        back(data, r, round)
        val pad = (r.height * 0.14f).coerceIn(12.dp.toPx(), 22.dp.toPx())
        val inner = r.width - pad * 2
        val month = fit(data.month.month.label(), 17f, inner, 600)
        val top = r.top + pad + month.cap
        text(month, r.left + pad, top, colors.blockMuted)
        data.limit?.let { limit ->
            val of = fit("of ${whole(limit)}", 17f, inner, 500)
            if (month.size.width + of.size.width + 12.dp.toPx() <= inner) text(of, r.right - pad - of.size.width, top, colors.blockMuted)
        }
        val bar = (r.height * 0.11f).coerceIn(10.dp.toPx(), 18.dp.toPx())
        band(data, Offset(r.center.x, r.bottom - pad - bar / 2), inner - bar, bar, 0f)
        val room = r.bottom - pad - bar - top
        val number = fit(Money.format(data.month.spent), min(64f, room * 0.62f / CAP / density), inner, 700)
        text(number, r.left + pad, top + (room + number.cap) / 2, Color.White)
    }

    /** The number in whole euros, so it stays large. When the widget is wide, the largest categories stand beside the ring. */
    private fun DrawScope.ring(data: WidgetData, r: Rect, round: Float) {
        back(data, r, round)
        val edge = 12.dp.toPx()
        val ring = min(r.width, r.height) - edge * 2
        val beside = r.width - ring - edge * 4
        val wide = beside >= 100.dp.toPx() && data.month.spentByCategory.isNotEmpty()
        val center = Offset(if (wide) r.left + edge + ring / 2 else r.center.x, r.center.y)
        val thick = (ring * 0.13f).coerceIn(10.dp.toPx(), 30.dp.toPx())
        band(data, Offset(center.x, center.y + ring / 2 - thick / 2), ring - thick, thick, 1f)

        val hole = ring - thick * 2 - 14.dp.toPx()
        val sample = fit(whole(data.month.spent), 100f, Float.MAX_VALUE, 700)
        val number = fit(whole(data.month.spent), min(64f, 100f * hole / hypot(sample.size.width.toFloat(), sample.cap * 2.2f)), hole, 700)
        text(number, center.x - number.size.width / 2f, center.y + number.cap / 2, Color.White)
        val small = (ring * 0.09f / density).coerceIn(11f, 18f)
        val gap = number.cap / 2 + small * density * 0.65f
        val above = fit("Spent", small, hole * 0.72f, 500)
        text(above, center.x - above.size.width / 2f, center.y - gap, colors.blockMuted)
        data.limit?.let { limit ->
            val of = fit("of ${whole(limit)}", small, hole * 0.72f, 500)
            text(of, center.x - of.size.width / 2f, center.y + gap + of.cap, colors.blockMuted)
        }
        if (wide) legend(data, Rect(center.x + ring / 2 + edge * 2, r.top + edge, r.right - edge, r.bottom - edge))
    }

    private fun DrawScope.legend(data: WidgetData, r: Rect) {
        val row = 30.dp.toPx()
        val shown = data.month.spentByCategory.take((r.height / row).toInt().coerceIn(1, 7))
        var middle = r.center.y - row * (shown.size - 1) / 2
        for ((category, cents) in shown) {
            val style = data.ledger.styleOf(category)
            glyph(style.icon, Offset(r.left, middle - 10.dp.toPx()), 20.dp.toPx(), colors.palette[style.color])
            val amount = fit(whole(cents), 16f, r.width / 2, 600)
            text(amount, r.right - amount.size.width, middle + amount.cap / 2, Color.White)
            val from = r.left + 28.dp.toPx()
            val room = r.right - amount.size.width - 8.dp.toPx() - from
            if (room >= 40.dp.toPx()) text(cut(data.ledger.nameOf(category), room), from, middle + amount.cap / 2, colors.blockMuted)
            middle += row
        }
    }

    /** What is left and what is spent in one row, over the bar. */
    private fun DrawScope.slim(data: WidgetData, r: Rect, round: Float) {
        back(data, r, round)
        val across = 18.dp.toPx()
        val inner = r.width - across * 2
        val bar = (r.height * 0.14f).coerceIn(7.dp.toPx(), 16.dp.toPx())
        val largest = ((r.height - bar) * 0.42f / density).coerceIn(14f, 34f)
        val left = data.left
        val first = if (left == null) "Spent" else if (left < 0) "Over" else "Left"
        val amount = if (left == null) data.month.spent else kotlin.math.abs(left)
        val ink = if (left == null || data.reached) Color.White else laicaiColors(true).goodText
        fun row(size: Float) = listOfNotNull(
            line(first, size * 0.68f, 500) to colors.blockMuted, line(Money.format(amount), size, 700) to ink,
            (line("Spent", size * 0.68f, 500) to colors.blockMuted).takeIf { left != null }, (line(Money.format(data.month.spent), size, 700) to Color.White).takeIf { left != null },
        )
        val gap = 6.dp.toPx()
        val wanted = row(largest).let { parts -> parts.sumOf { it.first.size.width } + gap * 2 + 16.dp.toPx() }
        val parts = row(largest * min(1f, inner / wanted))
        val cap = parts[1].first.cap
        val space = (r.height * 0.14f).coerceIn(7.dp.toPx(), 16.dp.toPx())
        val base = r.center.y - (cap + space + bar) / 2 + cap
        text(parts[0].first, r.left + across, base, parts[0].second)
        text(parts[1].first, r.left + across + parts[0].first.size.width + gap, base, parts[1].second)
        if (parts.size == 4) {
            val at = r.right - across - parts[3].first.size.width
            text(parts[3].first, at, base, parts[3].second)
            text(parts[2].first, at - gap - parts[2].first.size.width, base, parts[2].second)
        }
        band(data, Offset(r.center.x, base + space + bar / 2), inner - bar, bar, 0f)
    }

    /** The top of the app's first screen. */
    private fun DrawScope.overview(data: WidgetData, r: Rect, round: Float) {
        val gap = 8.dp.toPx()
        val split = r.top + (r.height - gap) * 0.6f
        spent(data, Rect(r.left, r.top, r.right, split), round)
        val small = min(round, 22.dp.toPx())
        val part = (r.width - gap * 2) / 3.3f
        val top = split + gap
        left(data, Rect(r.left, top, r.left + part * 1.3f, r.bottom), small, roomy = false)
        val fixed = r.left + part * 1.3f + gap
        tile(Rect(fixed, top, fixed + part, r.bottom), small, scheme.surfaceVariant, scheme.onSurface, "lock", "Fixed", Money.format(data.month.fixed), 24f, 600)
        tile(Rect(fixed + part + gap, top, r.right, r.bottom), small, scheme.surfaceVariant, scheme.onSurface, "coins", "Income", Money.format(data.month.received), 24f, 600)
    }

    /** The black block with its waves, like in the app, but quieter, because here text stands on the right as well. */
    private fun DrawScope.back(data: WidgetData, r: Rect, round: Float) {
        block(r, round, colors.block)
        val used = data.limit?.let { data.month.spent.toFloat() / it } ?: 0f
        clipPath(Path().apply { addRoundRect(RoundRect(r, CornerRadius(round))) }) {
            inset(r.left, r.top, size.width - r.right, size.height - r.bottom) { monthWaves(colors.block, used, r = (size.height * 0.1f).coerceIn(9.dp.toPx(), 18.dp.toPx()), most = 0.42f) }
        }
    }

    private fun DrawScope.block(r: Rect, round: Float, color: Color) = drawRoundRect(color, r.topLeft, r.size, CornerRadius(round))

    private fun DrawScope.band(data: WidgetData, bottom: Offset, width: Float, thickness: Float, bend: Float) {
        val total = maxOf(data.month.spent, data.limit ?: 0, 1).toFloat()
        val slices = data.month.spentByCategory.map { (category, cents) -> Slice(colors.palette[data.ledger.styleOf(category).color], cents / total) }
        drawBand(emptyList(), colors.block, bottom, width, thickness + 3.dp.toPx(), bend, 0f, 0f, 0f)
        drawBand(slices, colors.blockTrack, bottom, width, thickness, bend, gap = 2.dp.toPx(), iconSize = 0f, iconAlpha = 0f)
    }

    private fun DrawScope.glyph(name: String, at: Offset, size: Float, color: Color) = withTransform({ translate(at.x, at.y); scale(size / 24f, size / 24f, Offset.Zero) }) {
        for ((lines, ink) in AppIcons.parts(name, color)) for (d in lines) drawPath(PathParser().parsePathString(d).toPath(), ink, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private val TextLayoutResult.cap: Float get() = layoutInput.style.fontSize.value * density * CAP

    private fun style(size: Float, weight: Int) = TextStyle(fontFamily = outfit, fontSize = TextUnit(size.coerceAtLeast(1f), TextUnitType.Sp), fontWeight = FontWeight(weight))
    private fun line(text: String, size: Float, weight: Int) = measurer.measure(text, style(size, weight), softWrap = false, maxLines = 1)

    /** One line, smaller than [size] if it wouldn't fit into [room] otherwise. */
    private fun fit(text: String, size: Float, room: Float, weight: Int): TextLayoutResult {
        val full = line(text, size, weight)
        return if (full.size.width <= room) full else line(text, size * room.coerceAtLeast(1f) / full.size.width * 0.99f, weight)
    }

    /** One line that gets a little smaller first, and ends in dots if it is still too long. */
    private fun cut(text: String, room: Float): TextLayoutResult {
        val size = fit(text, 16f, room, 500).layoutInput.style.fontSize.value.coerceAtLeast(13f)
        var shown = text
        while (true) {
            val result = line(if (shown == text) text else shown.trimEnd() + "…", size, 500)
            if (result.size.width <= room || shown.length <= 1) return result
            shown = shown.dropLast(1)
        }
    }

    private fun DrawScope.text(line: TextLayoutResult, x: Float, baseline: Float, color: Color) = drawText(line, color, Offset(x, baseline - line.firstBaseline))

    /** Whole euros. Rounded up, so it never looks like you spent less. */
    private fun whole(cents: Long) = Money.format(ceil(cents / 100.0).toLong() * 100).replace(",00", "")
}
