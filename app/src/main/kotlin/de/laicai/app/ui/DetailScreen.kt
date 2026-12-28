package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.CategoryRules
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Merchants
import de.laicai.core.MergeRules
import de.laicai.core.Merging
import de.laicai.core.Money
import de.laicai.core.Overview
import de.laicai.core.brand
import de.laicai.core.fullNameOf
import de.laicai.core.styleOf
import de.laicai.core.titleOf
import kotlin.math.abs

@Composable
fun DetailScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onOpen: (String) -> Unit, onPick: () -> Unit, onSplit: () -> Unit, onCategory: (Category) -> Unit, onRule: (String?) -> Unit, onSortingRule: (String?) -> Unit) {
    val e = shown.overview.entry(id) ?: return onBack()
    val tx = e.tx
    val sameShop = remember(shown, id) { Merchants.key(tx).let { k -> shown.overview.entries.count { it.kind == e.kind && Merchants.key(it.tx) == k } } }
    val shop = e.parts.firstOrNull()?.title ?: e.title
    var renaming by remember { mutableStateOf(false) }
    var everywhere by rememberSaveable(id) { mutableStateOf(true) }

    val scheme = MaterialTheme.colorScheme
    val hold = LocalHold.current
    val more = { of: String -> { hold(Held.Transaction(of)) } }
    val scroll = rememberScrollState()
    var headerHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val back = when (e.kind) {
        EntryKind.SPENDING, EntryKind.INCOME -> categoryColor(e.category)
        EntryKind.TRANSFER -> scheme.surfaceVariant
    }
    val underHeader by remember { derivedStateOf { scroll.value > headerHeight - 40 } }
    StatusBarOn(back.takeIf { !underHeader })
    Page { Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(bottom = 32.dp)) {
        CompositionLocalProvider(LocalContentColor provides back.ink()) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }.background(back).holdable(more(id)).statusBarsPadding().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp, 8.dp, 0.dp), Arrangement.SpaceBetween) {
                    GlyphButton("arrow-left", "Back", onBack)
                    GlyphButton("pencil", "Rename", { renaming = true })
                }
                val brand = e.brand
                if (brand != null) BrandLogo(brand, Modifier.padding(bottom = 6.dp), 64.dp)
                else if (e.kind == EntryKind.TRANSFER) Glyph("transfer", size = 60.dp)
                else Glyph(shown.ledger.styleOf(e.category).icon, size = 60.dp, gold = LocalContentColor.current)
                Text(e.title, Modifier.padding(20.dp, 6.dp, 20.dp, 0.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                FittingText(e.money(), back.ink(), MaterialTheme.typography.displayMedium.copy(textAlign = TextAlign.Center), Modifier.padding(horizontal = 20.dp))
                if (e.net != e.gross) Amount(e.gross, style = MaterialTheme.typography.titleMedium, strike = true)
                Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    EntryLogos(e, 24.dp)
                    Text(tx.date.long(), style = MaterialTheme.typography.bodyLarge)
                }
                // What the bank calls it, when the title is something else.
                if (e.parts.isEmpty() && !Merchants.displayName(tx).equals(e.title, ignoreCase = true)) Text(Merchants.displayName(tx), Modifier.padding(24.dp, 6.dp, 24.dp, 0.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                if (e.parts.isEmpty() && tx.purpose.isNotBlank()) Text(tx.purpose, Modifier.padding(24.dp, 6.dp, 24.dp, 0.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }

        if (shown.overview.isDeleted(e)) {
            Text("You deleted this, so it isn't counted anywhere.", Modifier.padding(20.dp, 20.dp, 20.dp, 6.dp), style = MaterialTheme.typography.bodyLarge)
            BigButton("Restore", "refresh", { model.restore(listOf(id)) })
            PageEnd()
            return@Column
        }
        if (e.partOf != null) shown.overview.shownIn(id)?.let { whole ->
            Panel { MergedRow("Part of ${whole.title}", { EntryBadge(whole, 36.dp) }, whole.gross, { onOpen(whole.tx.id) }, onHold = more(whole.tx.id)) }
        }
        if (e.parts.isNotEmpty()) Panel {
            for (p in e.parts) MergedRow(p.title, { EntryBadge(p, 36.dp) }, p.gross, { onOpen(p.tx.id) }, "Take ${p.title} out", onHold = more(p.tx.id)) { model.takeOut(p.tx.id) }
        }

        if (e.kind != EntryKind.TRANSFER) EurosPart(shown, e, model)

        // Both for a bill that still costs something and for one you got back more for.
        if (tx.amount < 0 && e.kind != EntryKind.TRANSFER) {
            if (e.paybacks.isNotEmpty()) {
                SectionTitle("Paid back")
                Panel {
                    for (p in e.paybacks) {
                        val from = shown.overview.entry(p.tx.id)
                        val name = from?.title ?: p.tx.name
                        MergedRow(name, { from?.let { EntryBadge(it, 36.dp) } }, p.amount, { onOpen(p.tx.id) }, "Take $name out", sign = true, onHold = more(p.tx.id)) { model.unmerge(p.tx.id, id) }
                    }
                }
            }
            if (e.partOf == null) BigButton(if (e.parts.isEmpty() && e.paybacks.isEmpty()) "Merge" else "Merge more", "arrows-join", onPick)
        }
        if (e.partOf == null && e.kind != EntryKind.TRANSFER && (e.parts.isNotEmpty() || e.paybacks.isNotEmpty())) RuleRow(shown, id, onRule)

        when (e.kind) {
            EntryKind.SPENDING -> {
                if (e.partOf == null) {
                    val split = e.split.isNotEmpty()
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (split) "Split" else e.categoryName, Modifier.weight(1f).padding(start = 20.dp), style = MaterialTheme.typography.titleMedium)
                        if (-e.net >= 2) TextButton(onSplit) { Text(if (split) "Change" else "Split") }
                    }
                    if (split) SplitPanel(e, onSplit)
                    else CategoryPicker(e.category, { parent -> model.newCategory(parent)?.let { model.setCategory(tx, it, everywhere, fresh = true); onCategory(it) } }) { model.setCategory(tx, it, everywhere) }
                    // A split is about this one purchase, so what is set next to it is too.
                    Toggle("Fixed cost", "lock", e.fixed, Modifier.padding(top = 10.dp)) { model.setFixed(tx, it, everywhere && !split) }
                    if (!split) Toggle(if (sameShop > 1) "Same for all $sameShop from $shop" else "Remember for $shop", "repeat", everywhere) { everywhere = it }
                    if (!split) SortingRow(shown, e, onSortingRule)
                }
            }
            EntryKind.INCOME -> {
                val into = shown.overview.mergedInto(id)
                if (into.isNotEmpty()) {
                    SectionTitle("Merged into")
                    Panel {
                        for (a in into) {
                            val bill = shown.overview.entry(a.tx.id)
                            MergedRow(bill?.title.orEmpty(), { bill?.let { EntryBadge(it, 36.dp) } }, a.amount, { onOpen(a.tx.id) }, "Take out of ${bill?.title.orEmpty()}", onHold = more(a.tx.id)) { model.unmerge(id, a.tx.id) }
                        }
                    }
                }
                if (tx.amount > 0 && e.net > 0 && e.partOf == null) BigButton(if (into.isEmpty()) "Merge" else "Merge the rest", "arrows-join", onPick)
                if (e.net > 0 && e.partOf == null) {
                    // A bill that brought in more than it cost says nothing about the next one from there.
                    val all = everywhere && tx.amount > 0
                    Text(e.categoryName, Modifier.padding(20.dp, 20.dp, 20.dp, 10.dp), style = MaterialTheme.typography.titleMedium)
                    CategoryPicker(e.category, { parent -> model.newCategory(parent, income = true)?.let { model.setCategory(tx, it, all, fresh = true); onCategory(it) } }, income = true) { model.setCategory(tx, it, all) }
                    if (tx.amount > 0) Toggle(if (sameShop > 1) "Same for all $sameShop from $shop" else "Remember for $shop", "repeat", everywhere, Modifier.padding(top = 10.dp)) { everywhere = it }
                    if (tx.amount > 0) SortingRow(shown, e, onSortingRule)
                }
            }
            EntryKind.TRANSFER -> {
                val pair = shown.overview.pairOf(id)
                val other = pair?.let { shown.overview.entry(if (it.bankId == id) it.otherId else it.bankId) }
                Text(
                    if (other != null) "The same money as this one in your other account, so it isn't counted twice." else "Moved between your own accounts, so it isn't counted.",
                    Modifier.padding(20.dp, 16.dp), style = MaterialTheme.typography.bodyLarge,
                )
                if (other != null) {
                    EntryRow(other, { onOpen(other.tx.id) }, Modifier.rowCard(), dated = true)
                    OutlinedButton({ model.unpair(id) }, Modifier.padding(20.dp, 8.dp)) { Text("These don't belong together") }
                }
            }
        }
        if (e.partOf == null && e.txs.all { shown.overview.pairOf(it.id) == null } && tx.role == de.laicai.core.TxRole.NORMAL) {
            Toggle("Between my own accounts", "transfer", id in shown.ledger.ownTransfers) { model.setOwnTransfer(tx, it) }
        }
        if (e.parts.isNotEmpty()) TextButton({ model.split(id) }, Modifier.padding(horizontal = 8.dp)) { Text("Separate all") }
        PageEnd()
    } }
    if (renaming) RenameDialog(shown, e, model) { renaming = false }
}

