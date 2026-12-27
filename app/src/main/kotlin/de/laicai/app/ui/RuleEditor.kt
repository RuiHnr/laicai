package de.laicai.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.CategoryRule
import de.laicai.core.CategoryRules
import de.laicai.core.Condition
import de.laicai.core.Condition.Field
import de.laicai.core.Condition.Test
import de.laicai.core.Ledger
import de.laicai.core.MergeRule
import de.laicai.core.MergeRules
import de.laicai.core.Money
import de.laicai.core.RuleMatch
import de.laicai.core.RulePart
import de.laicai.core.Timing
import de.laicai.core.Timing.Span
import de.laicai.core.current
import de.laicai.core.fullNameOf
import de.laicai.core.isComplete
import de.laicai.core.match
import de.laicai.core.nameOf
import de.laicai.core.names
import de.laicai.core.search
import de.laicai.core.titleOf
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val Field.label
    get() = when (this) {
        Field.NAME -> "Name"
        Field.PURPOSE -> "Purpose"
        Field.AMOUNT -> "Amount"
        Field.DAY -> "Day"
        Field.DIRECTION -> "In or out"
        Field.ACCOUNT -> "Account"
        Field.IBAN -> "IBAN"
    }

/** A condition as you would say it. */
fun Condition.sentence(ledger: Ledger): String {
    if (!isComplete) return "${field.label}\u2026"
    val low = from
    val high = to
    return when (field) {
        Field.NAME, Field.PURPOSE, Field.IBAN -> "${field.label} ${when (test) { Test.CONTAINS -> "contains"; Test.IS -> "is"; Test.NOT -> "doesn't contain" }} \u201c${text.trim()}\u201d"
        Field.AMOUNT -> when {
            low == null -> "At most ${Money.format(high!!)}"
            high == null -> "At least ${Money.format(low)}"
            low == high -> "Exactly ${Money.format(low)}"
            else -> "${Money.format(low)} to ${Money.format(high)}"
        }
        Field.DAY -> when {
            low == null -> "Until day $high of the month"
            high == null -> "From day $low of the month"
            low == high -> "On day $low of the month"
            else -> "Day $low to $high of the month"
        }
        Field.DIRECTION -> if (text == Condition.SPENT) "Money you spent" else "Money you received"
        Field.ACCOUNT -> ledger.accounts.find { it.id == text }?.let { "From ${ledger.accounts.nameOf(it)}" } ?: "From an account that is gone"
    }
}

/** A part as one line: "Name contains Alice and at most 20 €, or ...". */
fun RulePart.sentence(ledger: Ledger): String = where.orEmpty().sentence(ledger)

fun List<List<Condition>>.sentence(ledger: Ledger): String = joinToString(", or ") { block -> block.joinToString(" and ") { c -> c.sentence(ledger).let { if (c.field == Field.IBAN) it else it.replaceFirstChar(Char::lowercase) } } }
    .replaceFirstChar(Char::uppercase)

fun Timing.sentence(parts: Int): String = when (span) {
    Span.DAY -> "On the same day"
    Span.WEEK -> "In the same week"
    Span.MONTH -> "In the same month"
    Span.DAYS -> if (days == 1) "At most 1 day apart" else "At most $days days apart"
} + if (parts < 2) "" else if (all) ", all that match" else ", only the closest"

private val ruleSaver = Saver<MergeRule, String>({ Json.encodeToString(MergeRule.serializer(), it) }, { Json.decodeFromString(MergeRule.serializer(), it) })
private val categoryRuleSaver = Saver<CategoryRule, String>({ Json.encodeToString(CategoryRule.serializer(), it) }, { Json.decodeFromString(CategoryRule.serializer(), it) })

/** What a rule finds, worked out next to the screen so that typing stays smooth. */
private class Preview(val rule: MergeRule, val counts: List<Int?>, val matches: List<RuleMatch>)

