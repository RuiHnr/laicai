package de.laicai.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Account
import de.laicai.core.CardKind
import de.laicai.core.Category
import de.laicai.core.EntryFilter
import de.laicai.core.InsightCard
import de.laicai.core.Insights
import de.laicai.core.Money
import de.laicai.core.MonthSummary
import de.laicai.core.current
import de.laicai.core.nameOf
import java.time.YearMonth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where taps inside the cards lead. */
class CardLinks(
    val category: (Category, accounts: Set<String>, withFixed: Boolean) -> Unit,
    val list: (EntryFilter) -> Unit,
    val open: (String) -> Unit,
    val rename: (Account) -> Unit,
    val setLimit: () -> Unit,
    val editCategories: () -> Unit,
)

const val EDIT_CARDS = "Edit cards"

/** What can be done with the cards themselves, by their place. */
class CardActions(val options: (Int) -> Unit, val collapse: (Int) -> Unit, val edit: () -> Unit)

/** What the cards draw from, for one month and only some accounts. */
class CardData(val shown: Shown, val month: YearMonth, val only: Set<String>, val summary: MonthSummary, val history: List<MonthSummary>, val insights: Insights) {
    val isNow = month == YearMonth.now()
    /** Kept for later months, which have the limit as well. Null while only one account shows. */
    val limit: Long? = summary.limit?.takeIf { it > 0 }
}

@Composable
fun rememberCardData(shown: Shown, month: YearMonth, only: Set<String>): CardData {
    val now = YearMonth.now()
    // From the first transaction to now, and never fewer than fill a chart.
    val first = minOf(shown.overview.firstMonth ?: now, month, now.minusMonths(VISIBLE_MONTHS - 1L))
    val history = remember(shown, first, now, only) {
        generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= now }.map { shown.overview.summary(it, only) }.toList()
    }
    return remember(shown, month, only, history) { CardData(shown, month, only, shown.overview.summary(month, only), history, Insights(shown.overview, month, only)) }
}

/** The name in the list of cards. On screen, a card for one category has that category's name. */
val CardKind.title: String
    get() = when (this) {
        CardKind.RING -> "By category"
        CardKind.NET -> "Net summary"
        CardKind.AVERAGE -> "Average month"
        CardKind.PER_DAY -> "Left per day"
        CardKind.PACE -> "On track"
        CardKind.USUAL -> "More or less than usual"
        CardKind.CATEGORY -> "One category"
        CardKind.SHOPS -> "Top shops"
        CardKind.BIGGEST -> "Biggest purchases"
        CardKind.IN_OUT -> "In and out"
        CardKind.REGULAR -> "Regular payments"
        CardKind.PAID_BACK -> "Paid back by friends"
        CardKind.MONTHS -> "Months"
        CardKind.INCOME -> "Income"
        CardKind.ACCOUNTS -> "Accounts"
    }

/** What a card is set to, or null if there is nothing to choose. */
@Composable
fun InsightCard.option(): String? = when (kind) {
    CardKind.AVERAGE, CardKind.USUAL -> "$months months"
    CardKind.SHOPS -> if (year) "Year" else "Month"
    CardKind.CATEGORY -> categoryName(LocalLedger.current.current(category ?: Category.OTHER))
    else -> null
}

/** Half as wide as the others if there is another one next to it. Collapsed, each has a line of its own. */
private val InsightCard.half get() = !collapsed && canBeHalf
private val InsightCard.canBeHalf get() = kind == CardKind.AVERAGE || kind == CardKind.PER_DAY || kind == CardKind.PAID_BACK

/** Where a card belongs in its line, moving there when a neighbor opens or closes. */
private class CardPlace(val small: Boolean, val bare: Boolean, val left: State<Float>, val width: State<Float>, val beside: State<Float>)

