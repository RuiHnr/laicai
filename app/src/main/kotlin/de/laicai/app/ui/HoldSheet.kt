package de.laicai.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.Entry
import de.laicai.core.EntryFilter
import de.laicai.core.EntryKind
import de.laicai.core.Money
import de.laicai.core.Period
import de.laicai.core.Span
import de.laicai.core.categoryFacts
import de.laicai.core.fullNameOf
import de.laicai.core.merchantFacts
import de.laicai.core.monthFacts
import de.laicai.core.subcategories
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Something that was held down, to see more about it. */
sealed interface Held {
    data class Month(val month: YearMonth, val accounts: Set<String> = emptySet(), val span: Span = Span.MONTH) : Held
    data class OfCategory(val category: Category, val month: YearMonth = YearMonth.now(), val accounts: Set<String> = emptySet(), val withFixed: Boolean = true, val span: Span = Span.MONTH) : Held
    data class Transaction(val id: String) : Held
    /** Several selected ones, to sort them into a category together. */
    data class Several(val ids: List<String>) : Held
    data class Fixed(val month: YearMonth, val span: Span = Span.MONTH) : Held
    data class Income(val month: YearMonth, val span: Span = Span.MONTH) : Held
}

/** Shows more about what is held down. Anything on a screen can call it. */
val LocalHold = staticCompositionLocalOf<(Held) -> Unit> { {} }

/** Where the sheet can lead. */
interface HoldActions {
    fun open(id: String)
    fun list(filter: EntryFilter, month: YearMonth)
    fun insights(period: Period)
    fun setLimit()
    fun rename(id: String)
    fun merge(id: String)
    fun split(id: String)
    fun edit(category: Category)
    /** Something was done with all that is selected, so nothing needs to stay selected. */
    fun unselect()
}

/** Comes up from the bottom with a closer look at [held] and what can be done with it. [under] is the transaction that is open below, if any. */
@Composable
fun HoldSheet(held: Held?, shown: Shown, model: AppModel, under: String?, actions: HoldActions, onClose: () -> Unit) {
    // What it showed last stays while it slides away.
    val last = remember { arrayOfNulls<Held>(1) }
    if (held != null) last[0] = held
    val content = last[0] ?: return
    /** Every action leads somewhere else, so the sheet makes room for it. */
    fun leave(action: () -> Unit): () -> Unit = { onClose(); action() }
    BottomPanel(held != null, onClose) {
        key(content) {
            when (content) {
                is Held.Month -> MonthSheet(content, shown, actions, ::leave)
                is Held.OfCategory -> CategorySheet(content, shown, actions, ::leave)
                is Held.Transaction -> TransactionSheet(content.id, shown, model, under, actions, ::leave, onClose)
                is Held.Several -> SeveralSheet(content.ids, shown, model, actions, onClose)
                is Held.Fixed -> TotalSheet("Fixed costs", "lock", content.month, EntryFilter(fixed = true, span = content.span), shown, actions, ::leave)
                is Held.Income -> TotalSheet("Income", "coins", content.month, EntryFilter(direction = EntryFilter.Direction.RECEIVED, span = content.span), shown, actions, ::leave)
            }
        }
    }
}

/** Follows the finger down and closes when it is let go far enough. */
@Composable
private fun BottomPanel(open: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    /** 0 is open, 1 out of sight. */
    val place = remember { Animatable(1f) }
    var height by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(open) { place.animateTo(if (open) 0f else 1f, if (open) spring(0.82f, 380f) else spring(1f, 500f)) }
    BackHandler(open, onClose)
    if (!open && place.value >= 0.999f) return

    fun drag(y: Float): Float {
        val before = place.value
        val next = (before + y / height).coerceIn(0f, 1f)
        scope.launch { place.snapTo(next) }
        return (next - before) * height
    }
    fun release(velocity: Float) {
        if (velocity > 1200f || place.value > 0.3f) close() else scope.launch { place.animateTo(0f, spring(0.82f, 380f)) }
    }
    val follow = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y < 0 && place.value > 0f) Offset(0f, drag(available.y)) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y > 0) Offset(0f, drag(available.y)) else Offset.Zero
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (place.value <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val most = maxHeight * 0.86f
        Box(
            Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.45f * (1 - place.value).coerceIn(0f, 1f)) }
                .clickable(null, null, onClick = onClose).semantics { contentDescription = "Close" },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth().heightIn(max = most).onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
                .graphicsLayer { translationY = place.value * size.height }
                // Below the edge as well, for when the spring swings a little too far.
                .drawBehind { drawRect(scheme.background, Offset(0f, size.height / 2), size.copy(height = size.height)) }
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(scheme.background)
                // Touches between the buttons belong to the sheet and not to what is behind it.
                .clickable(null, null) {}.semantics { paneTitle = "More" }
                .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { release(it) }),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(scheme.surfaceContainerHighest))
            Column(Modifier.nestedScroll(follow).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 14.dp)) { content() }
        }
    }
}

