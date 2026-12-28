package de.laicai.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.laicai.core.Period
import de.laicai.core.Span
import java.time.YearMonth
import kotlin.math.abs
import kotlinx.coroutines.launch

/** The house spring: quick, with a hint of bounce. */
fun <T> bouncy(stiffness: Float = 420f) = spring<T>(dampingRatio = 0.78f, stiffness = stiffness)

private val glide = spring<IntOffset>(dampingRatio = 0.95f, stiffness = 380f, visibilityThreshold = IntOffset(1, 1))

/** Neighboring tabs drift a little in the direction of the bubble while they fade into each other. */
fun <T> AnimatedContentTransitionScope<T>.drift(right: Boolean): ContentTransform {
    val way = if (right) 1 else -1
    return (slideInHorizontally(glide) { way * it / 4 } + fadeIn(tween(220))) togetherWith
        (slideOutHorizontally(glide) { -way * it / 4 } + fadeOut(tween(130))) using null
}

/** The actions for what is selected come up from below, over the tabs, and go back down. */
fun <T> AnimatedContentTransitionScope<T>.rise(up: Boolean): ContentTransform =
    (slideInVertically(glide) { if (up) it / 2 else -it / 4 } + fadeIn(tween(180))) togetherWith
        (slideOutVertically(glide) { if (up) -it / 4 else it / 2 } + fadeOut(tween(120))) using null

/** A screen on top of others comes in from the right and leaves the same way. */
fun <T> AnimatedContentTransitionScope<T>.cover(deeper: Boolean, depth: Int) = ContentTransform(
    targetContentEnter = slideInHorizontally(glide) { if (deeper) it else -it / 4 },
    initialContentExit = slideOutHorizontally(glide) { if (deeper) -it / 4 else it },
    targetContentZIndex = depth.toFloat(), sizeTransform = null,
)

/** A filled shape that gives way a little under the finger. */
@Composable
fun Modifier.pressable(shape: Shape, color: Color, role: Role? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val zoom by animateFloatAsState(if (pressed) 0.95f else 1f, bouncy(700f), label = "press")
    return graphicsLayer { scaleX = zoom; scaleY = zoom }.clip(shape).background(color).combinedClickable(source, LocalIndication.current, role = role, onLongClickLabel = MORE.takeIf { onHold != null }, onLongClick = onHold, onClick = onClick)
}

/** A row that can be renamed by holding it down. [onClick] is what a normal tap does, if anything. */
fun Modifier.holdToRename(onClick: (() -> Unit)? = null, onRename: () -> Unit): Modifier =
    combinedClickable(onLongClickLabel = "Rename", onLongClick = onRename, onClick = onClick ?: {})

/**
 * Draws the highlight behind the chosen one of several neighbors, from [left] to [right] in pixels.
 * When it moves, the front edge hurries ahead and the back edge follows, like a drop of water.
 */
@Composable
fun Modifier.bubble(left: Float, right: Float, height: Dp, corner: Dp, color: Color): Modifier {
    val start = remember { Animatable(left) }
    val end = remember { Animatable(right) }
    LaunchedEffect(left, right) {
        val rightwards = left + right > start.value + end.value
        launch { start.animateTo(left, spring(0.8f, if (rightwards) 230f else 620f)) }
        launch { end.animateTo(right, spring(0.8f, if (rightwards) 620f else 230f)) }
    }
    return drawBehind {
        val wide = (end.value - start.value).coerceAtLeast(0f)
        // Stretching makes it a little flatter.
        val stretch = (wide / (right - left).coerceAtLeast(1f)).coerceIn(1f, 2f)
        val tall = height.toPx() * (1.08f - 0.08f * stretch)
        val top = (size.height - tall) / 2
        clipPath(Path().apply { addRoundRect(RoundRect(start.value, top, start.value + wide, top + tall, CornerRadius(corner.toPx()))) }) {
            inset(start.value, top, size.width - start.value - wide, top) { drawRect(color); bubbleWaves(color) }
        }
    }
}

/** What a screen reader calls holding something down. */
const val MORE = "Show more"

/** Holding down something that does nothing when it is tapped, such as a large number. */
@Composable
fun Modifier.holdable(onHold: () -> Unit, label: String = MORE): Modifier {
    val haptics = LocalHapticFeedback.current
    val hold by rememberUpdatedState(onHold)
    return pointerInput(Unit) { detectTapGestures(onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); hold() }) }
        .semantics { onLongClick(label) { hold(); true } }
}

