package de.laicai.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val SeaHeight = 150.dp
private val CoinRadius = 92.dp
/** From the bottom of the page to the top of the coin, with some air above it. */
private val CoinRoom = SeaHeight + 40.dp + CoinRadius + 16.dp

/** Knows where the content of a page ends, so the coin only rises where nothing is in its way. */
private class ContentEnd {
    var page by mutableStateOf<LayoutCoordinates?>(null)
    var y by mutableFloatStateOf(Float.POSITIVE_INFINITY)
}

private val LocalPageEnd = compositionLocalOf<ContentEnd?> { null }

/**
 * The background of the pages without a colored block: gold waves behind the title, a sea at the
 * bottom, and an old coin that rises from it when the page has room. The content marks its end
 * with [PageEnd]. A page without a [title] has no waves at its top. [bottom] is what covers the lower edge, such as the tab bar.
 */
@Composable
fun Page(modifier: Modifier = Modifier, bottom: Dp = 0.dp, title: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val end = remember { ContentEnd() }
    val ground = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    val room = with(density) { (CoinRoom + bottom).toPx() }
    val free = end.page?.let { end.y < it.size.height - room } == true
    val rise by animateFloatAsState(if (free) 1f else 0f, spring(0.8f, 90f), label = "coin")
    CompositionLocalProvider(LocalPageEnd provides end) {
        Box(modifier.fillMaxSize().background(ground).onGloballyPositioned { end.page = it }) {
            // Kept as one picture, so scrolling doesn't draw all the rings again.
            Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
                if (title) titleWaves(ground, top + 190.dp.toPx())
                coinOverTheSea(ground, size.height - bottom.toPx(), rise)
            }
            content()
        }
    }
}

/** Marks where the content of a [Page] ends. */
@Composable
fun PageEnd() {
    val end = LocalPageEnd.current ?: return
    // In a list this leaves when it is scrolled away, and then the content reaches further.
    DisposableEffect(end) { onDispose { end.y = Float.POSITIVE_INFINITY } }
    Spacer(Modifier.fillMaxWidth().onGloballyPositioned { spot ->
        end.page?.takeIf { it.isAttached }?.let { end.y = it.localPositionOf(spot, Offset.Zero).y }
    })
}

/** From the upper right corner, gone at [until]. */
private fun DrawScope.titleWaves(ground: Color, until: Float) = waves(20.dp.toPx(), ground, ground.goldOn(), stroke = 1.dp.toPx()) { x, y ->
    0.85f * ((x - 0.25f) / 0.75f).coerceIn(0f, 1f) * (1 - y * size.height / until).coerceIn(0f, 1f)
}

/** [rise] goes from 0, with the coin below the water, to 1. The sea is quieter while content lies on it. */
private fun DrawScope.coinOverTheSea(ground: Color, bottom: Float, rise: Float) {
    val gold = ground.goldOn()
    val sea = bottom - SeaHeight.toPx()
    val r = CoinRadius.toPx()
    val up = rise.coerceAtLeast(0f)
    if (up > 0.01f) {
        val at = Offset(size.width - 96.dp.toPx(), sea - 40.dp.toPx() + (1 - up) * (r + 40.dp.toPx()))
        val line = lerp(ground, gold, 0.55f)
        drawCircle(lerp(ground, gold, 0.1f), r, at)
        drawCircle(line, r, at, style = Stroke(1.6.dp.toPx()))
        drawCircle(line, r * 0.86f, at, style = Stroke(1.dp.toPx()))
        val hole = r * 0.52f
        val corner = Offset(at.x - hole / 2, at.y - hole / 2)
        drawRoundRect(ground, corner, Size(hole, hole), CornerRadius(hole * 0.12f))
        drawRoundRect(line, corner, Size(hole, hole), CornerRadius(hole * 0.12f), style = Stroke(1.6.dp.toPx()))
    }
    val q = 24.dp.toPx()
    val strength = 0.6f + 0.4f * up.coerceAtMost(1f)
    var y = sea + q
    var row = 0
    while (y < size.height + q) {
        var x = if (row % 2 == 0) 0f else q
        while (x < size.width + q) {
            val color = lerp(ground, gold, (0.12f + 0.5f * (x / size.width).coerceIn(0f, 1f)) * strength)
            drawCircle(ground, q, Offset(x, y))
            for (k in 0..2) drawCircle(color, q - k * q * 0.338f, Offset(x, y), style = Stroke(1.dp.toPx()))
            x += 2 * q
        }
        y += q * 0.575f
        row++
    }
}

/** For the bar with the title of a [Page], so the waves show through. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun pageBar() = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
