package de.laicai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.CategoryRule
import de.laicai.core.CategoryRules
import de.laicai.core.Condition
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Ledger
import de.laicai.core.Merchants
import de.laicai.core.MergeRule
import de.laicai.core.MergeRules
import de.laicai.core.Money
import de.laicai.core.Overview
import de.laicai.core.RulePart
import de.laicai.core.ShopCategory
import de.laicai.core.current
import de.laicai.core.fullNameOf
import de.laicai.core.shopCategories
import java.time.YearMonth

private fun MergeRule.title(ledger: Ledger): String = name ?: if (!isCustom) parts.map { ledger.merchantNames[it.key] ?: it.title }.distinct().joinToString(" + ")
else parts.map { p ->
    // The name says most, and the rest is one tap away.
    val blocks = p.where.orEmpty()
    val names = blocks.mapNotNull { block -> block.find { it.field == Condition.Field.NAME && it.test != Condition.Test.NOT }?.text?.trim() }
    if (names.isNotEmpty() && names.size == blocks.size) names.distinct().joinToString(" or ") else p.sentence(ledger)
}.distinct().joinToString(" + ")

/** A transaction that looks like this part, for its picture. */
private fun Overview.example(part: RulePart): Entry? = entries.find { (it.tx.amount < 0) == (part.amount < 0) && Merchants.key(it.tx) == part.key }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleFrame(title: String, onBack: () -> Unit, onRename: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, bottom: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) = Page {
    Scaffold(
        topBar = { TopAppBar({ Text(title, maxLines = 1) }, navigationIcon = { GlyphButton("arrow-left", "Back", onBack) }, actions = {
            if (onRename != null) GlyphButton("pencil", "Rename", onRename)
            if (onDelete != null) GlyphButton("trash", "Delete this rule", onDelete)
        }, colors = pageBar()) },
        bottomBar = bottom, containerColor = Color.Transparent,
    ) {
        // The content ends below the title, where nothing covers what is scrolled away.
        Box(Modifier.padding(top = it.calculateTopPadding())) { content(PaddingValues(bottom = it.calculateBottomPadding() + 32.dp)) }
    }
}

/** All rules: those for categories or those that merge, each in groups that open and close. */
@Composable
fun RulesScreen(
    shown: Shown, model: AppModel, merge: Boolean, onMerge: (Boolean) -> Unit, onBack: () -> Unit,
    onNew: () -> Unit, onSorting: (String) -> Unit, onShop: (String) -> Unit, onRule: (String) -> Unit,
) = RuleFrame("Rules", onBack, bottom = { BigButton("New rule", "plus", onNew, Modifier.navigationBarsPadding()) }) { padding ->
    val sorting = shown.ledger.categoryRules
    val shops = remember(shown) { shown.overview.shopCategories() }
    val counts = remember(shown) { shown.overview.visible.mapNotNull { CategoryRules.of(shown.ledger, it)?.id }.groupingBy { it }.eachCount() }
    val (ownMerges, repeated) = shown.ledger.mergeRules.partition { it.isCustom }
    /** The groups that are closed, by their titles. */
    var closed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val lists = listOf(rememberLazyListState(), rememberLazyListState())

    fun LazyListScope.group(key: String, title: String, count: Int, about: String? = null, rows: LazyListScope.(Boolean) -> Unit) {
        if (count == 0) return
        val open = key !in closed
        item(key = key) { RuleGroup(title, count, about, open) { closed = if (open) closed + key else closed - key } }
        rows(open)
    }
    fun LazyListScope.merges(rules: List<MergeRule>, open: Boolean) = items(rules, key = { it.id }) { rule ->
        Folding(open) {
            val count = remember(shown, rule) { MergeRules.merged(shown.ledger, rule).count { it !in shown.ledger.deleted } }
            SettingsItem(rule.title(shown.ledger), "repeat", if (count == 1) "Merged once" else "Merged $count times", onClick = { onRule(rule.id) })
        }
    }

    Column(Modifier.fillMaxSize()) {
        Choice(listOf("Categorize" to false, "Merge" to true), merge, onChoose = onMerge)
        LazyColumn(Modifier.fillMaxSize(), lists[if (merge) 1 else 0], contentPadding = padding) {
            if (merge) {
                if (ownMerges.isEmpty() && repeated.isEmpty()) item { About("These rules merge what belongs together, such as rent and electricity, for transactions you have and for new ones. Set conditions here, or open merged transactions and tap \u201cAlways merge these\u201d.") }
                group("own merges", "Your own", ownMerges.size) { merges(ownMerges, it) }
                group("repeated", "Automatic", repeated.size, "From \u201cAlways merge these\u201d on a transaction.") { merges(repeated, it) }
            } else {
                if (sorting.isEmpty() && shops.isEmpty()) item { About("These rules put everything that fits into a category, for transactions you have and for new ones. Set conditions here, or choose a category on a transaction with \u201cSame for all\u201d on.") }
                group("own", "Your own", sorting.size, if (sorting.size > 1) "The highest match wins. Hold a rule to move it." else null) { open ->
                    item(key = "own rules") {
                        Folding(open) {
                            val row = @Composable { rule: CategoryRule -> SortingRule(rule, counts[rule.id] ?: 0) { onSorting(rule.id) } }
                            if (sorting.size == 1) row(sorting[0]) else ReorderGrid(sorting, 1, 92.dp, { order -> model.orderCategoryRules(order.map { it.id }) }, last = null) { row(it) }
                        }
                    }
                }
                group("shops", "Automatic", shops.size, "From \u201cSame for all\u201d on a transaction.${if (sorting.isEmpty()) "" else " Your own rules go first."}") { open ->
                    items(shops, key = ::shopPlace) { shop -> Folding(open) { SortingRow(shop.title, shop.category, shop.entries.size) { onShop(shopPlace(shop)) } } }
                }
            }
            item { PageEnd() }
        }
    }
}

