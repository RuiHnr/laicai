package de.laicai.app.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.IntOffset
import de.laicai.core.Account
import de.laicai.core.InsightCard
import de.laicai.core.Period
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What can be done with the cards themselves, by their place among all of them. */
class CardActions(val options: (Int) -> Unit, val collapse: (Int) -> Unit, val edit: () -> Unit, val remove: (Int) -> Unit, val order: (List<InsightCard>) -> Unit)

/** Where a card belongs in its line, moving there when a neighbor opens or closes. */
private class CardPlace(val small: Boolean, val bare: Boolean, val left: State<Float>, val width: State<Float>, val beside: State<Float>)

/** A card that is on screen: [id] stays the same while it moves, and [at] is its place among all cards. */
private class Seen(val id: Int, val at: Int, val card: InsightCard)

/** Recognizes the cards after a change, because two of them can be the same kind. */
private class CardIds {
    private var known = emptyList<Pair<Int, InsightCard>>()
    private var next = 0

    fun of(cards: List<InsightCard>): List<Int> {
        val left = known.toMutableList()
        val ids = arrayOfNulls<Int>(cards.size)
        fun match(same: (InsightCard, InsightCard) -> Boolean) = cards.forEachIndexed { i, card ->
            if (ids[i] == null) left.find { same(it.second, card) }?.let { ids[i] = it.first; left -= it }
        }
        match { a, b -> a.copy(collapsed = b.collapsed) == b }
        match { a, b -> a.type == b.type }
        return ids.map { it ?: next++ }.also { known = it.zip(cards) }
    }
}

/** Where the cards are drawn, on their way to where they belong, and the one that is held. */
private class CardMotion(private val scope: CoroutineScope) {
    /** Where each card belongs, from the last layout. */
    var targets: Map<Int, Rect> = emptyMap()
    private var from: Map<Int, Offset> = emptyMap()
    private var way by mutableFloatStateOf(1f)
    private var moving: Job? = null
    var held by mutableStateOf<Int?>(null)
    /** The upper left corner of the held one. */
    var at by mutableStateOf(Offset.Zero)

    fun place(id: Int): Offset? = if (id == held) at else targets[id]?.topLeft?.let { to -> from[id]?.let { lerp(it, to, way) } ?: to }
    fun place(id: Int, to: Offset): Offset = if (id == held) at else from[id]?.let { lerp(it, to, way) } ?: to
    /** A card that wasn't there before fades in. */
    fun alpha(id: Int): Float = if (from.isEmpty() || id in from) 1f else way.coerceIn(0f, 1f)

    /** The held one glides back from where it was let go. */
    fun release() {
        glide()
        held = null
    }

    /** Everything glides from where it is now to where it will belong after a change. */
    fun glide() {
        from = targets.keys.associateWith { place(it)!! }
        way = 0f
        moving?.cancel()
        moving = scope.launch { animate(0f, 1f, animationSpec = spring(0.82f, 420f)) { v, _ -> way = v } }
    }
}

/**
 * All cards that say something about the chosen time, in their order. Two small ones in a row share a
 * line. When one of them opens or closes, the cards glide to their new places. While [editing], each
 * has a button to remove it, and holding one anywhere picks it up. The hold that began the editing can
 * go right on to move its card. [scroll] follows a card that is held at the edge of the screen.
 */
