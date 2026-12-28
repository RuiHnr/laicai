package de.laicai.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Account
import de.laicai.core.CardKind
import de.laicai.core.InsightCard
import de.laicai.core.Money
import de.laicai.core.Period
import de.laicai.core.Span
import de.laicai.core.cards
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** Your cards for one month, one year or everything and, if you chose one, one account. While [editing], they stay as they are, to be moved, removed and added to. */
@Composable
fun InsightsScreen(
    shown: Shown, padding: PaddingValues, period: Period, onPeriod: (Period) -> Unit, go: CardLinks,
    editing: Boolean, onEditing: (Boolean) -> Unit, onCards: (done: String?, List<InsightCard>) -> Unit, onAccounts: (List<Account>) -> Unit,
) {
    val accounts = shown.ledger.accounts
    // Empty means all of them. An account that is gone, for example after restoring a backup, doesn't count.
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val only = remember(accounts, picked) { picked.filter { id -> accounts.any { it.id == id } }.toSet() }
    fun pick(account: Account) { picked = if (account.id in only) emptyList() else listOf(account.id) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val withFixed = rememberSaveable { mutableStateOf(false) }
    // Which card's options are open.
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    val data = rememberCardData(shown, period, only)
    val cards = shown.ledger.cards
    val month = { m: YearMonth -> onPeriod(period.copy(month = m)) }
    var adding by rememberSaveable { mutableStateOf(false) }
    fun replace(at: Int, card: InsightCard) = onCards(null, cards.mapIndexed { i, old -> if (i == at) card else old })
    val hold = LocalHold.current
    val pills = rememberScrollState()
    val slide = rememberMonthSlide(period)
    OnTapAgain { scroll.animateScrollTo(0) }
    // A new card goes to the end, so show it there.
    val count = remember { intArrayOf(cards.size) }
    LaunchedEffect(cards.size) {
        val more = cards.size > count[0]
        count[0] = cards.size
        if (more && editing) { withFrameNanos {}; scroll.animateScrollTo(scroll.maxValue) }
    }
    Page(bottom = padding.calculateBottomPadding()) { Column(Modifier.fillMaxSize().swipeMonths(slide, period, month).verticalScroll(scroll).padding(padding).padding(bottom = 24.dp)) {
        ScreenTitle(if (editing) EDIT_CARDS else "Insights") {
            if (!editing) TitleButton("pencil", EDIT_CARDS, { onEditing(true) })
            else {
                if (shown.ledger.insightCards != null) TitleButton("Reset") { onCards("Cards reset", InsightCard.START) }
                TitleButton("check", "Done", { onEditing(false) })
            }
        }
        if (accounts.size > 1) Row(Modifier.horizontalScroll(pills).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Pill(only.isEmpty(), { picked = emptyList() }, role = Role.RadioButton) { Text("All", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelLarge) }
            ReorderRow(accounts, 10.dp, onAccounts, pills) { a, tap -> Pill(a.id in only, { tap { pick(a) } }, role = Role.RadioButton) { AccountPillContent(accounts, a) } }
        }
        Choice(Span.entries.map { it.label to it }, period.span, height = 40.dp) { onPeriod(period.copy(span = it)) }
        PeriodSwitcher(period, month) { hold(Held.Month(period.month, only, period.span)) }
        // What an account changes is further up, so go there.
        Column(Modifier.slides(slide)) {
            Cards(
                cards, data, go, withFixed, onPeriod, { if (accounts.size > 1) { pick(it); scope.launch { scroll.animateScrollTo(0) } } },
                CardActions({ changing = it }, { replace(it, cards[it].copy(collapsed = !cards[it].collapsed)) }, { onEditing(true) }, { at -> onCards("Card removed", cards.filterIndexed { i, _ -> i != at }) }, { onCards(null, it) }),
                editing, scroll,
            )
            val away = cards.mapNotNull { it.kind }.filterNot { it.fits(period.span) }.map { it.title }
            if (away.isNotEmpty()) Text(
                "Only for a month: ${away.joinToString(", ")}.", Modifier.padding(24.dp, 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (editing || cards.isEmpty()) BigButton("Add a card", "plus", { onEditing(true); adding = true })
        PageEnd()
    } }
    if (adding) AddCard(shown, data, { adding = false }) { kind ->
        onCards("Card added", cards + InsightCard.of(kind))
        // Which category is the point of this card, so it asks right away.
        if (kind == CardKind.CATEGORY) changing = cards.size
    }
    changing?.let { i ->
        cards.getOrNull(i)?.let { card -> CardOptions(card, { replace(i, it) }, { changing = null; go.editCategories() }) { changing = null } }
    }
}

internal fun percent(part: Long, total: Long): String = ((part * 100 + total / 2) / total).let { if (it == 0L) "<1\u00a0%" else "$it\u00a0%" }

/** How many months fit next to each other. */
internal const val VISIBLE_MONTHS = 6
private val BARS = 150.dp
private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val januaryMonth = DateTimeFormatter.ofPattern("MMM\u00a0yy", Locale.ENGLISH)

/** One month or year of a chart, with a bar for each of [values]. */
class MonthBar(val period: Period, val values: List<Long>) {
    val month: YearMonth get() = period.month
}

/**
 * All months, oldest first. Swiping moves through them; a tap only chooses one, so the others stay
 * where they are. A single bar per month shows its amount, and turns red once it reaches [limit].
 * Several take their colors from [colors], and their names, for screen readers, from [names].
 */
@Composable
internal fun MonthBars(
    title: String, history: List<MonthBar>, selected: Period?, onPeriod: (Period) -> Unit, modifier: Modifier = Modifier,
    limit: Long? = null, colors: List<Color> = emptyList(), names: List<String> = emptyList(), onHold: (Period) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val quiet = quiet()
    val bad = LocalLaicaiColors.current.bad
    val chosen = history.indexOfFirst { it.period == selected }.let { if (it < 0) history.lastIndex else it }
    val end = (history.size - VISIBLE_MONTHS).coerceAtLeast(0)
    val list = rememberLazyListState(minOf(chosen, end))
    // The arrows at the top can choose a month that isn't in view.
    LaunchedEffect(chosen) {
        val from = list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > 0) 1 else 0
        if (chosen < from) list.animateScrollToItem(chosen)
        else if (chosen >= from + VISIBLE_MONTHS) list.animateScrollToItem(chosen - VISIBLE_MONTHS + 1)
    }
    // The highest bar in view fills the chart, so one expensive month long ago doesn't flatten the others.
    val top by remember(history, limit) {
        derivedStateOf {
            val from = list.firstVisibleItemIndex
            maxOf(history.subList(from.coerceAtMost(end), (from + VISIBLE_MONTHS + 1).coerceAtMost(history.size)).maxOf { it.values.max() }, limit ?: 0, 1)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 10.dp
        val width = (maxWidth - gap * (VISIBLE_MONTHS - 1)) / VISIBLE_MONTHS
        LazyRow(Modifier.fillMaxWidth().semantics { contentDescription = title }, list, horizontalArrangement = Arrangement.spacedBy(gap), flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start)) {
            items(history, key = { "${it.period}" }) { m ->
                // Without a chosen one, all of them count.
                val on = selected == null || m.period == selected
                val single = m.values.singleOrNull()
                val spoken = if (single != null) Money.format(single) else m.values.zip(names).joinToString(", ") { (cents, name) -> "$name ${Money.format(cents)}" }
                Column(
                    Modifier.width(width).combinedClickable(onClickLabel = if (m.period.span == Span.YEAR) "Show this year" else "Show this month", onLongClickLabel = MORE, onLongClick = { onHold(m.period) }) { onPeriod(m.period) }
                        .clearAndSetSemantics { contentDescription = "${m.period.label()}: $spoken"; this.selected = m.period == selected },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.height(BARS), Arrangement.spacedBy(2.dp), Alignment.Bottom) {
                        for ((i, cents) in m.values.withIndex()) {
                            val share by animateFloatAsState(cents.toFloat() / top, bouncy(200f), label = "bar")
                            val color = colors.getOrNull(i) ?: if (limit != null && cents >= limit) (if (on) bad else lerp(quiet, bad, 0.45f)) else if (on) scheme.primary else quiet
                            Box(
                                Modifier.weight(1f).fillMaxHeight(if (cents > 0) share.coerceIn(0f, 1f) else 0f)
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(color).drawBehind { if (on && single != null) barWaves(color) },
                            )
                        }
                    }
                    Text(
                        if (m.period.span == Span.YEAR) m.period.label() else m.month.format(if (m.month.monthValue == 1) januaryMonth else shortMonth), Modifier.padding(top = 9.dp),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = if (m.period == selected) FontWeight.Bold else null, maxLines = 1, softWrap = false,
                    )
                    if (single != null) FittingText(Money.rounded(single), if (on) scheme.onSurface else scheme.onSurfaceVariant, MaterialTheme.typography.labelSmall)
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = BARS), color = quiet)
        if (limit != null) Canvas(Modifier.fillMaxWidth().height(BARS).semantics { contentDescription = "Dashed line: your limit of ${Money.format(limit)}" }) {
            val y = size.height * (1 - limit.toFloat() / top)
            drawLine(scheme.onSurface.gold(), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
        }
    }
}

/** A gray for what is only there to compare with, visible on a card in light and dark. */
@Composable
internal fun quiet(): Color = lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, 0.2f)
