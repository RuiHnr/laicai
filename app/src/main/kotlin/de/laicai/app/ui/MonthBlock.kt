package de.laicai.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import de.laicai.core.Category
import de.laicai.core.Money
import de.laicai.core.MonthSummary
import de.laicai.core.nameOf
import de.laicai.core.styleOf
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far the month's block is open: 0 shows a bar, 1 a ring. */
@Stable
class MonthBlockState(open: Boolean, private val scope: CoroutineScope, private val onSettled: (Boolean) -> Unit) {
    private val position = Animatable(if (open) 1f else 0f)
    val bend: Float get() = position.value

    /** Pixels between closed and open, set when the block is laid out. */
    var travel = 1f

    fun toggle() = settle(position.targetValue < 0.5f)

    private fun settle(open: Boolean, velocity: Float = 0f) {
        onSettled(open)
        scope.launch { position.animateTo(if (open) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 260f), velocity) }
    }

    /**
     * Pulling the list down at its top opens the block, and scrolling up closes it before the list
     * moves. A pull that started further down the list only scrolls, so the block never opens by accident.
     */
    fun follow(list: LazyListState) = object : NestedScrollConnection {
        private var fromTop: Boolean? = null
        private var moved = false

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (fromTop == null) fromTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < travel / 4
            return if (available.y < 0 && bend > 0f && fromTop == true) move(available.y) else Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && available.y > 0 && bend < 1f && fromTop == true) move(available.y) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            val mine = moved
            fromTop = null
            moved = false
            // A swipe that just closed the block ends there, instead of also throwing the list.
            if (bend <= 0f || bend >= 1f) return if (mine) available else Velocity.Zero
            val open = if (kotlin.math.abs(available.y) > 600f) available.y > 0 else bend > 0.5f
            settle(open, available.y / travel)
            return available
        }

        private fun move(y: Float): Offset {
            moved = true
            val before = bend
            val next = (before + y / travel).coerceIn(0f, 1f)
            scope.launch { position.snapTo(next) }
            return Offset(0f, (next - before) * travel)
        }
    }
}

@Composable
fun rememberMonthBlockState(): MonthBlockState {
    var open by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return remember { MonthBlockState(open, scope) { open = it } }
}

private val PAD = 24.dp
private val CLOSED = 178.dp
private val BAR = 18.dp
private val EDGE = 12.dp

/**
 * What you spent this month. The bar shows the split between categories and what is left of the
 * limit. Tapped or pulled down, the block grows and the bar bends into a ring around the number,
 * where each part leads to its transactions. The waves behind it turn red as the limit comes closer.
 * Without a [state] it is always the ring, which fills up when it appears, with [corners] on top of it.
 * Then [onHold] is only for the number in the middle, and [onEdit] for the rest of the block.
 */
