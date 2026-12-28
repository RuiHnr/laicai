package de.laicai.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.laicai.app.AppModel
import de.laicai.app.Loaded
import de.laicai.app.Shown
import de.laicai.app.data.BankData
import de.laicai.app.data.freshness
import de.laicai.core.Account
import de.laicai.core.Category
import de.laicai.core.CategoryRules
import de.laicai.core.EntryFilter
import de.laicai.core.MergeRules
import de.laicai.core.Merging
import de.laicai.core.Suggestion
import de.laicai.core.nameOf
import de.laicai.core.Period
import de.laicai.core.Span
import java.time.YearMonth
import kotlinx.coroutines.flow.collectLatest

@Composable
fun App(model: AppModel, locked: Boolean, phoneHasLock: Boolean, onUnlock: () -> Unit, confirm: (String, () -> Unit) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (locked) Locked(onUnlock)
        else when (val s = state) {
            Loaded.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            Loaded.Unreadable -> Unreadable(model)
            is Loaded.Ready -> CompositionLocalProvider(LocalLedger provides s.shown.ledger) { Main(s.shown, model, phoneHasLock, confirm) }
        }
    }
}

@Composable
private fun Locked(onUnlock: () -> Unit) = Page { Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    Glyph("lock", size = 48.dp)
    Text("Laicai is locked", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
    Button(onUnlock, Modifier.padding(top = 16.dp)) { Text("Unlock") }
    PageEnd()
} }

@Composable
private fun Unreadable(model: AppModel) {
    val backup = rememberBackup(model)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.notices.collect { snackbar.showSnackbar(it.text) } }
    Page { Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text("Your saved data can't be opened", style = MaterialTheme.typography.titleLarge)
            Text("The phone no longer has the key for it, which can happen after a reset. Restore your last backup, or start again. The old file is kept either way.")
            Button(backup.restore) { Text("Restore a backup") }
            TextButton(model::startFresh) { Text("Start with an empty app") }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    } }
}

private enum class Tab(val label: String, val icon: String) {
    HOME("Home", "home-roof"), LIST("Transactions", "list"), INSIGHTS("Insights", "chart-donut"), SETTINGS("Settings", "settings")
}

/** Marks the screen for categories, with the one to start with, in the stack of open screens. */
private const val CATEGORIES = "categories:"
private const val PICK = "pick:"
private const val SUGGESTION = "suggestion:"
private const val SPLIT = "split:"
private const val ONLINE = "online:"
private const val BANKS = "banks:"
private const val RULES = "rules:"
private const val RULE = "rule:"
/** The category chosen for a whole shop; see [shopPlace]. */
private const val SHOP = "shop:"
private const val NAMES = "names:"
private const val NEW_RULE = "newrule:"
/** Building a rule from conditions: a new one, the rule of either kind with this id, or one from the merge of the transaction after [NEW_RULE]. */
private const val EDIT_RULE = "editrule:"
/** After [EDIT_RULE]: a rule that sorts transactions like the one with this id into its category. */
private const val SORT_LIKE = "like:"

