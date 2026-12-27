package de.laicai.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.Money
import de.laicai.core.Splitting
import de.laicai.core.categories
import de.laicai.core.current
import de.laicai.core.fullNameOf

private fun Long.plain() = Money.format(this).removeSuffix("\u00a0€")

/**
 * Spreads one purchase over several categories. The last part always takes the rest, so the parts
 * add up whatever is typed into the others. Nothing changes until it is saved.
 */
@Composable
fun SplitScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onCategory: (Category) -> Unit) {
    val e = shown.overview.entry(id) ?: return onBack()
    val ledger = shown.ledger
    val total = -e.net
    val before = e.split.map { it.second }.ifEmpty { Splitting.evenly(total, 2) }
    // A new split starts with the category the purchase has now and an empty one, which is up next.
    var ids by rememberSaveable { mutableStateOf(e.split.map { it.first.id }.ifEmpty { listOf(e.category.id, "") }) }
    var texts by rememberSaveable { mutableStateOf(before.dropLast(1).map { it.plain() }) }
    var open by rememberSaveable { mutableIntStateOf(if (e.split.isEmpty()) 1 else 0) }

    // A category can be deleted while a new one is being added from here.
    val parts = ids.map { if (it.isEmpty()) null else ledger.current(Category(it)) }
    val typed = texts.map { Money.parse(it)?.takeIf { cents -> cents in 1 until total } }
    val rest = if (null in typed) null else (total - typed.sumOf { it!! }).takeIf { it > 0 }
    val cents = typed + rest
    val valid = null !in cents && null !in parts && parts.toSet().size == parts.size

    fun evenly(count: Int) { texts = Splitting.evenly(total, count).dropLast(1).map { it.plain() } }
    fun add() {
        texts = texts + Splitting.evenly(rest!!, 2)[0].plain()
        ids = ids + ""
        open = ids.lastIndex
    }
    fun remove(i: Int) {
        // Its money goes to the rest. Without the last part, the one before it becomes the rest.
        texts = texts.filterIndexed { t, _ -> t != minOf(i, texts.lastIndex) }
        ids = ids.filterIndexed { p, _ -> p != i }
        open = if (open > i) open - 1 else minOf(open, ids.lastIndex)
    }
    /** Every category can only be used once, so taking one from another part swaps the two. */
    fun choose(category: Category) {
        val other = parts.indexOf(category)
        val old = ids[open]
        ids = ids.mapIndexed { i, c -> if (i == open) category.id else if (i == other) old else c }
    }
    fun save() {
        val amounts = parts.map { it!! }.zip(cents.map { it!! })
        // Saving the same amounts again would only round the shares.
        if (amounts != e.split) model.splitPurchase(id, amounts)
        onBack()
    }

    val scheme = MaterialTheme.colorScheme
    Page {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton("arrow-left", "Back", onBack)
                Text("Split", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
                if (ledger.splits.containsKey(id)) TextButton({ model.unsplitPurchase(id); onBack() }) { Text("Don't split") }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(e.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Amount(total, style = MaterialTheme.typography.titleLarge)
                }
                SplitBar(parts.map { if (it == null) scheme.surfaceContainerHighest else categoryColor(it) }, cents.map { it ?: 0 })
                Column(Modifier.padding(12.dp, 12.dp, 12.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
                    for (i in parts.indices) {
                        val category = parts[i]
                        val on = i == open
                        val shape = RoundedCornerShape(22.dp)
                        val name = category?.let { ledger.fullNameOf(it) } ?: "Choose a category"
                        Row(
                            Modifier.fillMaxWidth().pressable(shape, scheme.surfaceVariant, Role.RadioButton) { open = i }
                                .then(if (on) Modifier.border(3.dp, scheme.onBackground, shape) else Modifier).semantics { selected = on }
                                .heightIn(min = 72.dp).padding(start = 14.dp, end = if (parts.size > 2) 4.dp else 14.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                        ) {
                            if (category == null) Badge("dots", scheme.surfaceContainerHighest) else CategoryBadge(category, label = null)
                            Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = if (category == null) scheme.onSurfaceVariant else Color.Unspecified)
                            val number = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                            if (i < texts.size) OutlinedTextField(
                                texts[i], { new -> texts = texts.mapIndexed { t, old -> if (t == i) new else old } },
                                Modifier.width(122.dp).semantics { contentDescription = "Amount for part ${i + 1}" },
                                textStyle = number, singleLine = true, suffix = { Text("€") }, isError = typed[i] == null || rest == null, shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            ) else Column(Modifier.padding(end = if (parts.size > 2) 0.dp else 4.dp), horizontalAlignment = Alignment.End) {
                                Text("Rest", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                if (rest != null) Amount(rest, style = number) else Text("–", style = number, color = scheme.error)
                            }
                            if (parts.size > 2) GlyphButton("x", "Remove part ${i + 1}", { remove(i) })
                        }
                    }
                }
                if (rest == null) Text(
                    "The parts have to stay below ${Money.format(total)}, so something is left for the last one.",
                    Modifier.padding(20.dp, 10.dp, 20.dp, 0.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.error,
                )
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    TextButton({ add() }, enabled = parts.size < minOf(Splitting.MAX_PARTS, ledger.categories.size) && (rest ?: 0) > 1) { Text("Add a part") }
                    TextButton({ evenly(parts.size) }, enabled = total >= parts.size) { Text("Same for each") }
                }
                SectionTitle(parts[open]?.let { ledger.fullNameOf(it) } ?: "Choose a category", Modifier.padding(bottom = 4.dp))
                CategoryPicker(parts[open], { parent -> model.newCategory(parent)?.let { choose(it); onCategory(it) } }) { choose(it) }
                PageEnd()
            }
            BigButton("Save", "check", { save() }, enabled = valid)
        }
    }
}

/** The purchase as one bar in the colors of its parts. */
@Composable
private fun SplitBar(colors: List<Color>, cents: List<Long>) {
    val sum = cents.sum().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(26.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Arrangement.spacedBy(3.dp)) {
        for (i in colors.indices) {
            val part by animateFloatAsState(cents[i].toFloat() / sum, bouncy(), label = "part")
            if (part > 0.001f) Box(Modifier.weight(part).fillMaxHeight().background(colors[i]))
        }
    }
}