@Composable
fun Cards(
    cards: List<InsightCard>, data: CardData, go: CardLinks, withFixed: MutableState<Boolean>, onPeriod: (Period) -> Unit, onAccount: (Account) -> Unit, actions: CardActions,
    editing: Boolean = false, scroll: ScrollState? = null,
) {
    val ids = remember { CardIds() }
    val scope = rememberCoroutineScope()
    val motion = remember { CardMotion(scope) }
    val all = remember(cards) { ids.of(cards).mapIndexed { i, id -> Seen(id, i, cards[i]) } }
    val here = all.filter { it.card.kind?.fits(data.span) == true }
    var order by remember(here.map { it.id to it.card }) { mutableStateOf(here.map { it.id }) }
    val seen = order.mapNotNull { id -> here.find { it.id == id } }
    // Cards that came, went or were moved by something else than a finger.
    val before = remember { arrayOf(order) }
    if (before[0] != order) { before[0] = order; if (motion.targets.isNotEmpty()) motion.glide() }

    /** Cards that don't show for this time keep their places among the others. */
    fun save() {
        if (order == here.map { it.id }) return
        val moved = order.iterator()
        val shown = here.map { it.id }.toSet()
        val byId = all.associateBy { it.id }
        actions.order(all.map { if (it.id in shown) byId.getValue(moved.next()).card else it.card })
    }
    fun move(id: Int, by: Int) { order = order.toMutableList().apply { val i = indexOf(id); removeAt(i); add(i + by, id) }; save() }

    // The second of two that share a line.
    val second = BooleanArray(seen.size)
    for (i in 1 until seen.size) second[i] = seen[i].card.half && seen[i - 1].card.half && !second[i - 1]
    val places = seen.mapIndexed { i, s ->
        key(s.id) {
            val small = second[i] || second.getOrElse(i + 1) { false }
            CardPlace(small, s.card.isBare, glide(if (second[i]) 1f else 0f), glide(if (small) 0f else 1f), glide(if (second[i]) 1f else 0f))
        }
    }
    val shrunk by animateFloatAsState(if (editing) 0.97f else 1f, spring(0.8f, 400f), label = "editing")

    val haptics = LocalHapticFeedback.current
    val edits by rememberUpdatedState(editing)
    val now by rememberUpdatedState(seen)
    val drop by rememberUpdatedState(::save)
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val finger = remember { arrayOf(Offset.Zero) }
    fun drag(by: Offset) {
        val id = motion.held ?: return
        motion.at += by
        val size = motion.targets[id]?.size ?: return
        val own = Rect(motion.at, size)
        val i = order.indexOf(id)
        // A card makes room once the edge that comes toward it is past its middle, so tall and small ones both get by.
        fun passed(other: Int, later: Boolean): Boolean {
            val o = motion.targets[other] ?: return false
            val home = motion.targets.getValue(id)
            if (abs(o.top - home.top) < 1f && o.width < own.width * 1.2f && o.left != home.left) return if (later) own.center.x > o.center.x - own.width * 0.25f else own.center.x < o.center.x + own.width * 0.25f
            return if (later) own.bottom > o.center.y else own.top < o.center.y
        }
        val to = if (i < order.lastIndex && passed(order[i + 1], true) && motion.at.y >= motion.targets.getValue(id).top - 1f) i + 1
            else if (i > 0 && passed(order[i - 1], false) && motion.at.y <= motion.targets.getValue(id).top + 1f) i - 1
            else return
        order = order.toMutableList().apply { removeAt(i); add(to, id) }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    val dragging by rememberUpdatedState(::drag)
    if (scroll != null) LaunchedEffect(motion.held) {
        while (motion.held != null) {
            withFrameNanos {}
            val area = spot[0]?.takeIf { it.isAttached } ?: continue
            val y = area.positionInRoot().y + finger[0].y
            val height = area.findRootCoordinates().size.height
            val edge = height * 0.16f
            val pull = if (y < edge) y - edge else if (y > height - edge) y - (height - edge) else 0f
            if (pull != 0f) {
                val moved = scroll.scrollBy(pull * 0.12f)
                finger[0] += Offset(0f, moved)
                if (moved != 0f) dragging(Offset(0f, moved))
            }
        }
    }
    Layout({
        seen.forEachIndexed { i, s ->
            key(s.id) {
                val up = motion.held == s.id
                Box(
                    if (!editing) Modifier else Modifier.semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Move up") { move(s.id, -1); true }.takeIf { i > 0 },
                            CustomAccessibilityAction("Move down") { move(s.id, 1); true }.takeIf { i < seen.lastIndex },
                        )
                    }.then(if (up && s.card.isBare) Modifier.clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.background) else Modifier),
                    propagateMinConstraints = true,
                ) {
                    Card(s.card, data, go, withFixed, onPeriod, onAccount, s.at, actions, small = places[i].small, editing = editing)
                    if (editing) RemoveBadge(s.card, Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)) { actions.remove(s.at) }
                }
            }
        }
    }, Modifier.onPlaced { spot[0] = it }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            finger[0] = down.position
            val started = edits
            if (!(if (started) staysDown(down, viewConfiguration.longPressTimeoutMillis, viewConfiguration.touchSlop) else becomes(down.id) { edits })) return@awaitEachGesture
            val card = now.find { motion.targets[it.id]?.contains(down.position) == true } ?: return@awaitEachGesture
            motion.at = motion.place(card.id) ?: return@awaitEachGesture
            motion.held = card.id
            if (started) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    // Not from the change itself: the page may have scrolled under the finger.
                    val by = change.position - finger[0]
                    finger[0] = change.position
                    dragging(by)
                }
            } finally {
                motion.release()
                drop()
            }
        }
    }) { measurables, constraints ->
        val gap = 10.dp.roundToPx()
        val inner = constraints.maxWidth - 24.dp.roundToPx()
        val half = (inner - gap) / 2
        val widths = places.map { if (it.bare) constraints.maxWidth else half + ((inner - half) * it.width.value).roundToInt() }
        // Next to each other both are as high as the higher one. Only the small cards can say their height in advance.
        val heights = places.indices.map { i -> if (seen[i].card.canBeHalf && (places[i].small || places[i].beside.value > 0f || places.getOrNull(i + 1)?.beside?.value.let { it != null && it > 0f })) measurables[i].minIntrinsicHeight(widths[i]) else null }
        val placed = measurables.mapIndexed { i, m ->
            val own = heights[i]
            val above = heights.getOrNull(i - 1)
            val after = heights.getOrNull(i + 1)
            val height = if (own == null) null else maxOf(
                own, own + (((above ?: 0) - own) * places[i].beside.value).roundToInt(), own + (((after ?: 0) - own) * (places.getOrNull(i + 1)?.beside?.value ?: 0f)).roundToInt(),
            )
            m.measure(if (height == null) Constraints.fixedWidth(widths[i]) else Constraints.fixed(widths[i], height))
        }
        var y = 0
        var bottom = 0
        val tops = placed.mapIndexed { i, p ->
            y = bottom + ((y - bottom) * places[i].beside.value).roundToInt()
            bottom = maxOf(bottom, y + p.height + if (places[i].bare) 0 else gap)
            y
        }
        val corners = placed.indices.map { i ->
            val p = places[i]
            IntOffset(if (p.bare) 0 else 12.dp.roundToPx() + ((half + gap) * p.left.value).roundToInt(), if (p.bare) tops[i] else tops[i] + gap / 2)
        }
        motion.targets = placed.indices.associate { i -> seen[i].id to Rect(corners[i].toOffset(), Size(placed[i].width.toFloat(), placed[i].height.toFloat())) }
        layout(constraints.maxWidth, bottom) {
            for (i in placed.indices) {
                val id = seen[i].id
                val at = motion.place(id, corners[i].toOffset())
                val up = id == motion.held
                // On its way to another line, a card fades under the one that grows into its place, and comes back.
                val way = places[i].beside.value
                val passing = way > 0f && way < 1f && !up
                placed[i].placeWithLayer(at.x.roundToInt(), at.y.roundToInt(), if (up) 1f else if (passing) -1f else 0f) {
                    alpha = motion.alpha(id) * if (passing) abs(2 * way - 1) else 1f
                    if (up) {
                        shape = RoundedCornerShape(if (places[i].bare) 28.dp else 24.dp)
                        shadowElevation = 16.dp.toPx()
                    }
                    val size = if (up) 1.02f else shrunk
                    scaleX = size
                    scaleY = size
                }
            }
        }
    }
}

