package de.laicai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Account
import de.laicai.core.brand
import de.laicai.core.Entry
import de.laicai.core.EntryFilter
import de.laicai.core.EntryFilter.Direction
import de.laicai.core.EntryKind
import de.laicai.core.Money
import de.laicai.core.Period
import de.laicai.core.Span
import de.laicai.core.Category
import de.laicai.core.categories
import de.laicai.core.incomeCategories
import de.laicai.core.isRenamed
import de.laicai.core.mainCategories
import de.laicai.core.nameOf
import de.laicai.core.subcategories
import de.laicai.core.toggle
import java.time.YearMonth

@Composable
fun ListScreen(
    shown: Shown, padding: PaddingValues, month: YearMonth, onMonth: (YearMonth) -> Unit,
    filter: EntryFilter, onFilter: (EntryFilter) -> Unit, onOpen: (String) -> Unit,
    /** The ids that are selected. As long as there are any, a tap selects another one instead of opening it. */
    picked: List<String>, onSelect: (List<String>) -> Unit, onAccounts: (List<Account>) -> Unit, onCategories: (List<Category>) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var bin by rememberSaveable { mutableStateOf(false) }
    val inBin = bin && shown.overview.deleted.isNotEmpty()
    val everywhen = filter.query.isNotBlank()
    val period = Period(month, filter.span)
    // What is found in all months has no month to move through.
    val still = everywhen || inBin
    val list = remember(shown, month, filter, hidden, inBin) {
        (if (inBin) shown.overview.deleted else if (hidden) shown.overview.entries else shown.overview.visible).filter { (still || it.month in period) && filter.matches(it) }
    }
    // With rows from many months, each row has its own date and the headers are months.
    val dated = still || filter.span != Span.MONTH
    val groups = remember(list, dated) {
        val byDay = list.sortedByDescending { it.tx.date }
        if (dated) byDay.groupBy { it.month.label() } else byDay.groupBy { it.tx.date.header() }
    }
    // Your usual categories first, or your own order if you made one.
    val categories = remember(shown, filter.direction) {
        val often = shown.overview.visible.flatMap { it.categories }.groupingBy { it.top }.eachCount()
        val mains = when (filter.direction) {
            Direction.ALL -> shown.ledger.mainCategories
            Direction.SPENT -> shown.ledger.categories
            Direction.RECEIVED -> shown.ledger.incomeCategories
        }
        if (shown.ledger.categoryOrder.any { it.parent == null }) mains else mains.sortedByDescending { often[it] ?: 0 }
    }
    /** The days that are closed, by their headers. */
    var closed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val open = filter.categories.map { it.top }.distinct().singleOrNull()
    val subs = open?.let { shown.ledger.subcategories(it) }.orEmpty()
    val accounts = shown.ledger.accounts
    val hold = LocalHold.current
    val rows = rememberLazyListState()
    val slide = rememberMonthSlide(period)
    val selecting = picked.isNotEmpty()
    val focus = LocalFocusManager.current
    fun toggle(e: Entry) {
        // The keyboard of the search would cover the actions.
        if (!selecting) focus.clearFocus()
        onSelect(picked.toggled(e))
    }
    OnTapAgain { rows.animateScrollToItem(0) }

    Page(bottom = padding.calculateBottomPadding()) {
        LazyColumn(Modifier.fillMaxSize().swipeMonths(slide, period, onMonth, enabled = !still), rows, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item(key = "title") {
                ScreenTitle("Transactions") {
                    TitleButton(if (searching) "x" else "search", if (searching) "Close search" else "Search", {
                        searching = !searching
                        if (!searching) onFilter(filter.copy(query = ""))
                    })
                    val on = filter.hiddenCount + (if (hidden) 1 else 0) + if (inBin) 1 else 0
                    BadgedBox({ if (on > 0) Badge(containerColor = LocalLaicaiColors.current.bad, contentColor = Color.White) { Text("$on") } }) {
                        TitleButton("adjustments-horizontal", "More filters", { sheet = true })
                    }
                }
            }
            if (searching) item(key = "search") {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                OutlinedTextField(
                    filter.query, { onFilter(filter.copy(query = it)) }, Modifier.fillMaxWidth().padding(16.dp, 4.dp).focusRequester(focus),
                    singleLine = true, placeholder = { Text("Search all months") }, shape = RoundedCornerShape(18.dp),
                )
            }
            item(key = "filters") {
                val across = rememberScrollState()
                val chosen = remember { BringIntoViewRequester() }
                // The one that led here may be further to the right.
                LaunchedEffect(Unit) { if (open != null) chosen.bringIntoView() }
                Row(Modifier.horizontalScroll(across).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (accounts.size > 1) ReorderRow(accounts, 10.dp, onAccounts, across) { a, tap ->
                        Pill(a.id in filter.accounts, { tap { onFilter(filter.copy(accounts = filter.accounts.toggle(a.id))) } }) {
                            AccountPillContent(accounts, a)
                        }
                    }
                    ReorderRow(categories, 10.dp, onCategories, across) { c, tap ->
                        val inside = filter.categories.filter { it.top == c }.toSet()
                        val on = inside.isNotEmpty()
                        val size by animateDpAsState(if (on) 38.dp else 44.dp, bouncy(), label = "size")
                        Box(
                            Modifier.then(if (c == open) Modifier.bringIntoViewRequester(chosen) else Modifier).size(50.dp).clip(RoundedCornerShape(17.dp))
                                .clickable(role = Role.Checkbox) { tap { onFilter(filter.copy(categories = if (on) filter.categories - inside else filter.categories + c)) } }
                                .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(17.dp)) else Modifier)
                                .alpha(if (on || filter.categories.isEmpty()) 1f else 0.35f).semantics { selected = on },
                            Alignment.Center,
                        ) { CategoryBadge(c, size = size) }
                    }
                }
            }
            if (subs.isNotEmpty()) item(key = "subs") {
                val across = rememberScrollState()
                Row(Modifier.animateItem().horizontalScroll(across).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    ReorderRow(subs, 10.dp, onCategories, across) { c, tap ->
                        val on = c in filter.categories
                        // With none of them chosen, all of the main category shows.
                        Pill(on, { tap { onFilter(filter.copy(categories = if (on) (filter.categories - c).ifEmpty { setOf(c.top) } else filter.categories - c.top + c)) } }) {
                            CategoryBadge(c, size = 28.dp, label = null)
                            Text(categoryName(c), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (!still) item(key = "month") { PeriodSwitcher(period, onMonth) { hold(Held.Month(month, filter.accounts, filter.span)) } }
            if (inBin) item(key = "bin") {
                Text("Deleted transactions aren't counted. Hold one to bring it back.", Modifier.padding(20.dp, 10.dp, 20.dp, 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!filter.isEmpty || hidden || inBin) item(key = "sum") {
                Row(Modifier.slides(slide).fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Amount(list.filter { it.kind != EntryKind.TRANSFER && it.partOf == null }.sumOf(filter::amount), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ onFilter(EntryFilter()); hidden = false; bin = false; searching = false }) { Text("Clear filters") }
                }
            }
            if (list.isEmpty()) item(key = "none") {
                Text(
                    when {
                        filter.fixed == true && shown.overview.visible.none { it.fixed } -> "No fixed costs yet. Open your rent or a subscription and switch on Fixed cost."
                        everywhen -> "Nothing found."
                        else -> "Nothing here ${period.within()}."
                    },
                    Modifier.slides(slide).padding(20.dp, 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                )
            }
            for ((header, entries) in groups) {
                // Only days can be closed. In a search the headers are months.
                val dayOpen = dated || header !in closed
                item(key = "header $header") {
                    // Money received is no spending of that day, so it isn't taken off.
                    val spent = entries.filter { it.kind == EntryKind.SPENDING && it.partOf == null }.sumOf(filter::amount)
                    GroupHeader(header, spent, entries.size, dayOpen, Modifier.slides(slide), if (dated) null else ({ closed = if (dayOpen) closed + header else closed - header }))
                }
                items(entries, key = { it.tx.id }) { e ->
                    AnimatedVisibility(dayOpen, Modifier.slides(slide), expandVertically(spring(0.9f, 420f)) + fadeIn(), shrinkVertically(spring(1f, 520f)) + fadeOut(tween(140))) {
                        EntryRow(e, { if (selecting) toggle(e) else onOpen(e.tx.id) }, Modifier.slip(e, entries), amount = filter.amount(e), dated = dated, selected = (e.tx.id in picked).takeIf { selecting }, enabled = !selecting || e.isSelectable, onHold = { toggle(e) }.takeIf { selecting || e.isSelectable })
                    }
                }
            }
            item(key = "end") { PageEnd() }
        }
        SelectionOver(rows, picked, shown, if (dated || closed.isEmpty()) list else list.filter { it.tx.date.header() !in closed }, padding.calculateTopPadding(), onSelect)
    }
    if (sheet) FilterSheet(filter, onFilter, hidden, { hidden = it }, inBin, shown.overview.deleted.size, { bin = it; onSelect(emptyList()) }) { sheet = false }
}

/** The day above its rows, with what was [spent]. A tap closes the day or opens it again, and a closed one says how many rows it has. */
@Composable
private fun GroupHeader(name: String, spent: Long, count: Int, open: Boolean, modifier: Modifier, onToggle: (() -> Unit)?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.titleSmall
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "day")
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 3.dp).clip(RoundedCornerShape(14.dp))
            .then(if (onToggle == null) Modifier else Modifier.clickable(onClickLabel = if (open) "Close this day" else "Open this day", onClick = onToggle).semantics { stateDescription = if (open) "Open" else "Closed" })
            .heightIn(min = 32.dp).padding(start = 14.dp, end = if (onToggle == null) 14.dp else 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Text(name, style = small, color = muted)
        Box(Modifier.weight(1f)) { androidx.compose.animation.AnimatedVisibility(!open, enter = fadeIn(), exit = fadeOut()) { Text(if (count == 1) "1 transaction" else "$count transactions", style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1) } }
        if (spent < 0) Amount(spent, Modifier.semantics { contentDescription = "$name: ${Money.format(-spent)} spent" }, style = small, color = muted)
        if (onToggle != null) Glyph("chevron-down", modifier = Modifier.rotate(turn), size = 18.dp, tint = muted)
    }
}

@Composable
fun Pill(on: Boolean, onClick: () -> Unit, onHold: (() -> Unit)? = null, role: Role = Role.Checkbox, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(17.dp)).background(scheme.surfaceVariant)
            .then(if (on) Modifier.border(3.dp, scheme.onBackground, RoundedCornerShape(17.dp)) else Modifier)
            .combinedClickable(role = role, onLongClickLabel = MORE.takeIf { onHold != null }, onLongClick = onHold, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) { content() }
}

/** The logo, and the name where the logo alone doesn't say which account it is. */
@Composable
fun AccountPillContent(accounts: List<Account>, account: Account) {
    AccountLogo(account.kind, size = 28.dp, label = accounts.nameOf(account))
    if (accounts.needsName(account) || account.isRenamed) Text(accounts.nameOf(account).removePrefix(account.kind.brand.label + " ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(filter: EntryFilter, onFilter: (EntryFilter) -> Unit, hidden: Boolean, onHidden: (Boolean) -> Unit, bin: Boolean, deleted: Int, onBin: (Boolean) -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        FilterControls(filter, onFilter, hidden, bin, deleted, onBin, onHidden)
    }

/** The filters that aren't pictures. Every change applies at once. */
@Composable
fun FilterControls(filter: EntryFilter, onFilter: (EntryFilter) -> Unit, hidden: Boolean, bin: Boolean = false, deleted: Int = 0, onBin: (Boolean) -> Unit = {}, onHidden: (Boolean) -> Unit) =
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        Choice(
            listOf("All" to Direction.ALL, "Spent" to Direction.SPENT, "Received" to Direction.RECEIVED), filter.direction,
        ) { onFilter(filter.copy(direction = it)) }
        Choice(listOf("All" to null, "Fixed" to true, "Not fixed" to false), filter.fixed) { onFilter(filter.copy(fixed = it)) }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
            Cents("From €", filter.min, Modifier.weight(1f)) { onFilter(filter.copy(min = it)) }
            Cents("To €", filter.max, Modifier.weight(1f)) { onFilter(filter.copy(max = it)) }
        }
        Toggle("Only merged", "arrows-join", filter.mergedOnly) { onFilter(filter.copy(mergedOnly = it)) }
        Toggle("Show transfers and merged paybacks", "transfer", hidden, onChange = onHidden)
        if (deleted > 0) Toggle(if (deleted == 1) "Show the deleted one" else "Show the $deleted deleted ones", "trash", bin, onChange = onBin)
    }

@Composable
private fun Cents(label: String, value: Long?, modifier: Modifier, onChange: (Long?) -> Unit) {
    var text by remember { mutableStateOf(value?.let { Money.format(it).removeSuffix("\u00a0€") }.orEmpty()) }
    val bad = text.isNotBlank() && Money.parse(text) == null
    OutlinedTextField(
        text, { text = it; onChange(Money.parse(it)) }, modifier, label = { Text(label) }, singleLine = true, isError = bad,
        shape = RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** One of a few options side by side. The highlight glides to the one that is tapped, so keep it at one place in the code while the choice changes. */
@Composable
fun <T> Choice(
    options: List<Pair<String, T>>, chosen: T, modifier: Modifier = Modifier.fillMaxWidth().padding(16.dp, 6.dp), ground: Color = MaterialTheme.colorScheme.surfaceVariant,
    height: Dp = 48.dp, corner: Dp = 18.dp, onChoose: (T) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(modifier.clip(RoundedCornerShape(corner)).background(ground).padding(4.dp)) {
        val each = constraints.maxWidth.toFloat() / options.size
        val at = options.indexOfFirst { it.second == chosen }
        Row(Modifier.bubble(each * at, each * (at + 1), height, corner - 3.dp, scheme.primary)) {
        for ((label, value) in options) {
            val on = value == chosen
            val ink by animateColorAsState(if (on) scheme.onPrimary else scheme.onSurface, label = "ink")
            Box(
                Modifier.weight(1f).heightIn(min = height).clip(RoundedCornerShape(corner - 3.dp))
                    .clickable(role = Role.RadioButton) { if (!on) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onChoose(value) }.semantics { selected = on },
                Alignment.Center,
            ) { Text(label, color = ink, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)) }
        }
        }
    }
}