@Composable
private fun About(text: String) = Text(text, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The title of a group of rules. A tap closes the group or opens it again. */
@Composable
private fun RuleGroup(title: String, count: Int, about: String?, open: Boolean, onToggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "group")
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp).clip(RoundedCornerShape(18.dp))
            .clickable(onClickLabel = if (open) "Close this group" else "Open this group", onClick = onToggle).semantics { stateDescription = if (open) "Open" else "Closed" }.padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Row(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (count == 1) "1 rule" else "$count rules", style = MaterialTheme.typography.bodyMedium, color = muted)
            Glyph("chevron-down", modifier = Modifier.rotate(turn), size = 22.dp, tint = muted)
        }
        if (about != null) Folding(open) { Text(about, style = MaterialTheme.typography.bodyMedium, color = muted) }
    }
}

/** The same movement as closing a day on the Transactions tab. */
@Composable
private fun Folding(open: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(open, enter = expandVertically(spring(0.9f, 420f)) + fadeIn(), exit = shrinkVertically(spring(1f, 520f)) + fadeOut(tween(140))) { content() }

/** A rule for a category, with its conditions in words. */
@Composable
private fun SortingRule(rule: CategoryRule, count: Int, onClick: () -> Unit) = LocalLedger.current.let { SortingRow(rule.where.sentence(it), it.current(rule.category ?: Category.OTHER), count, 85.dp, onClick) }

@Composable
private fun SortingRow(text: String, category: Category, count: Int, height: Dp = 66.dp, onClick: () -> Unit) {
    val ledger = LocalLedger.current
    Row(Modifier.rowCard().fillMaxWidth().height(height).clickable(onClick = onClick).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        CategoryBadge(category, label = null)
        Column(Modifier.weight(1f)) {
            Text(text, maxLines = if (height > 80.dp) 2 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text("${ledger.fullNameOf(category)}, ${if (count == 1) "1 transaction" else "$count transactions"}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Glyph("chevron-right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Finds the choice for a shop again while its category changes. */
private fun shopPlace(shop: ShopCategory) = "${if (shop.category.isIncome) "in" else "out"}:${shop.keys.min()}"

/** The category chosen for everything from one shop or person, which counts at once when it is changed. */
@Composable
fun ShopScreen(shown: Shown, place: String, model: AppModel, onBack: () -> Unit, onCategory: (Category) -> Unit, onConditions: (String) -> Unit, onOpen: (String) -> Unit) {
    val income = place.startsWith("in:")
    val shop = remember(shown, place) { shown.overview.shopCategories().find { it.category.isIncome == income && place.substringAfter(':') in it.keys } } ?: return onBack()
    // Any one from there will do to start from.
    val example = remember(shown, shop) { shown.overview.visible.find { (it.kind == EntryKind.INCOME) == income && it.tx.amount != 0L && Merchants.key(it.tx) in shop.keys } }
    RuleFrame(shop.title, onBack, onDelete = { model.deleteShopCategory(shop) }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                Text("Everything from here goes into ${shown.ledger.fullNameOf(shop.category)}, and new ones too.", Modifier.padding(20.dp, 0.dp, 20.dp, 14.dp), style = MaterialTheme.typography.bodyLarge)
                CategoryPicker(shop.category, { parent -> model.newCategory(parent, income)?.let { model.setShopCategory(shop, it); onCategory(it) } }, income) { model.setShopCategory(shop, it) }
                if (example != null) TextButton({ onConditions(example.tx.id) }, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) { Text("Set your own conditions") }
            }
            if (shop.entries.isNotEmpty()) item { SectionTitle("Sorted by this") }
            items(shop.entries, key = { it.tx.id }) { e -> EntryRow(e, { onOpen(e.tx.id) }, Modifier.slip(e, shop.entries), dated = true) }
            item { PageEnd() }
        }
    }
}

@Composable
fun RuleScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onEdit: () -> Unit, onOpen: (String) -> Unit) {
    val rule = shown.ledger.mergeRules.find { it.id == id } ?: return onBack()
    val merged = remember(shown, rule) { MergeRules.merged(shown.ledger, rule).mapNotNull(shown.overview::shownIn).filterNot(shown.overview::isDeleted) }
    var renaming by remember { mutableStateOf(false) }
    RuleFrame("Merge rule", onBack, { renaming = true }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                Text(rule.title(shown.ledger), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
                if (rule.isCustom) Conditions(shown, rule) else Parts(shown, rule) { part -> model.removeFromRule(id, part) }
                BigButton("Change rule", "pencil", onEdit)
                TextButton({ model.deleteRule(id) }, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) { Text("Delete this rule") }
                Text("What is merged already stays merged.", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (merged.isNotEmpty()) item { SectionTitle("Merged so far") }
            items(merged, key = { it.tx.id }) { e ->
                val hold = LocalHold.current
                MonthRow(e, Modifier.slip(e, merged).combinedClickable(onLongClickLabel = MORE, onLongClick = { hold(Held.Transaction(e.tx.id)) }) { onOpen(e.tx.id) }.padding(horizontal = 14.dp))
            }
            item { PageEnd() }
        }
    }
    if (renaming) NameDialog(rule.name.orEmpty(), "Leave it empty to use the original names.", { renaming = false }) { model.renameRule(id, it) }
}

/** Shows what the rule would merge now, before anything changes. */
@Composable
fun NewRuleScreen(shown: Shown, txId: String, model: AppModel, onBack: () -> Unit, onConditions: () -> Unit) {
    val rule = remember(shown, txId) { MergeRules.from(shown.ledger, txId) } ?: return onBack()
    val found = remember(shown, rule) { MergeRules.find(shown.ledger, rule) }
    val after = remember(shown, rule) { Overview(MergeRules.add(shown.ledger, rule)) }
    var without by rememberSaveable { mutableStateOf(listOf<String>()) }
    val count = found.count { it.leadId !in without }
    RuleFrame(
        "Always merge these", onBack,
        bottom = {
            BigButton(if (count == 0) "Merge new ones" else "Merge these and new ones", "repeat", {
                model.addRule(rule, found.filter { it.leadId in without }.flatMap { it.otherIds })
                onBack()
            }, Modifier.navigationBarsPadding())
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                Parts(shown, rule)
                Text("New ones merge by themselves when they arrive.", Modifier.padding(20.dp, 14.dp, 20.dp, 0.dp), style = MaterialTheme.typography.bodyLarge)
                TextButton(onConditions, Modifier.padding(horizontal = 8.dp)) { Text("Set your own conditions") }
                SectionTitle(if (found.isEmpty()) "No earlier ones to merge" else "Earlier ones")
            }
            items(found, key = { it.leadId }) { match ->
                val on = match.leadId !in without
                val toggle = { without = if (on) without + match.leadId else without - match.leadId }
                val entry = after.shownIn(match.leadId) ?: return@items
                Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClick = toggle).padding(start = 8.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { toggle() })
                    MonthRow(entry, Modifier.weight(1f))
                }
            }
            item { PageEnd() }
        }
    }
}

/** The conditions in words. */
@Composable
private fun Conditions(shown: Shown, rule: MergeRule) = Panel {
    for (part in rule.parts) Text(part.sentence(shown.ledger), Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.bodyLarge)
    rule.timing?.let { Text(it.sentence(rule.parts.size), Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Parts(shown: Shown, rule: MergeRule, onRemove: ((Int) -> Unit)? = null) = Panel {
    rule.parts.forEachIndexed { i, part ->
        val example = remember(shown, part) { shown.overview.example(part) }
        // With only two, removing one would be the same as deleting the rule.
        val remove = onRemove?.takeIf { rule.parts.size > 2 }?.let { { it(i) } }
        MergedRow(shown.ledger.merchantNames[part.key] ?: part.title, { example?.let { EntryBadge(it, 36.dp) } }, part.amount, null, "Stop merging ${part.title}", sign = part.amount > 0, onUndo = remove)
    }
}

/** One time the rule applied: the month, and every payment with its day and amount. */
@Composable
private fun MonthRow(entry: Entry, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(YearMonth.from(entry.tx.date).label(), style = MaterialTheme.typography.bodyLarge)
        val rows = entry.txs.map { it.date to it.amount } + entry.paybacks.map { it.tx.date to it.amount }
        for ((day, cents) in rows) Text("${day.short()}: ${Money.format(cents, sign = true)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Amount(entry.net, sign = true, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
}