/** Renames merged transactions, or everything from the shop or person behind a single one. */
@Composable
fun RenameDialog(shown: Shown, e: Entry, model: AppModel, onClose: () -> Unit) {
    if (e.parts.isNotEmpty()) return NameDialog(e.title, "Leave it empty to use the original names.", onClose) { model.renameGroup(e.tx.id, it) }
    val count = remember(shown, e) { shown.overview.entries.count { shown.ledger.titleOf(it.tx) == shown.ledger.titleOf(e.tx) } }
    NameDialog(e.title, renameHint(count), onClose) { model.renameMerchant(e.tx, it) }
}

/** Offers to repeat this merge, or leads to the rule that already does. */
@Composable
private fun RuleRow(shown: Shown, id: String, onRule: (String?) -> Unit) {
    val rule = remember(shown, id) { MergeRules.covering(shown.ledger, id) }
    LinkRow(if (rule == null) "Always merge these" else "Merged every time") { onRule(rule?.id) }
}

/** Leads to the rule that chose the category, or starts one from this transaction. */
@Composable
private fun SortingRow(shown: Shown, e: Entry, onRule: (String?) -> Unit) {
    val rule = remember(shown, e) { CategoryRules.of(shown.ledger, e) }
    LinkRow(if (rule == null) "Categorize by conditions" else "Categorized by your rule", if (rule == null) "adjustments-horizontal" else "repeat") { onRule(rule?.id) }
}