@Composable
private fun Main(shown: Shown, model: AppModel, phoneHasLock: Boolean, confirm: (String, () -> Unit) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Open transactions, newest last. "pick:" marks the screen for choosing the other half of a merge.
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    // How much time Insights shows.
    var span by rememberSaveable { mutableStateOf(Span.MONTH) }
    var filter by remember { mutableStateOf(EntryFilter()) }
    val block = rememberMonthBlockState()
    // Where a tap on a category or tile came from, so that going back leads there.
    var origin by rememberSaveable { mutableStateOf<Tab?>(null) }
    var visit by rememberSaveable { mutableIntStateOf(0) }
    // Which half of the rules is open. A new rule starts there too.
    var mergeRules by rememberSaveable { mutableStateOf(false) }
    var editingCards by rememberSaveable { mutableStateOf(false) }
    val screens = rememberSaveableStateHolder()
    // In the order they were selected. Stays while something is opened on top.
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val selected = remember(shown, picked) { picked.mapNotNull(shown.overview::entry).filter { it.isSelectable } }
    fun showList(f: EntryFilter) { picked = emptyList(); filter = f; origin = tab; visit++; tab = Tab.LIST }
    fun goTo(t: Tab) { editingCards = false; tab = t; origin = null }
    var renaming by remember { mutableStateOf<Account?>(null) }
    var limitOpen by remember { mutableStateOf(false) }
    fun accept(s: Suggestion, c: Suggestion.Candidate) =
        model.merge(s.payback.tx.id, c.bill.tx.id, Merging.merged(shown.ledger, s.payback.tx.id, c.bill.tx.id) + c.amount)
    val busy by model.busy.collectAsStateWithLifecycle()
    val banks = model.banks
    val bankStep = banks?.step?.collectAsStateWithLifecycle()?.value
    val bankData = banks?.data?.collectAsStateWithLifecycle()?.value ?: BankData()
    val online = model.online
    val onlineData = online?.data?.collectAsStateWithLifecycle()?.value
    val updating = online?.working?.collectAsStateWithLifecycle()?.value == true
    val connected = onlineData?.connections.orEmpty().isNotEmpty()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    val backup = rememberBackup(model)
    val backupState by model.backup.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf<Held?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    var tapsAgain by remember { mutableIntStateOf(0) }
    // Times on screen are worked out again whenever you come back to the app.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleResumeEffect(onlineData, bankData) { now = System.currentTimeMillis(); onPauseOrDispose {} }
    // What needs you goes first, and otherwise the oldest numbers count.
    val fresh = remember(onlineData, bankData, now) {
        listOfNotNull(onlineData?.freshness(now)?.let { ONLINE to it }, bankData.freshness(now)?.let { BANKS to it })
            .let { all -> all.find { it.second.problem } ?: all.minByOrNull { it.second.at } }
    }
    val month = YearMonth.now().minusMonths(monthOffset.toLong())
    fun showMonth(m: YearMonth) { monthOffset = java.time.temporal.ChronoUnit.MONTHS.between(m, YearMonth.now()).toInt().coerceAtLeast(0) }

    // Android has no reliable type for CSV files, so any file can be picked and the content decides.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.importFiles(it) }
    val import = { picker.launch(arrayOf("*/*")) }
    val refresh = {
        if (connected) online?.refresh()
        if (bankData.links.any { !it.loginGone }) confirm("Unlock your bank login") { banks?.refresh() }
    }

    // This part only exists while the app is unlocked, so it runs again whenever you come back to it.
    LaunchedEffect(online) {
        online?.refreshIfDue()
        online?.pages?.collect { if (!openPage(context, it)) snackbar.showSnackbar("No browser was found to open the page of your bank.") }
    }
    LaunchedEffect(Unit) {
        model.notices.collectLatest { n ->
            if (n.felt) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            var onlyThis = false
            val result = snackbar.showSnackbar(NoticeVisuals(n) { onlyThis = true; snackbar.currentSnackbarData?.dismiss() })
            if (result == SnackbarResult.ActionPerformed) model.undo(n) else if (onlyThis) model.onlyThis(n)
        }
    }
    // What was typed while splitting stays when a category is added in between, and goes when the screen closes.
    val splitting = stack.find { it.startsWith(SPLIT) }
    DisposableEffect(splitting) { onDispose { splitting?.let(screens::removeState) } }
    // The same for the bill picked in a suggestion, while one of its transactions is open.
    val suggested = stack.find { it.startsWith(SUGGESTION) }
    DisposableEffect(suggested) { onDispose { suggested?.let(screens::removeState) } }
    // And for a rule being built, while a category is added for it.
    val ruling = stack.find { it.startsWith(EDIT_RULE) }
    DisposableEffect(ruling) { onDispose { ruling?.let(screens::removeState) } }
    BackHandler(stack.isNotEmpty() || tab != Tab.HOME || selected.isNotEmpty()) {
        if (stack.isNotEmpty()) stack = stack.dropLast(1)
        else if (selected.isNotEmpty()) picked = emptyList()
        else if (editingCards) editingCards = false
        else {
            if (tab == Tab.LIST && origin != null) filter = EntryFilter()
            tab = origin.takeIf { tab == Tab.LIST } ?: Tab.HOME
            origin = null
        }
    }

    CompositionLocalProvider(LocalHold provides { held = it }, LocalTapAgain provides tapsAgain) { Box(Modifier.fillMaxSize()) {
        Scaffold(
            // A screen reader stays in what is open on top.
            Modifier.semantics { if (held != null) hideFromAccessibility() },
            bottomBar = {
                AnimatedContent(selected.isNotEmpty(), transitionSpec = { rise(targetState) }, label = "bar") { selecting ->
                    if (!selecting) TabBar(tab) { if (it == tab) tapsAgain++; goTo(it) }
                    // What was selected last stays while the bar goes away.
                    else SelectionBar(remember { arrayOf(selected) }.also { if (selected.isNotEmpty()) it[0] = selected }[0], shown, model, { stack = listOf(PICK + it) }) { picked = emptyList() }
                }
            },
        ) { padding ->
            AnimatedContent(tab, Modifier.fillMaxSize(), { drift(targetState > initialState) }, label = "tab") { shownTab -> screens.SaveableStateProvider(if (shownTab == Tab.LIST) "LIST$visit" else shownTab.name) {
            when (shownTab) {
                Tab.HOME -> Swiped(tab == Tab.HOME, on = { goTo(Tab.LIST) }.takeIf { selected.isEmpty() }) { HomeScreen(
                    shown, padding, block, connected || bankData.links.isNotEmpty(), updating || bankStep != null, onOpen = { stack = listOf(it) },
                    onSuggestion = { stack = listOf(SUGGESTION + it.payback.tx.id) }, onMerge = ::accept,
                    onDismiss = { model.dismiss(it.payback.tx.id) }, onImport = import, onRefresh = refresh, onSetLimit = { limitOpen = true },
                    onList = { monthOffset = 0; showList(it) },
                    freshness = fresh?.second, onApprove = { fresh?.let { stack = listOf(it.first) } },
                    backupDue = backupState.isDue(now), onBackup = backup.save, onLater = model::remindLater,
                    picked = selected.map { it.tx.id }, onPick = { picked = it },
                ) }
                Tab.LIST -> ListScreen(shown, padding, month, ::showMonth, filter, { filter = it }, { stack = listOf(it) }, selected.map { it.tx.id }, { picked = it }, model::orderAccounts, model::orderCategories)
                Tab.INSIGHTS -> InsightsScreen(
                    shown, padding, Period(month, span), { showMonth(it.month); span = it.span },
                    CardLinks(
                        category = { c, accounts, withFixed, time -> showList(EntryFilter(accounts = accounts, categories = setOf(c), fixed = if (withFixed) null else false, span = time)) },
                        list = ::showList, open = { stack = listOf(it) }, rename = { renaming = it }, setLimit = { limitOpen = true }, editCategories = { stack = listOf(CATEGORIES) },
                    ),
                    editingCards, { editingCards = it }, { done, cards -> model.setCards(cards, done) }, model::orderAccounts,
                )
                Tab.SETTINGS -> Swiped(tab == Tab.SETTINGS, back = { goTo(Tab.INSIGHTS) }) { SettingsScreen(shown, model, padding, phoneHasLock, import, { stack = listOf(CATEGORIES) }, { stack = listOf(RULES) }, { stack = listOf(NAMES) }, { limitOpen = true }, { renaming = it }, onlineData.summary(), { stack = listOf(ONLINE) }, bankData.summary(banks?.connection?.isReady == true), { stack = listOf(BANKS) }) }
            }
            } }
        }
        AnimatedContent(stack, Modifier.fillMaxSize(), { cover(targetState.size >= initialState.size, targetState.size) }, contentKey = { it.lastOrNull() }, label = "stack") { shownStack ->
            val top = shownStack.lastOrNull() ?: return@AnimatedContent
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // A screen that is already sliding away must not close the one below it.
                val back = { if (stack.lastOrNull() == top) stack = stack.dropLast(1) }
                if (top.startsWith(CATEGORIES)) CategoryScreen(shown, top.removePrefix(CATEGORIES), model, back)
                else if (top.startsWith(SUGGESTION)) screens.SaveableStateProvider(top) {
                    val payback = top.removePrefix(SUGGESTION)
                    SuggestionScreen(shown, payback, back, { stack = stack - it + it }, { stack = stack + (PICK + payback) }, ::accept) { model.dismiss(payback) }
                }
                else if (top.startsWith(PICK)) PickScreen(shown, top.removePrefix(PICK), model, back) { picked = emptyList(); back() }
                else if (top.startsWith(SPLIT)) screens.SaveableStateProvider(top) {
                    SplitScreen(shown, top.removePrefix(SPLIT), model, back) { stack = stack + (CATEGORIES + it.id) }
                }
                else if (top == ONLINE) { if (online != null) OnlineScreen(online, back) }
                else if (top == BANKS) { if (banks != null) BankScreen(banks, phoneHasLock, confirm, back) }
                else if (top == RULES) screens.SaveableStateProvider(top) { RulesScreen(shown, model, mergeRules, { mergeRules = it }, back, { stack = stack + EDIT_RULE }, { stack = stack + (EDIT_RULE + it) }, { stack = stack + (SHOP + it) }) { stack = stack + (RULE + it) } }
                else if (top == NAMES) NamesScreen(shown, model, back)
                else if (top.startsWith(SHOP)) ShopScreen(shown, top.removePrefix(SHOP), model, back, { stack = stack + (CATEGORIES + it.id) }, { stack = stack + (EDIT_RULE + SORT_LIKE + it) }) { stack = stack - it + it }
                else if (top.startsWith(RULE)) RuleScreen(shown, top.removePrefix(RULE), model, back, { stack = stack + (EDIT_RULE + top.removePrefix(RULE)) }) { stack = stack - it + it }
                else if (top.startsWith(NEW_RULE)) NewRuleScreen(shown, top.removePrefix(NEW_RULE), model, back) { stack = stack - top + (EDIT_RULE + top) }
                else if (top.startsWith(EDIT_RULE)) screens.SaveableStateProvider(top) {
                    val what = top.removePrefix(EDIT_RULE)
                    val category = { c: Category -> stack = stack + (CATEGORIES + c.id) }
                    val sorting = remember(top) {
                        if (what.startsWith(SORT_LIKE)) shown.overview.entry(what.removePrefix(SORT_LIKE))?.let { CategoryRules.from(shown.ledger, it) }
                        else shown.ledger.categoryRules.find { it.id == what }
                    }
                    val merging = remember(top) {
                        val l = shown.ledger
                        (if (what.startsWith(NEW_RULE)) MergeRules.from(l, what.removePrefix(NEW_RULE)) else l.mergeRules.find { it.id == what })?.let { MergeRules.asConditions(l, it) }
                    }
                    if (what.isEmpty()) NewRuleEditor(shown, model, mergeRules, { mergeRules = it }, back, category)
                    else if (sorting != null) CategoryRuleEditor(shown, sorting, model, back, category)
                    else if (merging != null) MergeRuleEditor(shown, merging, model, back)
                    else back()
                }
                else DetailScreen(shown, top, model, back, { stack = stack - it + it }, { stack = stack + (PICK + top) }, { stack = stack + (SPLIT + top) }, { stack = stack + (CATEGORIES + it.id) }, { rule ->
                    val next = if (rule == null) NEW_RULE + top else RULE + rule
                    stack = stack - next + next
                }) { rule ->
                    val next = EDIT_RULE + (rule ?: (SORT_LIKE + top))
                    stack = stack - next + next
                }
            }
        }
        HoldSheet(held, shown, model, stack.lastOrNull(), object : HoldActions {
            override fun open(id: String) { stack = stack - id + id }
            override fun list(filter: EntryFilter, month: YearMonth) { stack = emptyList(); showMonth(month); showList(filter) }
            override fun insights(period: Period) { picked = emptyList(); stack = emptyList(); showMonth(period.month); span = period.span; origin = null; editingCards = false; tab = Tab.INSIGHTS }
            override fun setLimit() { limitOpen = true }
            override fun rename(id: String) { picked = emptyList(); naming = id }
            override fun merge(id: String) { stack = stack + (PICK + id) }
            override fun split(id: String) { picked = emptyList(); stack = stack + (SPLIT + id) }
            override fun unselect() { picked = emptyList() }
            override fun edit(category: Category) { stack = stack.filterNot { it.startsWith(CATEGORIES) } + (CATEGORIES + category.id) }
        }) { held = null }
        if (busy) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (held != null) 12.dp else if (stack.isEmpty()) 76.dp else if (stack.last().startsWith(PICK) || stack.last().startsWith(SUGGESTION)) 88.dp else 12.dp)) { NoticeBar(it) }
    } }
    naming?.let { id -> shown.overview.entry(id)?.let { e -> RenameDialog(shown, e, model) { naming = null } } }
    renaming?.let { a -> NameDialog(shown.ledger.accounts.nameOf(a), "Leave it empty to use the original name.", { renaming = null }) { model.renameAccount(a.id, it) } }
    if (limitOpen) LimitDialog(shown.ledger.monthlyLimit, { limitOpen = false }, model::setLimit)
    bankStep?.let { BankDialog(it, model.banks!!) }
}