/** Starts a rule: first what it should do, then its conditions. Switching keeps what was filled in. */
@Composable
fun NewRuleEditor(shown: Shown, model: AppModel, merge: Boolean, onMerge: (Boolean) -> Unit, onBack: () -> Unit, onCategory: (Category) -> Unit) {
    val sorting = rememberSaveable(stateSaver = categoryRuleSaver) { mutableStateOf(CategoryRules.blank(shown.ledger)) }
    val merging = rememberSaveable(stateSaver = ruleSaver) { mutableStateOf(MergeRules.blank(shown.ledger)) }
    val merges by rememberUpdatedState(merge)
    val switch by rememberUpdatedState(onMerge)
    // It moves from one editor to the other, so that its highlight can glide.
    val kind = remember { movableContentOf {
        Choice(listOf("Categorize" to false, "Merge" to true), merges) { next ->
            val first = merging.value.parts.first()
            if (next && !merges) merging.value = merging.value.copy(parts = listOf(first.copy(where = sorting.value.where)) + merging.value.parts.drop(1))
            if (!next && merges) sorting.value = sorting.value.copy(where = first.where.orEmpty())
            switch(next)
        }
    } }
    if (merge) MergeRuleEditor(shown, merging, model, onBack, kind) else CategoryRuleEditor(shown, sorting, model, onBack, onCategory, kind)
}

@Composable
fun MergeRuleEditor(shown: Shown, start: MergeRule, model: AppModel, onBack: () -> Unit) =
    MergeRuleEditor(shown, rememberSaveable(stateSaver = ruleSaver) { mutableStateOf(start) }, model, onBack)

@Composable
fun CategoryRuleEditor(shown: Shown, start: CategoryRule, model: AppModel, onBack: () -> Unit, onCategory: (Category) -> Unit) =
    CategoryRuleEditor(shown, rememberSaveable(stateSaver = categoryRuleSaver) { mutableStateOf(start) }, model, onBack, onCategory)

@Composable
private fun EditorFrame(title: String, onBack: () -> Unit, onDelete: (() -> Unit)?, save: String, canSave: Boolean, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Page {
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton("arrow-left", "Back", onBack)
            Text(title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            if (onDelete != null) GlyphButton("trash", "Delete this rule", onDelete)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            content()
            PageEnd()
        }
        BigButton(save, "check", onSave, enabled = canSave)
    }
}

/** What a category rule does, worked out next to the screen like [Preview]. */
private class Sorting(val rule: CategoryRule, val count: Int?, val effect: CategoryRules.Effect)

/** Builds or changes a rule that sorts single transactions into a category. Nothing happens until it is saved. */
@Composable
private fun CategoryRuleEditor(shown: Shown, state: MutableState<CategoryRule>, model: AppModel, onBack: () -> Unit, onCategory: (Category) -> Unit, kind: @Composable () -> Unit = {}) {
    val ledger = shown.ledger
    var rule by state
    val known = remember { ledger.categoryRules.any { it.id == rule.id } }
    var open by rememberSaveable { mutableStateOf<String?>(if (rule.where.isComplete) null else "0.0.0") }
    var income by rememberSaveable { mutableStateOf(rule.category?.isIncome == true) }
    // What is ticked off changes nothing about what is found.
    val searched = rule.copy(skip = emptySet())
    val preview by produceState<Sorting?>(null, shown, searched) {
        delay(120)
        value = withContext(Dispatchers.Default) { Sorting(searched, if (searched.where.isComplete) CategoryRules.count(shown.overview, searched) else null, CategoryRules.effect(ledger, searched)) }
    }
    val current = preview?.takeIf { it.rule == searched }
    val sorted = preview?.effect?.sorted.orEmpty()
    // Only those that don't have the category yet.
    val new = sorted.count { it.entry.tx.id !in rule.skip && shown.overview.entry(it.entry.tx.id)?.category != rule.category }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    EditorFrame(
        if (known) "Change rule" else "New rule", onBack, if (known) ({ model.deleteCategoryRule(rule.id); onBack() }) else null,
        if (new == 0 || !rule.isComplete) "Save rule" else "Save and sort $new", rule.isComplete && current != null, { model.saveCategoryRule(rule); onBack() },
    ) {
        kind()
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp)) {
            // The category already says whether the money was spent or received.
            PartCard(shown, 0, "Transaction", rule.where, preview?.count, open, { open = it }, { rule = rule.copy(where = it) }, null, Field.entries - Field.DIRECTION)
        }
        SectionTitle(rule.category?.let { "Goes into ${ledger.fullNameOf(ledger.current(it))}" } ?: "Goes into")
        Choice(listOf("Spent" to false, "Received" to true), income) { if (it != income) { income = it; rule = rule.copy(category = null) } }
        Box(Modifier.padding(top = 10.dp)) {
            key(income) {
                CategoryPicker(rule.category?.let(ledger::current), { parent -> model.newCategory(parent, income)?.let { rule = rule.copy(category = it); onCategory(it) } }, income) { rule = rule.copy(category = it) }
            }
        }
        SectionTitle("What it sorts")
        val effect = preview?.effect
        if (!rule.isComplete) Text(if (rule.where.isComplete) "Choose a category to see it here." else "Fill in every condition to see it here.", Modifier.padding(horizontal = 20.dp), color = muted)
        else if (current != null && sorted.isEmpty()) Text("Nothing changes now. New transactions are sorted when they arrive.", Modifier.padding(horizontal = 20.dp), color = muted)
        if (rule.isComplete && effect != null) {
            for (s in sorted.take(SHOWN)) {
                val id = s.entry.tx.id
                val on = id !in rule.skip
                SortedRow(s, ledger.fullNameOf(s.before), on) { rule = rule.copy(skip = if (on) rule.skip + id else rule.skip - id) }
            }
            if (sorted.size > SHOWN) Text("And ${sorted.size - SHOWN} earlier ones.", Modifier.padding(20.dp, 8.dp), color = muted)
            if (effect.byHand > 0) Text("${effect.byHand} you sorted yourself ${if (effect.byHand == 1) "stays as it is" else "stay as they are"}.", Modifier.padding(20.dp, 8.dp, 20.dp, 0.dp), color = muted)
            if (effect.higher > 0) Text("${effect.higher} ${if (effect.higher == 1) "belongs" else "belong"} to a rule higher up.", Modifier.padding(20.dp, 8.dp, 20.dp, 0.dp), color = muted)
        }
    }
}