/** All cards in their order. Two small ones in a row share a line. When one of them opens or closes, the cards glide to their new places. */
@Composable
fun Cards(cards: List<InsightCard>, data: CardData, go: CardLinks, withFixed: MutableState<Boolean>, onMonth: (YearMonth) -> Unit, onAccount: (Account) -> Unit, actions: CardActions) {
    // The second of two that share a line.
    val second = BooleanArray(cards.size)
    for (i in 1 until cards.size) second[i] = cards[i].half && cards[i - 1].half && !second[i - 1]
    val places = cards.mapIndexed { i, card ->
        key(i, card.type) {
            val small = second[i] || second.getOrElse(i + 1) { false }
            CardPlace(small, card.kind == CardKind.RING, glide(if (second[i]) 1f else 0f), glide(if (small) 0f else 1f), glide(if (second[i]) 1f else 0f))
        }
    }
    Layout({
        cards.forEachIndexed { i, card ->
            key(i, card.type) { Box(propagateMinConstraints = true) { Card(card, data, go, withFixed, onMonth, onAccount, i, actions, small = places[i].small) } }
        }
    }) { measurables, constraints ->
        val gap = 10.dp.roundToPx()
        val inner = constraints.maxWidth - 24.dp.roundToPx()
        val half = (inner - gap) / 2
        val widths = places.map { if (it.bare) constraints.maxWidth else half + ((inner - half) * it.width.value).roundToInt() }
        // Next to each other both are as high as the higher one. Only the small cards can say their height in advance.
        val heights = places.indices.map { i -> if (cards[i].canBeHalf && (places[i].small || places[i].beside.value > 0f || places.getOrNull(i + 1)?.beside?.value.let { it != null && it > 0f })) measurables[i].minIntrinsicHeight(widths[i]) else null }
        val placed = measurables.mapIndexed { i, m ->
            val own = heights[i]
            val before = heights.getOrNull(i - 1)
            val after = heights.getOrNull(i + 1)
            val height = if (own == null) null else maxOf(
                own, own + (((before ?: 0) - own) * places[i].beside.value).roundToInt(), own + (((after ?: 0) - own) * (places.getOrNull(i + 1)?.beside?.value ?: 0f)).roundToInt(),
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
        layout(constraints.maxWidth, bottom) {
            for (i in placed.indices) {
                val p = places[i]
                val x = if (p.bare) 0 else 12.dp.roundToPx() + ((half + gap) * p.left.value).roundToInt()
                val top = if (p.bare) tops[i] else tops[i] + gap / 2
                // On its way to another line, a card fades under the one that grows into its place, and comes back.
                val way = p.beside.value
                if (way > 0f && way < 1f) placed[i].placeWithLayer(x, top, -1f) { alpha = abs(2 * way - 1) } else placed[i].place(x, top)
            }
        }
    }
}

@Composable
private fun glide(to: Float): State<Float> = animateFloatAsState(to, spring(0.9f, 420f), label = "place")

/** Without [actions] it is only a preview, with room for a button in its corner. */
@Composable
fun Card(
    card: InsightCard, data: CardData, go: CardLinks, withFixed: MutableState<Boolean>, onMonth: (YearMonth) -> Unit, onAccount: (Account) -> Unit, place: Int, actions: CardActions?,
    modifier: Modifier = Modifier, small: Boolean = false,
) {
    val kind = card.kind ?: return
    val category = LocalLedger.current.current(card.category ?: Category.OTHER)
    val name = if (kind == CardKind.CATEGORY) categoryName(category) else if (kind == CardKind.PAID_BACK && small) "Paid back" else kind.title
    val toggle: (() -> Unit)? = actions?.let { { it.collapse(place) } }
    val edit = { actions?.edit?.invoke(); Unit }
    val brief = { card.brief(category, data) }
    if (kind == CardKind.RING) return AnimatedContent(
        card.collapsed, modifier, { (fadeIn(tween(220, 60)) togetherWith fadeOut(tween(120))).using(SizeTransform { _, _ -> spring(0.9f, 420f) }) }, Alignment.TopCenter, "ring",
    ) { closed ->
        if (closed) Block(name, Modifier.padding(horizontal = 12.dp, vertical = 5.dp), null, edit, toggle, open = false, brief = brief) {}
        else RingCard(data, go, withFixed, toggle, edit, Modifier)
    }
    val change: (@Composable () -> Unit)? = if (actions == null) null else card.option()?.let { { OptionChip(if (kind == CardKind.CATEGORY) "Change" else it) { actions.options(place) } } }
    val total = if (actions == null) null else when (kind) {
        CardKind.INCOME -> data.summary.received.takeIf { it > 0 }
        CardKind.ACCOUNTS -> data.shown.ledger.accounts.mapNotNull { it.balance }.takeIf { it.size > 1 }?.sum()
        else -> null
    }
    val hold = LocalHold.current
    val open: (() -> Unit)? = when (kind) {
        CardKind.PAID_BACK -> ({ go.list(EntryFilter(accounts = data.only, mergedOnly = true)) })
        CardKind.PER_DAY -> go.setLimit.takeIf { data.only.isEmpty() }
        CardKind.CATEGORY -> ({ go.category(category, data.only, true) })
        else -> null
    }
    Block(name, modifier, open, edit, toggle, change.takeIf { !small }, change.takeIf { small }, total, !card.collapsed, brief) {
        when (kind) {
            CardKind.NET -> Net(data, go)
            CardKind.AVERAGE -> Average(card.months, data)
            CardKind.PER_DAY -> PerDay(data)
            CardKind.PACE -> OnTrack(data)
            CardKind.USUAL -> Usual(card.months, data, go)
            CardKind.CATEGORY -> MonthBars(categoryName(category) + " by month", remember(data, category) { data.history.map { MonthBar(it.month, listOf(data.insights.inCategory(category, it.month))) } }, data.month, onMonth, inset, onHold = { hold(Held.OfCategory(category, it, data.only)) })
            CardKind.SHOPS -> Shops(card.year, data, go)
            CardKind.BIGGEST -> Biggest(data, go)
            CardKind.IN_OUT -> InOut(data, onMonth)
            CardKind.REGULAR -> RegularPayments(data, go)
            CardKind.PAID_BACK -> PaidBack(data)
            CardKind.MONTHS -> MonthBars("Spending by month", remember(data) { data.history.map { MonthBar(it.month, listOf(it.spent)) } }, data.month, onMonth, inset, data.limit, onHold = { hold(Held.Month(it, data.only)) })
            CardKind.INCOME -> if (data.summary.received > 0) CategoryRows(data.summary.receivedByCategory, data.summary.received, { data.summary.parts(it, true) }, inCard = true, onHold = { hold(Held.OfCategory(it, data.month, data.only)) }) { go.category(it, data.only, true) } else Quiet("Nothing received in ${data.month.label()}.")
            CardKind.ACCOUNTS -> Accounts(data, go, onAccount)
            CardKind.RING -> Unit
        }
    }
}

private val inset = Modifier.padding(horizontal = 16.dp)

/**
 * What a collapsed card still says next to its name, in the same words as the open one. Null if there
 * is nothing to say yet.
 */
private fun InsightCard.brief(category: Category, data: CardData): String? {
    val s = data.summary
    val limit = data.limit
    return when (kind) {
        CardKind.RING, CardKind.MONTHS -> Money.rounded(s.spent)
        CardKind.AVERAGE -> data.insights.average(months)?.let { Money.rounded(it) }
        CardKind.PER_DAY -> if (limit == null) null else (limit - s.spent).let { Money.rounded(if (data.isNow) maxOf(it, 0) / data.insights.daysLeft else it) }
        CardKind.PACE -> data.insights.pace().let { Money.rounded(it.end ?: it.soFar.last()) }
        CardKind.USUAL -> if (data.insights.average(months) == null) null else Money.rounded(data.insights.aboveAverage(months), sign = true)
        CardKind.CATEGORY -> Money.rounded(data.insights.inCategory(category, data.month))
        CardKind.SHOPS -> data.insights.shops(year).firstOrNull()?.latest?.title
        CardKind.BIGGEST -> data.insights.biggest().firstOrNull()?.let { Money.rounded(-it.net) }
        CardKind.NET, CardKind.IN_OUT -> Money.rounded(s.net, sign = true)
        CardKind.REGULAR -> data.insights.regular().takeIf { it.isNotEmpty() }?.let { list -> Money.rounded(list.sumOf { it.amount }) }
        CardKind.PAID_BACK -> Money.rounded(data.insights.paidBack().first)
        CardKind.INCOME -> Money.rounded(s.received)
        CardKind.ACCOUNTS -> data.shown.ledger.accounts.mapNotNull { it.balance }.takeIf { it.isNotEmpty() }?.let { Money.rounded(it.sum()) }
        null -> null
    }
}

/**
 * The gray block most cards are drawn in. Its title opens and closes it with [onToggle], and holding
 * any part that has no details of its own is [onEdit]. [side] goes next to the title and [foot] below
 * everything. Unless it is [open], only the title shows, and [brief] takes the place of [side].
 */
@Composable
private fun Block(
    title: String, modifier: Modifier, onClick: (() -> Unit)?, onEdit: () -> Unit, onToggle: (() -> Unit)?, side: (@Composable () -> Unit)? = null, foot: (@Composable () -> Unit)? = null,
    total: Long? = null, open: Boolean = true, brief: () -> String? = { null }, content: @Composable ColumnScope.() -> Unit,
) {
    val strong = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
    val top by animateDpAsState(if (open) 4.dp else 0.dp, label = "top")
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onToggle == null) Modifier else if (onClick != null && open) Modifier.combinedClickable(onLongClickLabel = EDIT_CARDS, onLongClick = onEdit, onClick = onClick) else Modifier.holdable(onEdit, EDIT_CARDS)),
    ) {
        Row(
            Modifier.fillMaxWidth().then(if (onToggle != null) Modifier.toggles(title, open, onEdit, onToggle) else Modifier)
                .heightIn(min = 52.dp).padding(start = 16.dp, end = if (foot != null) 10.dp else 14.dp).padding(top = top),
            Arrangement.spacedBy(if (foot != null) 4.dp else 8.dp), Alignment.CenterVertically,
        ) {
            FittingText(title, LocalContentColor.current, strong, Modifier.weight(1f))
            AnimatedContent(open, transitionSpec = { fadeIn(tween(200, 80)) togetherWith fadeOut(tween(100)) using null }, contentAlignment = Alignment.CenterEnd, label = "side") { opened ->
                if (opened) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    side?.invoke()
                    if (total != null) Amount(total, style = strong)
                } else brief()?.let { Text(it, Modifier.widthIn(max = 180.dp), style = strong, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (onToggle != null) ToggleArrow(open)
        }
        AnimatedVisibility(
            open, if (foot != null) Modifier.weight(1f) else Modifier,
            enter = expandVertically(spring(0.9f, 420f), Alignment.Top) + fadeIn(tween(220, 60)), exit = shrinkVertically(spring(0.95f, 420f), Alignment.Top) + fadeOut(tween(140)),
        ) {
            Column(if (foot != null) Modifier.fillMaxHeight() else Modifier) {
                content()
                if (foot != null) { Spacer(Modifier.weight(1f)); Box(Modifier.padding(start = 12.dp, bottom = 4.dp)) { foot() } }
                else Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun Modifier.toggles(name: String, open: Boolean, onEdit: () -> Unit, onToggle: () -> Unit) =
    combinedClickable(onClickLabel = if (open) "Collapse $name" else "Expand $name", role = Role.Button, onLongClickLabel = EDIT_CARDS, onLongClick = onEdit, onClick = onToggle)
        .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }

@Composable
private fun ToggleArrow(open: Boolean) {
    val turn by animateFloatAsState(if (open) 180f else 0f, bouncy(), label = "arrow")
    Glyph("chevron-down", modifier = Modifier.rotate(turn), size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun OptionChip(text: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(12.dp)).background(scheme.background).clickable(onClickLabel = "Change", role = Role.Button, onClick = onClick)
            .padding(11.dp, 6.dp),
    ) { Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The card's one large number. */
@Composable
private fun Headline(text: String, color: Color = Color.Unspecified) = Text(
    text, inset, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
)

/** Smaller words below it, with [strong] in front in a color of its own. */
@Composable
private fun Quiet(text: String, strong: String? = null, color: Color = Color.Unspecified) = Text(
    buildAnnotatedString {
        if (strong != null) withStyle(SpanStyle(color, fontWeight = FontWeight.Medium)) { append(strong) }
        append(text)
    },
    inset, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun NoEarlierMonth() = Quiet("There is no full month before this one to compare with.")

@Composable
private fun RingCard(data: CardData, go: CardLinks, fixed: MutableState<Boolean>, onToggle: (() -> Unit)?, onEdit: () -> Unit, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    var withFixed by fixed
    val summary = data.summary
    val split = if (withFixed) summary.byCategory else summary.spentByCategory
    val total = split.sumOf { it.second }
    val onCategory = { c: Category -> go.category(c, data.only, withFixed) }
    val hold = LocalHold.current
    val onHold = { c: Category -> hold(Held.OfCategory(c, data.month, data.only, withFixed)) }
    // The limit doesn't cover fixed costs, so with them the ring shows only the split.
    val shown = summary.copy(spent = total, spentByCategory = split, limit = summary.limit.takeIf { !withFixed })
    MonthBlock(shown, null, onCategory, Modifier.padding(12.dp, 8.dp), { hold(Held.Month(data.month, data.only)) }, onHold, onEdit) {
        if (onToggle != null) {
            GlyphButton("tag", "Edit categories", go.editCategories, Modifier.align(Alignment.TopStart), tint = Color.White)
            GlyphButton("chevron-down", "Collapse ${CardKind.RING.title}", onToggle, Modifier.align(Alignment.TopEnd).rotate(180f), tint = Color.White)
        }
    }
    CategoryRows(split, total, { summary.parts(it, withFixed) }, onHold = onHold, onCategory = onCategory)
    if (summary.fixed > 0) Row(
        Modifier.padding(12.dp, 10.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Switch) { withFixed = !withFixed }.padding(16.dp, 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Glyph("lock")
        Text("Fixed costs", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Amount(summary.fixed, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
        CoinSwitch(withFixed, { withFixed = it })
    }
}

/** Income minus spending as a small sum, each line with a bar next to the largest one. */
@Composable
private fun Net(data: CardData, go: CardLinks) {
    val hold = LocalHold.current
    val scheme = MaterialTheme.colorScheme
    val colors = LocalLaicaiColors.current
    val s = data.summary
    val only = data.only
    if (s.received == 0L && s.spent == 0L && s.fixed == 0L) return Quiet("Nothing received or spent in ${data.month.label()}.")
    Headline(Money.format(s.net, sign = true), if (s.net < 0) scheme.error else if (s.net > 0) colors.goodText else Color.Unspecified)
    Quiet(if (s.net < 0) "more spent than received" else if (data.isNow) "left of your income so far" else "left of your income in ${data.month.label()}")
    Spacer(Modifier.height(6.dp))
    val most = maxOf(s.received, s.spent, s.fixed, 1).toFloat()
    @Composable
    fun line(name: String, icon: String, color: Color, cents: Long, held: Held, filter: EntryFilter) =
        // The sheets for income and fixed costs always count all accounts.
        CardRow({ Badge(icon, color, size = 38.dp) }, name, Money.format(cents, sign = true), { go.list(filter) }, { hold(if (only.isEmpty()) held else Held.Month(data.month, only)) }, valueWidth = 100.dp) {
            ShareBar(abs(cents) / most, color)
        }
    line("Received", "coins", colors.good, s.received, Held.Income(data.month), EntryFilter(accounts = only, direction = EntryFilter.Direction.RECEIVED))
    line("Spent", "wallet", scheme.onSurface, -s.spent, Held.Month(data.month), EntryFilter(accounts = only, direction = EntryFilter.Direction.SPENT, fixed = false))
    if (s.fixed > 0) line("Fixed costs", "lock", scheme.onSurfaceVariant, -s.fixed, Held.Fixed(data.month), EntryFilter(accounts = only, fixed = true))
}

@Composable
private fun Average(months: Int, data: CardData) {
    val average = remember(data, months) { data.insights.average(months) } ?: return NoEarlierMonth()
    val more = remember(data, months) { data.insights.aboveAverage(months) }
    val colors = LocalLaicaiColors.current
    Headline(Money.rounded(average))
    val where = if (data.isNow) "than usual by today" else "in ${data.month.label()}"
    if (abs(more) < 100) Quiet(if (data.isNow) "This month is just as usual" else "Just as much in ${data.month.label()}")
    else Quiet(" $where", "${Money.rounded(abs(more))} ${if (more > 0) "more" else "less"}", if (more > 0) MaterialTheme.colorScheme.error else colors.goodText)
}

@Composable
private fun PerDay(data: CardData) {
    val good = LocalLaicaiColors.current.goodText
    val bad = MaterialTheme.colorScheme.error
    val left = data.limit?.minus(data.summary.spent)
    if (left == null) return Quiet(if (data.only.isEmpty()) "Set a monthly limit to see this." else "Your limit is for all accounts together.")
    val days = data.insights.daysLeft
    if (!data.isNow) { Headline(Money.rounded(abs(left)), if (left > 0) good else bad); Quiet("${if (left > 0) "under" else "over"} your limit in ${data.month.label()}") }
    else if (left <= 0) { Headline(Money.rounded(0), bad); Quiet(if (left == 0L) "Your limit is reached" else "You're ${Money.rounded(-left)} over your limit") }
    else { Headline(Money.rounded(left / days), good); Quiet(if (days == 1) "${Money.rounded(left)} for today" else "${Money.rounded(left)} for $days days") }
}

@Composable
private fun PaidBack(data: CardData) {
    val (cents, bills) = remember(data) { data.insights.paidBack() }
    Headline(Money.rounded(cents))
    Quiet(if (bills == 0) "on bills in ${data.month.label()}" else "on ${if (bills == 1) "1 shared bill" else "$bills shared bills"}, taken off your spending")
}

@Composable
private fun OnTrack(data: CardData) {
    val pace = remember(data) { data.insights.pace() }
    val scheme = MaterialTheme.colorScheme
    val limit = data.limit
    val end = pace.end
    val spent = pace.soFar.last()
    val over = limit != null && (end ?: spent) >= limit
    Headline(Money.rounded(end ?: spent), if (over) scheme.error else Color.Unspecified)
    val about = if (end == null) "spent so far" else if (data.isNow) "expected by ${data.month.atEndOfMonth().long().substringBeforeLast(' ')}" else "spent in ${data.month.label()}"
    if (limit == null) Quiet(about)
    else ((end ?: spent) - limit).let { d -> Quiet(", $about", if (d == 0L) "Right at your limit" else "${Money.rounded(abs(d))} ${if (d > 0) "over" else "under"} your limit", if (d >= 0) scheme.error else LocalLaicaiColors.current.goodText) }

    val line = if (over) scheme.error else scheme.onSurface
    val quiet = quiet()
    val gold = scheme.onSurface.gold()
    val card = scheme.surfaceVariant
    val days = data.month.lengthOfMonth()
    val spoken = "Spending day by day" + if (pace.usual.isNotEmpty()) ", next to a usual month that ends at ${Money.rounded(pace.usual.last())}" else ""
    Canvas(inset.padding(top = 14.dp, bottom = 4.dp).fillMaxWidth().height(130.dp).semantics { contentDescription = spoken }) {
        val top = maxOf(end ?: 0, pace.usual.lastOrNull() ?: 0, spent, limit ?: 0, 1) * 1.06f
        fun at(day: Int, cents: Long) = Offset(size.width * day / days, size.height * (1 - cents.coerceAtLeast(0) / top))
        fun path(values: List<Long>) = Path().apply { values.forEachIndexed { d, cents -> at(d, cents).let { if (d == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
        val wide = 3.5.dp.toPx()
        drawLine(quiet, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        if (limit != null) drawLine(gold, at(0, limit), at(days, limit), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
        if (pace.usual.isNotEmpty()) drawPath(path(pace.usual), quiet, style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val today = at(pace.soFar.lastIndex, spent)
        if (end != null && data.isNow) drawLine(line, today, at(days, end), wide * 0.8f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.1f, wide * 2)))
        drawPath(path(pace.soFar), line, style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(card, 8.dp.toPx(), today)
        drawCircle(line, 6.dp.toPx(), today)
    }
    Legend(listOfNotNull(line to data.month.label(), (quiet to "Usual month").takeIf { pace.usual.isNotEmpty() }), "Limit".takeIf { limit != null })
}

/** Says which line is which; [dashed] names the dashed one. */
@Composable
private fun Legend(items: List<Pair<Color, String>>, dashed: String? = null) = FlowRow(inset.padding(top = 8.dp), Arrangement.spacedBy(16.dp)) {
    val gold = MaterialTheme.colorScheme.onSurface.gold()
    for ((color, name) in items + listOfNotNull(dashed?.let { gold to it })) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp, 4.dp)) {
            if (name == dashed) drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(size.width * 0.4f, size.width * 0.2f)))
            else drawLine(color, Offset(center.y, center.y), Offset(size.width - center.y, center.y), size.height, StrokeCap.Round)
        }
        Text(name, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Usual(months: Int, data: CardData, go: CardLinks) {
    val hold = LocalHold.current
    val list = remember(data, months) { data.insights.unusual(months) }
    if (remember(data, months) { data.insights.average(months) } == null) return NoEarlierMonth()
    if (list.isEmpty()) return Quiet("Everything is about the same as usual.")
    val most = list.maxOf { abs(it.more) }
    for (u in list) CardRow({ CategoryBadge(u.category, size = 38.dp, label = null) }, categoryName(u.category), Money.rounded(u.more, sign = true), { go.category(u.category, data.only, false) }, { hold(Held.OfCategory(u.category, data.month, data.only, withFixed = false)) }) {
        ShareBar(abs(u.more).toFloat() / most, if (u.more > 0) LocalLaicaiColors.current.bad else LocalLaicaiColors.current.good, track = false)
    }
    if (data.isNow) Quiet("Compared up to the same day of the month")
}

@Composable
private fun Shops(year: Boolean, data: CardData, go: CardLinks) {
    val hold = LocalHold.current
    val list = remember(data, year) { data.insights.shops(year) }
    if (list.isEmpty()) return Quiet("Nothing spent yet.")
    for (s in list) CardRow({ EntryBadge(s.latest, 38.dp) }, s.latest.title, Money.rounded(s.spent), { go.list(EntryFilter(query = s.latest.title, accounts = data.only)) }, { hold(Held.Transaction(s.latest.tx.id)) }, "${s.times}×") {
        ShareBar(s.spent.toFloat() / list.first().spent, categoryColor(s.latest.category))
    }
}

@Composable
private fun Biggest(data: CardData, go: CardLinks) {
    val hold = LocalHold.current
    val list = remember(data) { data.insights.biggest() }
    if (list.isEmpty()) return Quiet("Nothing spent yet.")
    for (e in list) CardRow({ EntryBadge(e, 38.dp) }, e.title, Money.format(-e.net), { go.open(e.tx.id) }, { hold(Held.Transaction(e.tx.id)) }) { Note(e.tx.date.inRow()) }
}

@Composable
private fun InOut(data: CardData, onMonth: (YearMonth) -> Unit) {
    val hold = LocalHold.current
    val colors = LocalLaicaiColors.current
    val s = data.summary
    val left = s.net
    Headline(Money.rounded(left, sign = true), if (left < 0) MaterialTheme.colorScheme.error else colors.goodText)
    Quiet((if (left < 0) "more spent than received" else "left over") + (if (data.isNow) " so far" else "") + ", fixed costs included")
    val both = listOf(colors.good, MaterialTheme.colorScheme.onSurface)
    MonthBars("In and out by month", remember(data) { data.history.map { MonthBar(it.month, listOf(it.received, it.spent + it.fixed)) } }, data.month, onMonth, inset.padding(top = 12.dp), colors = both, names = listOf("in", "out"), onHold = { hold(Held.Month(it, data.only)) })
    Legend(listOf(both[0] to "In", both[1] to "Out"))
}

@Composable
private fun RegularPayments(data: CardData, go: CardLinks) {
    val hold = LocalHold.current
    val list = remember(data) { data.insights.regular() }
    if (list.isEmpty()) return Quiet("Payments show here once they came three months in a row. What you mark as a fixed cost shows right away.")
    val sum = list.sumOf { it.amount }
    Headline(Money.format(sum))
    Quiet("a month, about ${Money.rounded(sum * 12)} a year")
    Spacer(Modifier.height(6.dp))
    for (r in list) CardRow({ EntryBadge(r.latest, 38.dp) }, r.latest.title, Money.format(r.amount), { go.list(EntryFilter(query = r.latest.title, accounts = data.only)) }, { hold(Held.Transaction(r.latest.tx.id)) }) {
        val change = r.change
        if (change != null) {
            val (more, since) = change
            Note("${Money.format(abs(more))} ${if (more > 0) "more" else "less"} since ${since.label()}", if (more > 0) MaterialTheme.colorScheme.error else LocalLaicaiColors.current.goodText)
        } else {
            val day = r.latest.tx.date
            Note(if (r.due) "Expected around ${data.month.atDay(minOf(day.dayOfMonth, data.month.lengthOfMonth())).short()}" else day.inRow())
        }
    }
}

@Composable
private fun Accounts(data: CardData, go: CardLinks, onAccount: (Account) -> Unit) {
    val accounts = data.shown.ledger.accounts
    if (accounts.isEmpty()) return Quiet("No accounts yet.")
    for (a in accounts) Row(
        Modifier.fillMaxWidth().alpha(if (data.only.isEmpty() || a.id in data.only) 1f else 0.4f).holdToRename({ onAccount(a) }) { go.rename(a) }.heightIn(min = 54.dp).padding(16.dp, 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        AccountLogo(a.kind, size = 38.dp)
        Text(accounts.nameOf(a), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        a.balance?.let { Amount(it, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)) } ?: Text("No balance", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A line in a card: a badge, a name with [below] under it, and an amount. A [valueWidth] keeps the bars of all lines equally long. */
@Composable
private fun CardRow(badge: @Composable () -> Unit, name: String, value: String, onClick: () -> Unit, onHold: () -> Unit, extra: String? = null, valueWidth: Dp = Dp.Unspecified, below: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().combinedClickable(onLongClickLabel = MORE, onLongClick = onHold, onClick = onClick).heightIn(min = 54.dp).padding(16.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    badge()
    Column(Modifier.weight(1f)) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        below()
    }
    if (extra != null) Text(extra, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    Text(value, Modifier.widthIn(min = valueWidth), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.End, maxLines = 1, softWrap = false)
}

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = color)

@Composable
private fun ShareBar(share: Float, color: Color, track: Boolean = true) {
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).clip(shape).background(if (track) quiet().copy(alpha = 0.45f) else Color.Transparent)) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0.02f, 1f)).fillMaxHeight().clip(shape).background(color))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardOptions(card: InsightCard, onChange: (InsightCard) -> Unit, onEditCategories: () -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { CardChoices(card, onChange, onEditCategories, onClose) }

/** What a card can be set to. A category stays open after a tap, so that a subcategory can follow. */
@Composable
fun CardChoices(card: InsightCard, onChange: (InsightCard) -> Unit, onEditCategories: () -> Unit, onClose: () -> Unit) =
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        val kind = card.kind ?: return@Column
        val scope = rememberCoroutineScope()
        // The highlight arrives before the sheet closes.
        fun choose(next: InsightCard) { onChange(next); scope.launch { delay(350); onClose() } }
        Text(kind.title, Modifier.padding(20.dp, 0.dp, 20.dp, 10.dp), style = MaterialTheme.typography.titleLarge)
        when (kind) {
            CardKind.AVERAGE, CardKind.USUAL -> {
                Text("How many months count as usual?", Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Choice(InsightCard.MONTHS.map { "$it" to it }, card.months) { choose(card.copy(months = it)) }
            }
            CardKind.SHOPS -> Choice(listOf("Month" to false, "Year" to true), card.year) { choose(card.copy(year = it)) }
            CardKind.CATEGORY -> {
                CategoryPicker(LocalLedger.current.current(card.category ?: Category.OTHER), { onEditCategories() }) { onChange(card.copy(category = it)) }
                BigButton("Done", "check", onClose)
            }
            else -> Unit
        }
    }