/** A number that counts to its new value when it changes, but not when it first appears. */
@Composable
fun rolling(cents: Long): Long {
    val from = remember { longArrayOf(cents, cents) }
    val part = remember { Animatable(1f) }
    fun now() = from[0] + ((from[1] - from[0]) * part.value.toDouble()).toLong()
    LaunchedEffect(cents) {
        if (cents == from[1]) return@LaunchedEffect
        from[0] = now()
        from[1] = cents
        part.snapTo(0f)
        part.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
    }
    return if (part.value >= 1f) from[1] else now()
}

/** Moves what can be swiped away sideways, such as what belongs to a month: with the finger, and in from the side when the month changes. */
@Stable
class MonthSlide(internal val offset: Animatable<Float, AnimationVector1D>) {
    internal var width = 1f
}

@Composable
fun rememberMonthSlide(period: Period): MonthSlide {
    val slide = remember { MonthSlide(Animatable(0f)) }
    val before = remember { arrayOf(period) }
    LaunchedEffect(period) {
        val last = before[0]
        before[0] = period
        if (period == last || (period.span == last.span && period.span == Span.ALL)) return@LaunchedEffect
        val later = if (period.span != last.span) period.span > last.span else period.month > last.month
        slide.offset.snapTo(slide.width * if (later) 0.25f else -0.25f)
        slide.offset.animateTo(0f, spring(0.86f, 420f))
    }
    return slide
}

/** Swiping sideways anywhere on this goes to the next or previous month or year. The current one is the last. */
@Composable
fun Modifier.swipeMonths(slide: MonthSlide, period: Period, onMonth: (YearMonth) -> Unit, enabled: Boolean = true): Modifier =
    swipes(slide, period.previous?.let { { onMonth(it.month) } }, period.next(YearMonth.now())?.let { { onMonth(it.month) } }, enabled && period.span != Span.ALL)

/** Swiping sideways goes [back] with the finger moving right, and [on] with it moving left. Null where there is nothing. */
@Composable
fun Modifier.swipes(slide: MonthSlide, back: (() -> Unit)?, on: (() -> Unit)?, enabled: Boolean = true): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val state = rememberDraggableState { by ->
        // Where there is nothing, it only gives way a little.
        val stuck = (if (slide.offset.value + by < 0) on else back) == null
        scope.launch { slide.offset.snapTo(slide.offset.value + by * if (stuck) 0.12f else 0.6f) }
    }
    return onSizeChanged { slide.width = it.width.toFloat() }.draggable(state, Orientation.Horizontal, enabled, onDragStopped = { velocity ->
        val far = with(density) { 64.dp.toPx() }
        val fast = with(density) { 500.dp.toPx() }
        val x = slide.offset.value
        val action = if (x > far || (velocity > fast && x > 0)) back else if (x < -far || (velocity < -fast && x < 0)) on else null
        if (action != null) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            action()
        } else scope.launch { slide.offset.animateTo(0f, spring(0.8f, 420f)) }
    })
}

/** Belongs to the month, so it moves with [slide]. */
fun Modifier.slides(slide: MonthSlide): Modifier = graphicsLayer {
    translationX = slide.offset.value
    alpha = (1 - abs(slide.offset.value) / (slide.width * 0.45f)).coerceIn(0f, 1f)
}

/** Counts how often the open tab was tapped again. */
val LocalTapAgain = compositionLocalOf { 0 }

/** Runs [action], usually scrolling to the top, when the open tab is tapped again. */
@Composable
fun OnTapAgain(action: suspend () -> Unit) {
    val taps = LocalTapAgain.current
    val seen = remember { intArrayOf(taps) }
    LaunchedEffect(taps) {
        if (taps == seen[0]) return@LaunchedEffect
        seen[0] = taps
        action()
    }
}

/** Makes the clock and battery readable on [behind] while this is shown, and as usual afterwards. Null means the normal background. */
@Composable
fun StatusBarOn(behind: Color?) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val normal = MaterialTheme.colorScheme.background.ink() != Color.White
    val dark = behind?.let { it.ink() != Color.White } ?: normal
    val me = remember { Any() }
    DisposableEffect(dark, normal) {
        val icons = WindowCompat.getInsetsController(window, view)
        statusBarOwner = me
        icons.isAppearanceLightStatusBars = dark
        // The next screen may have set its own already, while this one is still sliding away.
        onDispose { if (statusBarOwner === me) icons.isAppearanceLightStatusBars = normal }
    }
}

private var statusBarOwner: Any? = null