/** A transaction the rule sorts, with the category it would have otherwise. */
@Composable
private fun SortedRow(s: CategoryRules.Sorted, before: String, on: Boolean, onToggle: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClick = onToggle).padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, { onToggle() })
        Column(Modifier.weight(1f)) {
            Text(s.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text("${s.entry.tx.date.inRow()}, ${if (on) "instead of" else "stays in"} $before", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Amount(s.entry.net, Modifier.padding(start = 10.dp), sign = true, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
    }

/** Builds or changes a rule that merges. Nothing happens until it is saved. */
@Composable
private fun MergeRuleEditor(shown: Shown, state: MutableState<MergeRule>, model: AppModel, onBack: () -> Unit, kind: @Composable () -> Unit = {}) {
    val ledger = shown.ledger
    var rule by state
    val known = remember { ledger.mergeRules.any { it.id == rule.id } }
    var open by rememberSaveable { mutableStateOf<String?>(if (rule.isComplete) null else "0.0.0") }
    var without by rememberSaveable { mutableStateOf(listOf<String>()) }
    val timing = rule.timing ?: Timing()
    // The name changes nothing about what is found.
    val searched = rule.copy(name = null)
    val preview by produceState<Preview?>(null, shown, searched) {
        delay(120)
        value = withContext(Dispatchers.Default) {
            val counts = searched.parts.map { p ->
                val where = p.where.orEmpty()
                if (where.any { block -> block.any { !it.isComplete } }) null else ledger.txs.count { it.id !in ledger.deleted && where.match(ledger, it) }
            }
            Preview(searched, counts, MergeRules.find(ledger, searched))
        }
    }
    val current = preview?.takeIf { it.rule == searched }
    val chosen = preview?.matches.orEmpty().filter { it.leadId !in without }

    fun setPart(i: Int, where: List<List<Condition>>) { rule = rule.copy(parts = rule.parts.mapIndexed { p, part -> if (p == i) part.copy(where = where) else part }) }
    fun setTiming(next: Timing) { rule = rule.copy(timing = next) }
    fun save() {
        val skip = preview?.matches.orEmpty().filter { it.leadId in without }.flatMap { it.otherIds }
        model.saveRule(rule.copy(name = rule.name?.trim()?.ifEmpty { null }), skip)
        onBack()
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    EditorFrame(
        if (known) "Change rule" else "New rule", onBack, null,
        if (chosen.isEmpty() || !rule.isComplete) "Save rule" else "Save and merge ${chosen.size}", rule.isComplete && current != null, ::save,
    ) {
        kind()
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
            rule.parts.forEachIndexed { i, part ->
                PartCard(
                    shown, i, "${ordinals[i]} transaction", part.where.orEmpty(), preview?.counts?.getOrNull(i), open, { open = it }, { setPart(i, it) },
                    onRemove = if (rule.parts.size < 2) null else ({
                        rule = rule.copy(parts = rule.parts.filterIndexed { p, _ -> p != i }, timing = if (rule.parts.size == 2) timing.copy(all = true) else timing)
                        open = null
                    }),
                )
            }
        }
        if (rule.parts.size < MergeRule.MAX_PARTS) TextButton({
            rule = rule.copy(parts = rule.parts + MergeRules.blankPart())
            open = "${rule.parts.lastIndex}.0.0"
        }, Modifier.padding(horizontal = 8.dp)) { Text("Add another transaction") }
        if (rule.parts.size == 1) Text("Everything that matches is merged into one.", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = muted)

        SectionTitle("In the same", Modifier.padding(top = 0.dp))
        Choice(listOf("Day" to Span.DAY, "Week" to Span.WEEK, "Month" to Span.MONTH, "Custom" to Span.DAYS), timing.span) { setTiming(timing.copy(span = it)) }
        if (timing.span == Span.DAYS) NumberField("At most this many days apart", timing.days.toLong(), Modifier.fillMaxWidth().padding(16.dp, 4.dp), bad = timing.days !in 1..MergeRule.MAX_DAYS, parse = String::toLongOrNull, show = Long::toString) {
            setTiming(timing.copy(days = it?.coerceIn(-1, 9999)?.toInt() ?: -1))
        }
        if (rule.parts.size > 1) {
            SectionTitle("If several match")
            Choice(listOf("Merge all" to true, "Only the closest" to false), timing.all) { setTiming(timing.copy(all = it)) }
        }
        OutlinedTextField(rule.name.orEmpty(), { rule = rule.copy(name = it.ifEmpty { null }) }, Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 0.dp), label = { Text("Name (optional)") }, singleLine = true, shape = RoundedCornerShape(18.dp))

        SectionTitle("What it merges now")
        val matches = preview?.matches.orEmpty()
        if (!rule.isComplete) Text("Fill in every condition to see it here.", Modifier.padding(horizontal = 20.dp), color = muted)
        else if (current != null && matches.isEmpty()) Text("Nothing yet. New transactions merge when they arrive.", Modifier.padding(horizontal = 20.dp), color = muted)
        else for (match in matches.take(SHOWN)) {
            val on = match.leadId !in without
            MatchRow(shown, match, on) { without = if (on) without + match.leadId else without - match.leadId }
        }
        if (matches.size > SHOWN) Text("And ${matches.size - SHOWN} earlier ones.", Modifier.padding(20.dp, 8.dp), color = muted)
    }
}

/** More would make the screen slow, and nobody reads that far. */
private const val SHOWN = 60

private val ordinals = listOf("First", "Second", "Third", "Fourth", "Fifth", "Sixth")

/** The conditions for one of the transactions. The one in [open] ("part.block.place") can be changed, the others are sentences. */
@Composable
private fun PartCard(
    shown: Shown, index: Int, title: String, where: List<List<Condition>>, count: Int?, open: String?, onOpen: (String?) -> Unit,
    onChange: (List<List<Condition>>) -> Unit, onRemove: (() -> Unit)?, fields: List<Field> = Field.entries,
) {
    val scheme = MaterialTheme.colorScheme
    /** The condition whose connector was just switched. That one is drawn anew in another place, but glides from where it was. */
    var switched by remember { mutableStateOf<Int?>(null) }
    val starts = where.runningFold(0) { sum, block -> sum + block.size }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(scheme.surfaceVariant).animateContentSize().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (count != null) Text(if (count == 1) "1 match" else "$count matches", Modifier.padding(end = if (onRemove == null) 12.dp else 0.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            if (onRemove != null) GlyphButton("x", "Remove ${title.lowercase()}", onRemove)
        }
        where.forEachIndexed { b, block ->
            block.forEachIndexed { c, condition ->
                val place = "$index.$b.$c"
                fun put(next: Condition) = onChange(where.replaced(b, block.replaced(c, next)))
                if (c > 0) Connector(false, switched == starts[b] + c, { switched = null }) {
                    switched = starts[b] + c
                    onChange(where.take(b) + listOf(block.take(c), block.drop(c)) + where.drop(b + 1))
                    onOpen(null)
                }
                else if (b > 0) Connector(true, switched == starts[b], { switched = null }) {
                    switched = starts[b]
                    onChange(where.take(b - 1) + listOf(where[b - 1] + block) + where.drop(b + 1))
                    onOpen(null)
                }
                Column(Modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.background)) {
                    val sentence = condition.sentence(shown.ledger)
                    Row(
                        Modifier.fillMaxWidth().clickable(onClickLabel = if (open == place) "Close" else "Change") { onOpen(if (open == place) null else place) }.heightIn(min = 52.dp).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(sentence, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge, color = if (condition.isComplete) scheme.onSurface else scheme.onSurfaceVariant)
                        if (where.size > 1 || block.size > 1) GlyphButton("x", "Remove condition: $sentence", {
                            onChange(where.replaced(b, block.filterIndexed { i, _ -> i != c }).filter { it.isNotEmpty() })
                            onOpen(null)
                        })
                    }
                    if (open == place) ConditionFields(shown, condition, fields, { onOpen(null) }, ::put)
                }
            }
        }
        TextButton({
            val last = where.lastIndex
            onChange(where.replaced(last, where[last] + Condition()))
            onOpen("$index.$last.${where[last].size}")
        }, Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "Add a condition to the ${title.lowercase()}" }) { Text("Add a condition") }
    }
}