@Composable
fun MonthBlock(
    s: MonthSummary, state: MonthBlockState?, onCategory: (Category) -> Unit, modifier: Modifier = Modifier, onHold: () -> Unit = {}, onHoldCategory: (Category) -> Unit = {},
    onEdit: () -> Unit = {}, corners: @Composable BoxScope.() -> Unit = {},
) {
    val colors = LocalLaicaiColors.current
    val ledger = LocalLedger.current
    val measurer = rememberTextMeasurer()
    val typography = MaterialTheme.typography
    val limit = s.limit?.takeIf { it > 0 }
    // The waves roll in when the block appears, and again when the limit is reached.
    val rise = remember { Animatable(0f) }
    LaunchedEffect(s.limitReached) { rise.snapTo(0f); rise.animateTo(1f, spring(0.55f, 28f)) }
    val filled = remember { Animatable(if (state == null) 0f else 1f) }
    if (state == null) LaunchedEffect(s.spentByCategory) { filled.snapTo(0f); filled.animateTo(1f, spring(0.9f, 90f)) }
    val total = maxOf(s.spent, limit ?: 0, 1).toFloat()
    val slices = s.spentByCategory.map { (category, cents) ->
        val style = ledger.styleOf(category)
        Slice(colors.palette[style.color], cents / total, rememberVectorPainter(AppIcons[style.icon]))
    }
    // Measured once at a large size and scaled while moving, so the digits stay sharp and don't jump.
    val number = remember(s.spent, typography) { measurer.measure(Money.format(s.spent), typography.displayLarge, softWrap = false, maxLines = 1) }
    val counting = rolling(s.spent)
    val shownNumber = if (counting == s.spent) number else remember(counting, typography) { measurer.measure(Money.format(counting), typography.displayLarge, softWrap = false, maxLines = 1) }
    val month = remember(s.period, typography) { measurer.measure(s.period.label(), typography.titleMedium, softWrap = false, maxLines = 1) }
    val ofLimit = remember(limit, typography) { limit?.let { measurer.measure("of ${Money.format(it).replace(",00", "")}", typography.bodyLarge, softWrap = false, maxLines = 1) } }
    val spoken = buildString {
        append("Spent ${s.period.within()}: ${Money.format(s.spent)}")
        if (limit != null) append(" of ${Money.format(limit)}")
        if (s.limitReached) append(", limit reached")
        s.spentByCategory.forEach { (c, cents) -> append(", ${ledger.nameOf(c)} ${Money.format(cents)}") }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inner = maxWidth - PAD * 2
        val ring = min(maxWidth - EDGE * 2, 400.dp)
        val opened = ring + EDGE * 2
        val density = LocalDensity.current
        if (state != null) with(density) { state.travel = (opened - CLOSED).toPx() }
        // The number grows a little when the block opens, and the ring takes all the room that leaves.
        val small = with(density) { kotlin.math.min(60f / 72, inner.toPx() * 0.86f / number.size.width) }
        val diagonal = with(density) { hypot(number.size.width.toFloat(), 0.72f * typography.displayLarge.fontSize.toPx()) }
        val thick = with(density) { ((ring - 24.dp).toPx() - diagonal * small * 1.08f).toDp() / 2 }.coerceIn(40.dp, 64.dp)
        val big = with(density) { (ring - thick * 2 - 24.dp).toPx() / diagonal }.coerceAtMost(small * 1.2f)
        var pressed by remember { mutableStateOf<Int?>(null) }
        val bend = state?.bend ?: 1f
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(lerp(CLOSED, opened, bend)).clip(RoundedCornerShape(28.dp)).background(colors.block)
                .then(
                    if (state == null) Modifier.holdable(onEdit, EDIT_CARDS)
                    else Modifier.combinedClickable(onClickLabel = if (bend < 0.5f) "Show as a ring" else "Show as a bar", onLongClickLabel = MORE, onLongClick = onHold) { state.toggle() },
                )
                .semantics(mergeDescendants = state == null) {
                    contentDescription = spoken
                    if (state != null) stateDescription = if (bend < 0.5f) "Bar" else "Ring"
                    customActions = s.spentByCategory.map { (c, _) -> CustomAccessibilityAction("Show ${ledger.nameOf(c)}") { onCategory(c); true } } +
                        listOfNotNull(CustomAccessibilityAction(MORE) { onHold(); true }.takeIf { state == null })
                },
        ) {
            Canvas(
                Modifier.fillMaxSize().tapParts({ pressed = it }, { s.spentByCategory.getOrNull(it)?.let { (c, _) -> onCategory(c) } }, { s.spentByCategory.getOrNull(it)?.let { (c, _) -> onHoldCategory(c) } }) { point, size ->
                    if (state != null && state.bend < 0.95f) null
                    else with(density) { sliceAt(point, slices.map { it.share }, Offset(size.width / 2f, size.height - (EDGE + thick / 2).toPx()), (ring - thick).toPx(), thick.toPx(), 14.dp.toPx()) }
                },
            ) {
                val thickness = lerp(BAR, thick, bend).toPx()
                val bottom = Offset(size.width / 2, size.height - lerp(PAD, EDGE, bend).toPx() - thickness / 2)
                monthWaves(colors.block, if (limit != null) s.spent.toFloat() / limit else 0f, rise.value)
                // So that no waves show through the gaps between the parts.
                drawBand(emptyList(), colors.block, bottom, lerp(inner, ring, bend).toPx() - thickness, thickness + 4.dp.toPx(), bend, 0f, 0f, 0f)
                drawBand(
                    if (filled.value >= 1f) slices else slices.map { Slice(it.color, it.share * filled.value, it.icon) }, colors.blockTrack, bottom, lerp(inner, ring, bend).toPx() - thickness, thickness, bend,
                    gap = 3.dp.toPx(), iconSize = 26.dp.toPx(), iconAlpha = ((bend - 0.7f) / 0.3f).coerceIn(0f, 1f) * filled.value.coerceIn(0f, 1f), pressed = pressed,
                )

                // The number goes to the middle first and comes down last, so the bending bar never crosses it.
                val across = 1 - (1 - bend) * (1 - bend)
                val down = bend * bend
                val middle = Offset(size.width / 2, size.height - EDGE.toPx() - ring.toPx() / 2)
                val zoom = lerp(small, big, bend)
                val x = lerp(PAD.toPx(), middle.x - shownNumber.size.width * zoom / 2, across)
                val y = lerp(86.dp.toPx(), middle.y, down) - number.size.height * zoom / 2
                scale(zoom, zoom, Offset(x, y)) { drawText(shownNumber, Color.White, Offset(x, y)) }

                val above = lerp(PAD.toPx() - 4.dp.toPx(), middle.y - number.size.height * big / 2 - month.size.height, down)
                drawText(month, colors.blockMuted, Offset(lerp(PAD.toPx(), middle.x - month.size.width / 2f, across), above))
                val seen = ((bend - 0.75f) / 0.25f).coerceIn(0f, 1f)
                if (ofLimit != null && seen > 0f) {
                    drawText(ofLimit, colors.blockMuted, Offset(middle.x - ofLimit.size.width / 2f, middle.y + number.size.height * big / 2), alpha = seen)
                }
            }
            if (state == null) Box(Modifier.align(Alignment.Center).size(ring - thick * 2).clip(CircleShape).holdable(onHold).clearAndSetSemantics {})
            if (state == null) Box(Modifier.fillMaxSize().padding(6.dp), content = corners)
            else Glyph("chevron-down", modifier = Modifier.align(Alignment.TopEnd).padding(18.dp).rotate(180 * bend), tint = Color.White)
        }
    }
}