/** A tab without months, where swiping sideways leads to the next tab instead. It follows the finger while [here] is the open one. */
@Composable
private fun Swiped(here: Boolean, back: (() -> Unit)? = null, on: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val slide = remember { MonthSlide(Animatable(0f)) }
    // Coming back right after swiping away finds it still moved aside.
    LaunchedEffect(here) { if (here) slide.offset.animateTo(0f, spring(0.86f, 420f)) }
    Box(Modifier.fillMaxSize().swipes(slide, back, on, here).slides(slide)) { content() }
}

/** Icons only, with the open tab's name beside its icon, in a bubble that moves along. */
@Composable
private fun TabBar(open: Tab, onOpen: (Tab) -> Unit) = Surface(color = MaterialTheme.colorScheme.background) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labels = remember(style, density) { Tab.entries.map { with(density) { measurer.measure(it.label, style).size.width.toDp() } + 1.dp } }
    BoxWithConstraints(Modifier.navigationBarsPadding().fillMaxWidth().height(72.dp).padding(horizontal = 12.dp)) {
        val closed = 56.dp
        val wide = labels[open.ordinal] + 70.dp
        // The same places as Arrangement.SpaceAround gives them once everything has settled.
        val gap = (maxWidth - closed * (Tab.entries.size - 1) - wide) / Tab.entries.size
        val left = gap / 2 + (closed + gap) * open.ordinal
        val edges = with(density) { left.toPx() to (left + wide).toPx() }
        Row(Modifier.fillMaxSize().bubble(edges.first, edges.second, 50.dp, 25.dp, scheme.primary), Arrangement.SpaceAround, Alignment.CenterVertically) {
            for (t in Tab.entries) {
                val on = t == open
                val part by animateFloatAsState(if (on) 1f else 0f, spring(0.9f, 420f), label = "tab")
                val ink = lerp(scheme.onSurfaceVariant, scheme.onPrimary, part.coerceIn(0f, 1f))
                Row(
                    Modifier.height(50.dp).width(lerp(closed, labels[t.ordinal] + 70.dp, part))
                        .pressable(RoundedCornerShape(25.dp), Color.Transparent, Role.Tab) { onOpen(t) }
                        .semantics(mergeDescendants = true) { selected = on; if (!on) contentDescription = t.label },
                    Arrangement.Center, Alignment.CenterVertically,
                ) {
                    Glyph(t.icon, tint = ink, gold = lerp(ink, scheme.onPrimary.gold(), part.coerceIn(0f, 1f)))
                    if (on || part > 0.02f) Box(Modifier.width((labels[t.ordinal] + 8.dp) * part.coerceIn(0f, 1f)).clipToBounds().alpha(part.coerceIn(0f, 1f)), Alignment.CenterStart) {
                        Text(t.label, Modifier.padding(start = 8.dp).then(if (on) Modifier else Modifier.clearAndSetSemantics {}), color = ink, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                    }
                }
            }
        }
    }
}
