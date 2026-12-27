package de.laicai.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

// The small decorations of the app, taken from its icon: a red envelope with gold waves, closed by an old coin.

val Gold = Color(0xFFF6C667)
private val DeepGold = Color(0xFFD9981E)
private val Ember = Color(0xFFFF4B40)

/** Gold that can be seen next to this color: bright beside white, deeper beside black. */
fun Color.gold() = if (luminance() > 0.4f) Gold else DeepGold

/** Gold that can be seen on this color. */
fun Color.goldOn() = if (luminance() > 0.4f) DeepGold else Gold

/**
 * Rows of overlapping rings with the radius [r]. [strength] gets each ring's middle as a share of
 * the width and height, and says how visible its lines are, from 0 to 1. [down] moves all of them.
 */
fun DrawScope.waves(r: Float, ground: Color, line: Color, down: Float = 0f, stroke: Float = 0.9.dp.toPx(), strength: (Float, Float) -> Float) {
    var y = down - r
    var row = 0
    while (y < size.height + r) {
        var x = if (row % 2 == 0) 0f else r
        while (x < size.width + r) {
            val s = strength(x / size.width, (y - down) / size.height).coerceIn(0f, 1f)
            if (s > 0.02f) {
                drawCircle(ground, r, Offset(x, y))
                val color = lerp(ground, line, s)
                for (k in 0..2) drawCircle(color, r - k * r * 0.338f - stroke / 2, Offset(x, y), style = Stroke(stroke))
            }
            x += 2 * r
        }
        y += r * 0.575f
        row++
    }
}

/**
 * The waves on the black block. They stay on the right and fade out towards the left, whether it
 * shows the bar or the ring. In the last quarter before the limit they turn from gold to red and
 * reach further. [used] is the spent share of the limit, [rise] goes from 0 to 1 as they roll in,
 * and [most] is how visible they get at the edge.
 */
fun DrawScope.monthWaves(ground: Color, used: Float, rise: Float = 1f, r: Float = 18.dp.toPx(), most: Float = 0.72f) {
    val near = ((used - 0.75f) / 0.25f).coerceIn(0f, 1f)
    val line = lerp(Gold, Ember, near)
    val from = 0.42f - 0.2f * near
    waves(r, ground, line, (1 - rise) * r * 2.5f, 1.dp.toPx()) { x, _ ->
        val along = ((x - from) / (1.02f - from)).coerceIn(0f, 1f)
        most * (1 + 0.18f * near) * along * along * rise.coerceIn(0f, 1f)
    }
}

/** The flap of an envelope with its seal, from [edge] at the sides down to [tip] in the middle. */
fun DrawScope.flap(left: Float, right: Float, edge: Float, tip: Float, ground: Color) {
    val middle = (left + right) / 2
    drawPath(Path().apply { moveTo(left, edge); quadraticTo(middle, 2 * tip - edge, right, edge) }, lerp(ground, Gold, 0.6f), style = Stroke(1.2.dp.toPx()))
    drawCircle(lerp(ground, Gold, 0.95f), 3.5.dp.toPx(), Offset(middle, tip))
}

/** For the bubble behind the open tab's name, on its right side. */
fun DrawScope.bubbleWaves(ground: Color) = waves(12.dp.toPx(), ground, ground.goldOn()) { x, _ -> ((x - 0.25f) / 0.75f).coerceIn(0f, 1f).let { 0.7f * it * it } }

/** For the bar of the chosen month, strongest at its top. */
fun DrawScope.barWaves(ground: Color) = waves(size.width / 4, ground, ground.goldOn()) { _, y -> 0.85f * (1 - y * 1.1f) }

/** For a row with money you received, on its right side. */
fun DrawScope.gotWaves(ground: Color) = waves(13.dp.toPx(), ground, ground.goldOn()) { x, _ -> ((x - 0.45f) / 0.55f).coerceIn(0f, 1f).let { 0.4f * it * it } }

/** For a category's square, in its lower right corner. */
fun DrawScope.badgeWaves(ground: Color) = waves(size.width / 4, ground, Color.White, stroke = 0.8.dp.toPx()) { x, y -> ((x + y - 1.05f) / 0.95f).coerceIn(0f, 1f) * 0.5f }

/** Something is loading: an old coin turning around itself. */
@Composable
fun SpinningCoin(modifier: Modifier, ground: Color) {
    val turn by rememberInfiniteTransition(label = "coin").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "coin")
    Canvas(modifier.semantics { contentDescription = "Loading" }) {
        val r = size.minDimension / 2
        val hole = r * 0.62f
        scale(abs(cos(turn * PI.toFloat())).coerceAtLeast(0.08f), 1f) {
            drawCircle(ground.goldOn(), r)
            drawCircle(ground, r * 0.8f, style = Stroke(r * 0.09f))
            drawRoundRect(ground, Offset(center.x - hole / 2, center.y - hole / 2), Size(hole, hole), CornerRadius(hole * 0.145f))
        }
    }
}