@Composable
private fun MonthSheet(held: Held.Month, shown: Shown, actions: HoldActions, leave: (() -> Unit) -> () -> Unit) {
    val period = Period(held.month, held.span)
    val f = remember(shown, held) { shown.overview.monthFacts(period, held.accounts) }
    Head(period.label(), "Spent, without fixed costs", f.summary.spent) { Badge(if (f.soFar) "lantern" else "check", MaterialTheme.colorScheme.surfaceVariant, size = 52.dp) }
    Tiles {
        val left = f.summary.left
        if (left != null && f.soFar) {
            val perDay = f.leftPerDay
            if (perDay != null) Fact("Left per day", Money.format(perDay)) else if (left < 0) Fact("Over the limit", Money.format(-left)) else Fact("Left", Money.format(left))
        }
        f.perDay?.let { Fact(if (f.soFar) "Per day so far" else "Per day", Money.format(it)) }
        f.perMonth?.let { Fact("Average month", Money.format(it)) }
        f.before?.let { Fact(beforeLabel(period, f.soFar), Money.format(it)) }
    }
    Largest(f.largest.map { it to it.net }, actions, leave)
    Actions {
        Action("Show the transactions", "list", leave { actions.list(EntryFilter(accounts = held.accounts, fixed = false, span = held.span), held.month) })
        Action("Show in Insights", "chart-donut", leave { actions.insights(period) })
        if (f.soFar && held.span == Span.MONTH && held.accounts.isEmpty()) Action(if (f.summary.limit == null) "Set a limit" else "Change the limit of ${Money.format(f.summary.limit!!)}", "lantern", leave(actions::setLimit))
    }
}

@Composable
private fun CategorySheet(held: Held.OfCategory, shown: Shown, actions: HoldActions, leave: (() -> Unit) -> () -> Unit) {
    val period = Period(held.month, held.span)
    val f = remember(shown, held) { shown.overview.categoryFacts(held.category, period, held.accounts, held.withFixed) }
    val times = if (f.count == 1) "1 transaction" else "${f.count} transactions"
    Head(shown.ledger.fullNameOf(held.category), "${period.label()}, $times", f.amount) { CategoryBadge(held.category, size = 52.dp, label = null) }
    Tiles {
        f.before?.let { Fact(beforeLabel(period, f.soFar), Money.format(it)) }
        f.usual?.let { Fact("Usual month", Money.format(it)) }
        if (f.count > 1) Fact("On average", Money.format(f.amount / f.count))
    }
    Largest(f.largest, actions, leave)
    Actions {
        val filter = EntryFilter(accounts = held.accounts, categories = setOf(held.category), fixed = if (held.withFixed || held.category.isIncome) null else false, span = held.span)
        if (f.count > 0) Action("Show the transactions", "list", leave { actions.list(filter, held.month) })
        Action("Edit this category", "palette", leave { actions.edit(held.category) })
    }
}

