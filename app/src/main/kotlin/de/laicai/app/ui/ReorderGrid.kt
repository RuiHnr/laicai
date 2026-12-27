package de.laicai.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex

/**
 * Cells of one size in rows. Holding one and dragging it moves the others out of its way, and
 * [onOrder] gets the new order when it is let go. [last] is a cell at the end that stays there, if there is one. The
 * first [handle] of a cell can be dragged right away, without holding it.
 */
@Composable
fun <T : Any> ReorderGrid(
    items: List<T>, columns: Int, rowHeight: Dp, onOrder: (List<T>) -> Unit, modifier: Modifier = Modifier,
    last: (@Composable () -> Unit)?, handle: Dp = 0.dp, cell: @Composable (T) -> Unit,
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    var order by remember(items) { mutableStateOf(items) }
    var held by remember(items) { mutableStateOf<T?>(null) }
    var at by remember(items) { mutableStateOf(Offset.Zero) }
    val save by rememberUpdatedState(onOrder)
    val haptics = LocalHapticFeedback.current
    val width = maxWidth / columns
    val (w, h) = with(LocalDensity.current) { width.toPx() to rowHeight.toPx() }
    fun place(i: Int) = Offset(i % columns * w, i / columns * h)
    fun moved(item: T, to: Int) = (order - item).toMutableList().apply { add(to, item) }.toList()

    fun lift(item: T) {
        at = place(order.indexOf(item))
        held = item
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    fun drag(item: T, by: Offset) {
        at += by
        val column = ((at.x + w / 2) / w).toInt().coerceIn(0, columns - 1)
        val row = ((at.y + h / 2) / h).toInt().coerceAtLeast(0)
        val to = (row * columns + column).coerceAtMost(order.lastIndex)
        if (to != order.indexOf(item)) order = moved(item, to)
    }
    fun drop() { held = null; if (order != items) save(order) }
    fun cancel() { held = null; order = items }

    Box(Modifier.fillMaxWidth().height(rowHeight * ((items.size + if (last == null) columns - 1 else columns) / columns))) {
        for (item in items) key(item) {
            val up = held == item
            val i = order.indexOf(item)
            val offset by animateIntOffsetAsState((if (up) at else place(i)).round(), if (up) snap() else spring(0.8f, 500f), label = "place")
            val size by animateFloatAsState(if (!up) 1f else if (columns == 1) 1.03f else 1.12f, bouncy(), label = "held")
            Box(
                Modifier.offset { offset }.size(width, rowHeight).zIndex(if (up) 1f else 0f).scale(size)
                    .semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Move forward") { save(moved(item, i - 1)); true }.takeIf { i > 0 },
                            CustomAccessibilityAction("Move back") { save(moved(item, i + 1)); true }.takeIf { i < order.lastIndex },
                        )
                    }
                    .pointerInput(items, w, h) {
                        detectDragGesturesAfterLongPress({ lift(item) }, ::drop, ::cancel) { change, by -> change.consume(); drag(item, by) }
                    },
                Alignment.Center,
            ) {
                cell(item)
                if (handle > 0.dp) Box(
                    Modifier.align(Alignment.CenterStart).width(handle).fillMaxHeight()
                        .pointerInput(items, w, h) { detectDragGestures({ lift(item) }, ::drop, ::cancel) { change, by -> change.consume(); drag(item, by) } },
                )
            }
        }
        if (last != null) Box(Modifier.offset { place(items.size).round() }.size(width, rowHeight), Alignment.Center) { last() }
    }
}