private fun <T> List<T>.replaced(at: Int, item: T) = mapIndexed { i, old -> if (i == at) item else old }

/** Joins two conditions. "Or" gets lines, because it splits the conditions into blocks. If it was [switched] just now, its highlight still starts at the other word. */
@Composable
private fun Connector(or: Boolean, switched: Boolean, onShown: () -> Unit, onChange: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val scheme = MaterialTheme.colorScheme
    if (or) HorizontalDivider(Modifier.weight(1f), color = scheme.outline)
    var shown by remember { mutableStateOf(or != switched) }
    LaunchedEffect(or) { shown = or; if (switched) onShown() }
    Choice(listOf("and" to false, "or" to true), shown, Modifier.width(120.dp), scheme.surfaceContainerHighest, 40.dp, 14.dp) { if (it != or) onChange() }
    if (or) HorizontalDivider(Modifier.weight(1f), color = scheme.outline)
}

@Composable
private fun ConditionFields(shown: Shown, condition: Condition, fields: List<Field>, onDone: () -> Unit, onChange: (Condition) -> Unit) = Column(Modifier.padding(bottom = 10.dp)) {
    val ledger = shown.ledger
    val side = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(14.dp, 2.dp), Arrangement.spacedBy(8.dp)) {
        for (f in Field.entries) if ((f in fields || f == condition.field) && (f != Field.ACCOUNT || ledger.accounts.isNotEmpty())) Pill(f == condition.field, {
            if (f != condition.field) onChange(Condition(f, text = if (f == Field.DIRECTION) Condition.SPENT else if (f == Field.ACCOUNT) ledger.accounts.first().id else ""))
        }, role = Role.RadioButton) { Text(f.label, style = MaterialTheme.typography.labelLarge) }
    }
    when (condition.field) {
        Field.NAME, Field.PURPOSE, Field.IBAN -> {
            Choice(listOf("Contains" to Test.CONTAINS, "Is exactly" to Test.IS, "Without" to Test.NOT), condition.test) { onChange(condition.copy(test = it)) }
            // The keyboard would cover the names below the field.
            val view = remember { BringIntoViewRequester() }
            var typing by remember { mutableStateOf(false) }
            val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
            LaunchedEffect(typing, keyboard, condition.text) { if (typing) view.bringIntoView() }
            Column(Modifier.bringIntoViewRequester(view)) {
                OutlinedTextField(
                    condition.text, { onChange(condition.copy(text = it)) }, side.onFocusChanged { typing = it.isFocused }.semantics { contentDescription = "${condition.field.label} to look for" },
                    singleLine = true, placeholder = { Text(if (condition.field == Field.NAME) "Shop or person" else if (condition.field == Field.IBAN) "DE\u2026" else "Words in the purpose") }, shape = RoundedCornerShape(18.dp),
                )
                if (condition.field == Field.NAME) NameIdeas(shown, condition.text) { onChange(condition.copy(text = it)); onDone() }
            }
        }
        Field.AMOUNT -> Row(side.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
            val bad = condition.from != null && condition.to != null && !condition.isComplete
            NumberField("From €", condition.from, Modifier.weight(1f), bad, Money::parse, Long::plainCents) { onChange(condition.copy(from = it)) }
            NumberField("To €", condition.to, Modifier.weight(1f), bad, Money::parse, Long::plainCents) { onChange(condition.copy(to = it)) }
        }
        Field.DAY -> Row(side.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
            NumberField("From day", condition.from, Modifier.weight(1f), condition.from?.let { it !in 1..31 } == true, String::toLongOrNull, Long::toString) { onChange(condition.copy(from = it)) }
            NumberField("To day", condition.to, Modifier.weight(1f), condition.to?.let { it !in 1..31 } == true, String::toLongOrNull, Long::toString) { onChange(condition.copy(to = it)) }
        }
        Field.DIRECTION -> Choice(listOf("Spent" to Condition.SPENT, "Received" to Condition.RECEIVED), condition.text) { onChange(condition.copy(text = it)) }
        Field.ACCOUNT -> Row(Modifier.horizontalScroll(rememberScrollState()).padding(14.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
            for (a in ledger.accounts) Pill(a.id == condition.text, { onChange(condition.copy(text = a.id)) }, role = Role.RadioButton) { AccountPillContent(ledger.accounts, a) }
        }
    }
}

