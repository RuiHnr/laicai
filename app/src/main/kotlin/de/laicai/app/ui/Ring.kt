package de.laicai.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A stretch of the band, as a share of its whole length. */
class Slice(val color: Color, val share: Float, val icon: Painter? = null)

/**
 * A colored band that is a flat bar at [bend] 0 and a closed ring at 1. In between it bends upwards
 * around its lowest point, [bottom], and never gets wider than [width].
 */
class Band(private val bottom: Offset, private val width: Float, bend: Float) {
    private val angle = 2 * PI.toFloat() * bend.coerceIn(0f, 1f)
    private val flat = angle < 0.02f
    private val radius = if (flat) 0f else if (angle < PI) width / 2 / sin(angle / 2) else width / 2
    val length = if (flat) width else radius * angle

    /** The point at this distance from the left end. */
    fun at(distance: Float): Offset {
        val along = distance - length / 2
        if (flat) return Offset(bottom.x + along, bottom.y)
        val a = along / radius
        return Offset(bottom.x + radius * sin(a), bottom.y - radius + radius * cos(a))
    }

    fun path(from: Float, to: Float, step: Float) = Path().apply {
        val points = ceil((to - from) / step).toInt().coerceAtLeast(1)
        for (i in 0..points) at(from + (to - from) * i / points).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
    }

    /** The whole band as a shape, with ends that stick out by [round]. */
    fun outline(thickness: Float, round: Float, step: Float) = Path().apply {
        fun point(distance: Float, along: Float, across: Float) {
            val a = if (flat) 0f else (distance - length / 2) / radius
            val p = at(distance) + Offset(cos(a) * along + sin(a) * across, -sin(a) * along + cos(a) * across)
            if (isEmpty) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        val half = thickness / 2
        val points = ceil(length / step).toInt().coerceAtLeast(1)
        val turn = (-8..8).map { it / 16f * PI.toFloat() }
        for (i in 0..points) point(length * i / points, 0f, half)
        for (t in turn) point(length, cos(t) * round, -sin(t) * half)
        for (i in points downTo 0) point(length * i / points, 0f, -half)
        for (t in turn) point(0f, -cos(t) * round, sin(t) * half)
        close()
    }
}

/** Draws the slices from the left end, and the rest of the band as [track]. */
fun DrawScope.drawBand(slices: List<Slice>, track: Color, bottom: Offset, width: Float, thickness: Float, bend: Float, gap: Float, iconSize: Float, iconAlpha: Float, pressed: Int? = null) {
    val band = Band(bottom, width, bend)
    val step = density * 2
    val stroke = Stroke(thickness, cap = StrokeCap.Butt, join = StrokeJoin.Round)
    val used = slices.sumOf { it.share.toDouble() }.toFloat()
    val full = used > 0.999f
    // Round ends for the open bar, which flatten as the ring closes.
    val round = thickness / 2 * ((1 - bend) * 4).coerceIn(0f, 1f)
    clipPath(if (round > 0f) band.outline(thickness, round, step) else everything()) {
        if (!full) drawPath(band.path(band.length * used, band.length + round, step), track, style = stroke)
        if (slices.isEmpty()) drawPath(band.path(-round, 1f, step), track, style = stroke)
        var start = 0f
        for ((i, s) in slices.withIndex()) {
            val end = start + band.length * s.share
            val from = if (i == 0 && bend < 1f) -round else start + gap / 2
            val to = if (i == slices.lastIndex && full && bend < 1f) end + round else end - gap / 2
            if (to > from) drawPath(band.path(from, to, step), if (i == pressed) lerp(s.color, Color.White, 0.3f) else s.color, style = stroke)
            start = end
        }
    }

    var start = 0f
    for (s in slices) {
        val end = start + band.length * s.share
        val room = min(end - start, thickness)
        if (s.icon != null && iconAlpha > 0f && room >= iconSize * 1.2f) {
            val middle = band.at((start + end) / 2)
            translate(middle.x - iconSize / 2, middle.y - iconSize / 2) {
                with(s.icon) { draw(Size(iconSize, iconSize), iconAlpha, ColorFilter.tint(s.color.ink())) }
            }
        }
        start = end
    }
}

/** Which slice of the closed ring is under [point], if any. Slivers can be hit a little beside them. */
fun sliceAt(point: Offset, shares: List<Float>, bottom: Offset, width: Float, thickness: Float, slack: Float): Int? {
    val radius = width / 2
    val fromMiddle = point - Offset(bottom.x, bottom.y - radius)
    if (abs(fromMiddle.getDistance() - radius) > thickness / 2 + slack / 2) return null
    val length = 2 * PI.toFloat() * radius
    val along = (atan2(fromMiddle.x, fromMiddle.y) / (2 * PI.toFloat()) + 0.5f) * length
    var start = 0f
    val spans = shares.map { share -> (start to start + share * length).also { start = it.second } }
    spans.indexOfFirst { (from, to) -> to - from < slack * 2 && abs((from + to) / 2 - along) < slack }.let { if (it >= 0) return it }
    return spans.indexOfFirst { (from, to) -> along >= from && along < to }.takeIf { it >= 0 }
}

/**
 * Taps on parts of a drawing, and holding them down. [hit] says which part is under a point;
 * touches elsewhere are left to whatever is around the drawing.
 */
@Composable
fun Modifier.tapParts(onPress: (Int?) -> Unit, onTap: (Int) -> Unit, onHold: (Int) -> Unit = {}, hit: (Offset, IntSize) -> Int?): Modifier {
    val test by rememberUpdatedState(hit)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val press by rememberUpdatedState(onPress)
    val haptics = LocalHapticFeedback.current
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val part = test(down.position, size) ?: return@awaitEachGesture
            // Whatever is around the drawing must not take this for a touch of its own.
            down.consume()
            press(part)
            var held = true
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation().also { held = false } }
            press(null)
            if (up != null) { up.consume(); tap(part) }
            else if (held) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                hold(part)
                do { val event = awaitPointerEvent().also { e -> e.changes.forEach { it.consume() } } } while (event.changes.any { it.pressed })
            }
        }
    }
}

private fun DrawScope.everything() = Path().apply { addRect(Rect(Offset.Zero, size)) }