@Composable
private fun glide(to: Float): State<Float> = animateFloatAsState(to, spring(0.9f, 420f), label = "place")

/** Over the corner of the card, with more room for the finger than it shows. */
@Composable
private fun RemoveBadge(card: InsightCard, modifier: Modifier, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val name = card.kind?.title.orEmpty()
    Box(modifier) {
        Box(
            // On the black card of the ring, which is a little smaller than the place it has.
            (if (card.isBare && !card.collapsed) Modifier.offset(0.dp, (-4).dp) else if (card.isBare) Modifier.offset(0.dp, (-7).dp) else Modifier.offset((-16).dp, (-16).dp))
                .size(44.dp).clip(CircleShape).clickable(onClickLabel = "Remove $name", role = Role.Button, onClick = onRemove),
            Alignment.Center,
        ) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(scheme.background), Alignment.Center) {
                Box(Modifier.size(23.dp).clip(CircleShape).background(scheme.onSurface), Alignment.Center) { Glyph("minus", "Remove $name", size = 16.dp, tint = scheme.surface, gold = scheme.surface) }
            }
        }
    }
}

/** Whether the finger stays where it is for [time], before it moves on or lets go. */
private suspend fun AwaitPointerEventScope.staysDown(down: PointerInputChange, time: Long, slop: Float): Boolean = try {
    withTimeout(time) {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
            if (!change.pressed || (change.position - down.position).getDistance() > slop) break
        }
        false
    }
} catch (_: PointerEventTimeoutCancellationException) { true }

/** Whether [ready] turns true before the finger lets go. */
private suspend fun AwaitPointerEventScope.becomes(id: PointerId, ready: () -> Boolean): Boolean {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == id } ?: return false
        if (!change.pressed) return false
        if (ready()) return true
    }
}