@Composable
private fun TotalSheet(title: String, icon: String, month: YearMonth, filter: EntryFilter, shown: Shown, actions: HoldActions, leave: (() -> Unit) -> () -> Unit) {
    val period = Period(month, filter.span)
    val rows = remember(shown, month, filter) { shown.overview.visible.filter { it.month in period && filter.matches(it) }.sortedByDescending { abs(it.net) } }
    Head(title, period.label(), rows.sumOf { abs(it.net) }) { Badge(icon, MaterialTheme.colorScheme.surfaceVariant, size = 52.dp) }
    Largest(rows.take(6).map { it to it.net }, actions, leave)
    if (rows.isEmpty()) Text(if (filter.fixed == true) "Hold down your rent or a subscription to mark it as a fixed cost." else "Nothing yet.", Modifier.padding(20.dp, 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Actions { if (rows.isNotEmpty()) Action("Show all ${rows.size}", "list", leave { actions.list(filter, month) }) }
}

@Composable
private fun TransactionSheet(id: String, shown: Shown, model: AppModel, under: String?, actions: HoldActions, leave: (() -> Unit) -> () -> Unit, onClose: () -> Unit) {
    val e = shown.overview.entry(id) ?: return
    val shop = remember(shown, id) { shown.overview.merchantFacts(e) }
    Head(e.title, e.tx.date.long(), e.net, sign = e.kind == EntryKind.INCOME, amount = e.money()) { EntryBadge(e, 52.dp) }
    if (shop != null) Tiles {
        Fact("In total", Money.format(shop.total))
        Fact("On average", Money.format(shop.average))
        Fact("How often", "${shop.count} times")
    }
    val alone = e.partOf == null
    Tiles {
        if (under != id) Button("Open", "chevron-right", leave { actions.open(id) })
        if (e.kind != EntryKind.TRANSFER) Button("Rename", "pencil", leave { actions.rename(id) })
        if (alone && e.kind != EntryKind.TRANSFER && (e.tx.amount < 0 || e.net > 0)) Button("Merge", "arrows-join", leave { actions.merge(id) })
        if (alone && e.kind == EntryKind.SPENDING && -e.net >= 2) Button("Split", "scissors", leave { actions.split(id) })
    }
    if (alone && e.split.isEmpty() && (e.kind == EntryKind.SPENDING || (e.kind == EntryKind.INCOME && e.net > 0))) {
        val income = e.kind == EntryKind.INCOME
        // Like on its own page, what is chosen counts for everything from there.
        val everywhere = !income || e.tx.amount > 0
        Text(e.categoryName, Modifier.padding(20.dp, 14.dp, 20.dp, 8.dp), style = MaterialTheme.typography.titleMedium)
        CategoryPicker(e.category, { parent -> model.newCategory(parent, income)?.let { model.setCategory(e.tx, it, everywhere, fresh = true); actions.unselect(); onClose(); actions.edit(it) } }, income) { c ->
            model.setCategory(e.tx, c, everywhere)
            actions.unselect()
            // With subcategories, the next tap may be for one of those.
            if (c.parent != null || shown.ledger.subcategories(c).isEmpty()) onClose()
        }
    }
    if (alone && e.kind == EntryKind.SPENDING) Toggle("Fixed cost", "lock", e.fixed, Modifier.padding(top = 8.dp)) { model.setFixed(e.tx, it, e.split.isEmpty()); actions.unselect() }
}

/** Sorts all selected ones into a category. They were picked one by one, so others from the same shops only follow when asked to. */
@Composable
private fun SeveralSheet(ids: List<String>, shown: Shown, model: AppModel, actions: HoldActions, onClose: () -> Unit) {
    val entries = ids.mapNotNull(shown.overview::entry).ifEmpty { return }
    val txs = entries.map { it.tx }
    val income = entries.first().kind == EntryKind.INCOME
    var everywhere by remember { mutableStateOf(false) }
    val one = entries.singleOrNull()
    Head(one?.title ?: "${entries.size} transactions", one?.tx?.date?.long() ?: "Choose a category for all of them", entries.sumOf { it.net }, sign = income) {
        if (one != null) EntryBadge(one, 52.dp) else Badge("tag", MaterialTheme.colorScheme.surfaceVariant, size = 52.dp)
    }
    Toggle("Also for all others from there", "repeat", everywhere, Modifier.padding(bottom = 8.dp)) { everywhere = it }
    CategoryPicker(entries.map { it.category }.distinct().singleOrNull().takeIf { entries.all { it.split.isEmpty() } }, { parent ->
        model.newCategory(parent, income)?.let { model.setCategories(txs, it, everywhere, fresh = true); actions.unselect(); onClose(); actions.edit(it) }
    }, income) { c ->
        model.setCategories(txs, c, everywhere)
        actions.unselect()
        // With subcategories, the next tap may be for one of those.
        if (c.parent != null || shown.ledger.subcategories(c).isEmpty()) onClose()
    }
}

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/** While a month or year is running, the one before only counts up to the same day. */
private fun beforeLabel(period: Period, soFar: Boolean): String = period.previous?.let { p -> if (!soFar) p.label() else "${if (p.span == Span.MONTH) p.month.format(shortMonth) else p.label()} by now" }.orEmpty()

@Composable
private fun Head(title: String, detail: String, cents: Long, sign: Boolean = false, amount: String = Money.format(cents, sign), badge: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(20.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        badge()
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(amount, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = if (sign) LocalLaicaiColors.current.goodText else Color.Unspecified)
    }

@Composable
private fun Tiles(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun RowScope.Fact(label: String, value: String) =
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp, 10.dp), Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FittingText(value, MaterialTheme.colorScheme.onSurface, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(top = 4.dp))
    }

/** One of a few things to do, side by side. */
@Composable
private fun RowScope.Button(title: String, icon: String, onClick: () -> Unit) =
    Column(
        Modifier.weight(1f).pressable(RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceVariant, Role.Button, onClick = onClick).padding(vertical = 10.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        Glyph(icon, size = 24.dp)
        Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }

@Composable
private fun Largest(rows: List<Pair<Entry, Long>>, actions: HoldActions, leave: (() -> Unit) -> () -> Unit) {
    if (rows.isEmpty()) return
    Column(Modifier.padding(vertical = 6.dp)) { for (row in rows) row.let { (e, cents) -> EntryRow(e, leave { actions.open(e.tx.id) }, Modifier.slip(row, rows), amount = cents, dated = true) } }
}

@Composable
private fun Actions(content: @Composable () -> Unit) = Column(Modifier.padding(top = 6.dp)) { content() }

@Composable
private fun Action(title: String, icon: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Glyph(icon)
    Text(title, style = MaterialTheme.typography.bodyLarge)
}
