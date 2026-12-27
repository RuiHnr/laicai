package de.laicai.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/**
 * Items of any width next to each other. Holding one and moving it sideways puts it somewhere else,
 * and [onOrder] gets the new order when it is let go. An item runs its taps through the function it
 * is given, so that letting go after holding isn't taken for a tap. [scroll] is that of the row around
 * it, as wide as the screen; it moves on while an item is held at its edge.
 */
@Composable
fun <T : Any> ReorderRow(items: List<T>, gap: Dp, onOrder: (List<T>) -> Unit, scroll: ScrollState? = null, item: @Composable (T, tap: (() -> Unit) -> Unit) -> Unit) {
    var order by remember(items) { mutableStateOf(items) }
    var held by remember(items) { mutableStateOf<T?>(null) }
    /** How far the held one is from its place, under the finger. */
    var away by remember(items) { mutableFloatStateOf(0f) }
    /** How far the finger has moved since then. Only that way the row moves on, as an item may lie at an edge from the start. */
    var pulled by remember(items) { mutableFloatStateOf(0f) }
    /** Like [away] for the others while they make room, and for the held one after it is let go. */
    val shifts = remember(items) { items.associateWith { Animatable(0f) } }
    val widths = remember(items) { HashMap<T, Int>() }
    val save by rememberUpdatedState(onOrder)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val space = with(LocalDensity.current) { gap.roundToPx() }
    fun moved(it: T, to: Int) = (order - it).toMutableList().apply { add(to, it) }.toList()
    fun settle(it: T, from: Float) = scope.launch {
        val s = shifts.getValue(it)
        s.snapTo(s.value + from)
        s.animateTo(0f, spring(0.8f, 500f))
    }
    fun drag(it: T, by: Float) {
        away += by
        val at = order.indexOf(it)
        val way = if (away > 0) 1 else -1
        val other = order.getOrNull(at + way) ?: return
        val step = (widths[other] ?: 0) + space
        // Past the middle of the next one, they change places.
        if (kotlin.math.abs(away) <= step / 2f) return
        order = moved(it, at + way)
        away -= way * step
        settle(other, way * ((widths[it] ?: 0) + space).toFloat())
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    val self = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val edge = with(LocalDensity.current) { 36.dp.toPx() }
    LaunchedEffect(held) {
        val one = held ?: return@LaunchedEffect
        if (scroll == null) return@LaunchedEffect
        while (true) {
            withFrameNanos {}
            val left = (self[0]?.takeIf { it.isAttached } ?: continue).positionInRoot().x + away + order.takeWhile { it != one }.sumOf { (widths[it] ?: 0) + space }
            val right = left + (widths[one] ?: 0)
            // The further over the edge, the faster.
            val over = if (right > scroll.viewportSize - edge) right - scroll.viewportSize + edge else (left - edge).coerceAtMost(0f)
            if (over * pulled > 0f) drag(one, scroll.scrollBy((over / 6).coerceIn(-edge / 3, edge / 3)))
        }
    }
    fun drop(it: T) {
        settle(it, away)
        held = null
        if (order != items) save(order)
    }

    Layout({
        for (one in items) key(one) {
            val up = held == one
            val size by animateFloatAsState(if (up) 1.08f else 1f, bouncy(), label = "held")
            Box(
                Modifier.zIndex(if (up) 1f else 0f).graphicsLayer { translationX = if (up) away else shifts.getValue(one).value; scaleX = size; scaleY = size; shadowElevation = (size - 1f) * 75.dp.toPx(); shape = RoundedCornerShape(17.dp) }
                    .semantics {
                        val i = order.indexOf(one)
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Move forward") { save(moved(one, i - 1)); true }.takeIf { i > 0 },
                            CustomAccessibilityAction("Move back") { save(moved(one, i + 1)); true }.takeIf { i < order.lastIndex },
                        )
                    }
                    .pointerInput(items) {
                        detectDragGesturesAfterLongPress({ held = one; away = 0f; pulled = 0f; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }, { drop(one) }, { order = items; held = null }) { change, by ->
                            change.consume()
                            pulled += by.x
                            drag(one, by.x)
                        }
                    },
            ) { item(one) { action -> if (held == null) action() } }
        }
    }, Modifier.onPlaced { self[0] = it }) { measurables, constraints ->
        val placed = items.zip(measurables.map { it.measure(constraints.copy(minWidth = 0)) }).toMap()
        placed.forEach { (one, p) -> widths[one] = p.width }
        layout(placed.values.sumOf { it.width } + space * (items.size - 1).coerceAtLeast(0), placed.values.maxOfOrNull { it.height } ?: 0) {
            var x = 0
            for (one in order) placed.getValue(one).let { it.placeRelative(x, 0); x += it.width + space }
        }
    }
}