private fun Long.plainCents() = Money.format(this).removeSuffix("\u00a0€")

/** A number that may be missing. What can't be read becomes -1, which no condition accepts. */
@Composable
private fun NumberField(label: String, value: Long?, modifier: Modifier, bad: Boolean, parse: (String) -> Long?, show: (Long) -> String, onChange: (Long?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value?.takeIf { it >= 0 }?.let(show).orEmpty()) }
    OutlinedTextField(
        text, { text = it; onChange(if (it.isBlank()) null else parse(it.trim())?.takeIf { n -> n >= 0 } ?: -1) }, modifier, label = { Text(label) }, singleLine = true,
        isError = bad || value == -1L, shape = RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Names from your transactions as they show in the app, so that nobody has to remember how the bank spells them. */
@Composable
private fun NameIdeas(shown: Shown, typed: String, onPick: (String) -> Unit) {
    val names = remember(shown) { shown.overview.names() }
    val ideas = remember(names, typed) { names.search(typed).take(IDEAS) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(14.dp, 6.dp, 14.dp, 0.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceVariant)) {
        for (n in ideas) Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Look for this name", role = Role.Button) { onPick(n.title) }.heightIn(min = 46.dp).padding(horizontal = 14.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Text(n.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text("${n.count}\u00d7", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

private const val IDEAS = 4

/** One merge the rule would make, with every transaction by name and day. */
@Composable
private fun MatchRow(shown: Shown, match: RuleMatch, on: Boolean, onToggle: () -> Unit) {
    val entries = remember(shown, match) { (listOf(match.leadId) + match.otherIds).mapNotNull(shown.overview::shownIn).distinctBy { it.tx.id }.sortedBy { it.tx.date } }
    if (entries.isEmpty()) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClick = onToggle).padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, { onToggle() })
        Column(Modifier.weight(1f)) {
            Text(YearMonth.from(entries.first().tx.date).label(), style = MaterialTheme.typography.bodyLarge)
            for (e in entries.take(LINES)) Text("${e.tx.date.inRow()}: ${Money.format(e.net, sign = true)} ${e.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = muted)
            if (entries.size > LINES) Text("and ${entries.size - LINES} more", style = MaterialTheme.typography.bodyMedium, color = muted)
        }
        Amount(entries.sumOf { it.net }, Modifier.padding(start = 10.dp), sign = true, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}

private const val LINES = 6