@Composable
private fun LinkRow(text: String, icon: String = "repeat", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Glyph(icon)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Glyph("chevron-right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The parts of a split purchase, which count toward different categories. */
@Composable
private fun SplitPanel(e: Entry, onOpen: () -> Unit) = Panel {
    val ledger = LocalLedger.current
    for ((category, cents) in e.split) MergedRow(ledger.fullNameOf(category), { CategoryBadge(category, size = 36.dp, label = null) }, -cents, onOpen)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(12.dp, 12.dp, 12.dp, 0.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp), content = content)

/** One half of a merge. The cross takes it out again. */
@Composable
internal fun MergedRow(title: String, badge: @Composable () -> Unit, cents: Long, onOpen: (() -> Unit)?, undo: String = "", sign: Boolean = false, onHold: (() -> Unit)? = null, onUndo: (() -> Unit)? = null) =
    Row(
        Modifier.fillMaxWidth().combinedClickable(onOpen != null || onHold != null, onLongClickLabel = MORE.takeIf { onHold != null }, onLongClick = onHold) { onOpen?.invoke() }.heightIn(min = 58.dp).padding(start = 12.dp, end = if (onUndo == null) 16.dp else 4.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        badge()
        Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Amount(cents, sign = sign, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
        if (onUndo != null) GlyphButton("x", undo, onUndo)
    }

/** Choose one or more transactions to merge with this one, whichever way the money went. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onDone: () -> Unit) {
    val e = shown.overview.entry(id) ?: return onBack()
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val options = remember(shown, id, query) {
        shown.overview.visible
            // A bill that is paid already can still take the rest of a payback, and becomes a plus.
            .filter { it.tx.id != id && !it.needsEuros && (it.net != 0L || e.tx.amount > 0) }
            .filter { o -> query.isBlank() || query.trim().lowercase() in "${o.title} ${o.txs.joinToString(" ") { "${it.name} ${it.purpose}" }}".lowercase() }
            .sortedBy { abs(java.time.temporal.ChronoUnit.DAYS.between(it.tx.date, e.tx.date)) }
    }
    Page {
        Scaffold(
            topBar = { TopAppBar({ Text("Merge with") }, navigationIcon = { GlyphButton("arrow-left", "Back", onBack) }, colors = pageBar()) },
            containerColor = Color.Transparent,
            bottomBar = {
                if (chosen.isNotEmpty()) BigButton("Merge ${chosen.size} selected", "arrows-join", { confirming = true }, Modifier.navigationBarsPadding())
            },
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 32.dp)) {
                item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp), singleLine = true, placeholder = { Text("Search") }, shape = RoundedCornerShape(18.dp)) }
                if (options.isEmpty()) item { Text("Nothing found.", Modifier.padding(20.dp)) }
                items(options, key = { it.tx.id }) { o ->
                    val on = o.tx.id in chosen
                    val toggle = { chosen = if (on) chosen - o.tx.id else chosen + o.tx.id }
                    Row(Modifier.fillMaxWidth().slip(o, options).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { toggle() })
                        EntryRow(o, toggle, Modifier.weight(1f), dated = true)
                    }
                }
                item { PageEnd() }
            }
        }
    }
    if (confirming && chosen.isNotEmpty()) {
        MergeDialog(shown, e, chosen.mapNotNull(shown.overview::entry), model, { confirming = false }, onDone)
    }
}

/** Shows what merging [others] into [e] leads to, and does it. */
@Composable
fun MergeDialog(shown: Shown, e: Entry, others: List<Entry>, model: AppModel, onClose: () -> Unit, onDone: () -> Unit) {
    val one = others.singleOrNull()?.takeIf { (it.tx.amount < 0) != (e.tx.amount < 0) }
    if (one != null) PaybackDialog(shown, if (e.tx.amount > 0) e else one, if (e.tx.amount > 0) one else e, model, onClose, onDone)
    else CombineDialog(shown, e, others, model, onClose, onDone)
}

/** One bill and one payback, where part of the payback can be left for other bills. */
@Composable
private fun PaybackDialog(shown: Shown, payback: Entry, bill: Entry, model: AppModel, onClose: () -> Unit, onDone: () -> Unit) {
    val most = payback.net
    /** What the bill still costs. A payback can be larger, and then the bill turns into a plus. */
    val open = maxOf(-bill.net, 0)
    var text by remember { mutableStateOf(Money.format(most).removeSuffix("\u00a0€")) }
    val cents = Money.parse(text)
    val valid = cents != null && cents in 1..most
    // Merging replaces an earlier merge of the same two, so what was already merged is added on top.
    val already = Merging.merged(shown.ledger, payback.tx.id, bill.tx.id)
    AlertDialog(
        onClose,
        title = { Text("Merge into ${bill.title}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, { text = it }, label = { Text("Amount in €") }, singleLine = true, isError = !valid,
                    supportingText = { Text("At most ${Money.format(most)}. Enter less to split a payback.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (valid) {
                    val after = bill.net + cents
                    Text(if (after > 0) "${bill.title} then shows as ${Money.format(after, sign = true)}." else "${bill.title} then costs you ${Money.format(-after)}.")
                }
                if (open in 1..<most) TextButton({ text = Money.format(open).removeSuffix("\u00a0€") }) { Text("Only merge ${Money.format(open)}") }
            }
        },
        confirmButton = { TextButton({ model.merge(payback.tx.id, bill.tx.id, already + cents!!); onDone() }, enabled = valid) { Text("Merge") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun CombineDialog(shown: Shown, e: Entry, others: List<Entry>, model: AppModel, onClose: () -> Unit, onDone: () -> Unit) {
    val ids = others.map { it.tx.id }
    val result = remember(shown, ids) { Overview(Merging.combine(shown.ledger, e.tx.id, ids)).entry(e.tx.id)!! }
    val grouped = result.parts.size > e.parts.size
    var name by remember { mutableStateOf(result.title) }
    AlertDialog(
        onClose,
        title = { Text(if (grouped || e.tx.amount > 0) "Merge into one?" else "Merge into ${result.title}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (result.kind == EntryKind.SPENDING) Text("Together they cost you ${Money.format(-result.net)}.")
                else if (e.tx.amount < 0) Text("Together they show as ${Money.format(result.net, sign = true)}.")
                else if (result.net == 0L) Text("All of it is merged into bills.")
                else Text("${Money.format(result.net)} stay as money received.")
                if (grouped) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    Text("Counts in ${java.time.YearMonth.from(e.tx.date).label()} as ${e.categoryName}.".takeIf { result.kind == EntryKind.SPENDING } ?: "Counts in ${java.time.YearMonth.from(e.tx.date).label()}.")
                }
            }
        },
        confirmButton = { TextButton({ model.combine(e.tx.id, ids, name.takeIf { grouped && it.trim() != result.title }); onDone() }) { Text("Merge") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
