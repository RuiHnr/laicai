package de.laicai.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.EntryKind
import de.laicai.core.categories
import de.laicai.core.incomeCategories
import de.laicai.core.nameOf
import de.laicai.core.originalStyleOf
import de.laicai.core.siblings
import de.laicai.core.styleOf
import de.laicai.core.subcategories

/**
 * Pick a category at the top, or add one, then change its subcategories, name, color and icon.
 * Holding a category and dragging it changes the order. Everything is saved at once.
 */
@Composable
fun CategoryScreen(shown: Shown, first: String, model: AppModel, onBack: () -> Unit) {
    val ledger = shown.ledger
    var id by rememberSaveable { mutableStateOf(first) }
    val category = Category(id).let { c -> c.takeIf { it in ledger.siblings(it) && (it.parent ?: it) in ledger.siblings(it.top) } ?: ledger.categories.first() }
    val top = category.top
    val income = category.isIncome
    val mains = ledger.siblings(top)
    val subs = ledger.subcategories(top)
    val style = ledger.styleOf(category)
    val palette = LocalLaicaiColors.current.palette
    val scheme = MaterialTheme.colorScheme
    var deleting by remember { mutableStateOf(false) }
    Page {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton("arrow-left", "Back", onBack)
                Text("Categories", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
                val original = ledger.originalStyleOf(category)
                if (original != null && style != original) TextButton({ model.setStyle(category, original) }) { Text("Reset") }
                if (category != top || mains.size > 1) GlyphButton("trash", if (category == top) "Delete this category" else "Delete this subcategory", { deleting = true })
            }
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
                Choice(listOf("Spending" to false, "Income" to true), income) { if (it != income) id = (if (it) ledger.incomeCategories else ledger.categories).first().id }
                ReorderGrid(mains, 6, 60.dp, model::orderCategories, Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp), { NewCell { model.newCategory(income = income)?.let { id = it.id } } }) { c ->
                    Cell(c == top, Color.Transparent, ledger.nameOf(c), { id = c.id }) { CategoryBadge(c, size = badgeSize(c == top), label = null) }
                }
                Text("Hold and drag to change the order.", Modifier.padding(20.dp, 4.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)

                SectionTitle("Subcategories of ${ledger.nameOf(top)}")
                ReorderGrid(subs, 2, 60.dp, model::orderCategories, Modifier.padding(horizontal = 12.dp), {
                    SubPill(false, "Add one", { model.newCategory(top)?.let { id = it.id } }) { Glyph("plus", modifier = Modifier.padding(4.dp), size = 24.dp) }
                }) { c ->
                    // A second tap leads back to the main category.
                    SubPill(c == category, ledger.nameOf(c), { id = if (c == category) top.id else c.id }) { CategoryBadge(c, size = 32.dp, label = null) }
                }

                Column(Modifier.fillMaxWidth().padding(top = 28.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    CategoryBadge(category, size = 104.dp, label = null)
                    key(category) {
                        val original = Category.originalName(category)
                        NameField(ledger.categoryNames[category] ?: original.orEmpty(), original ?: if (category == top) Category.UNNAMED else Category.UNNAMED_SUB) { model.renameCategory(category, it) }
                    }
                }
                if (category == top) {
                    SectionTitle("Color")
                    Grid(rainbow) { i ->
                        Cell(i == style.color, palette[i], "Color ${i + 1}", { model.setStyle(category, style.copy(color = i)) }) {
                            if (i == style.color) Glyph("check", tint = palette[i].ink())
                        }
                    }
                }
                SectionTitle("Icon")
                Grid(AppIcons.forCategories) { name ->
                    val on = name == style.icon
                    Cell(on, if (on) palette[style.color] else scheme.surfaceVariant, name.replace('-', ' '), { model.setStyle(category, style.copy(icon = name)) }) {
                        Glyph(name, tint = if (on) palette[style.color].ink() else scheme.onSurface)
                    }
                }
                val gone = ledger.deletedCategories.keys.filter { if (it.parent == null) it.isIncome == income else it.parent == top }
                if (gone.isNotEmpty()) {
                    SectionTitle("Deleted, tap to bring back")
                    Grid(gone) { c -> Cell(false, Color.Transparent, "Bring back ${ledger.nameOf(c)}", { model.restoreCategory(c); id = c.id }) { CategoryBadge(c, label = null) } }
                }
                PageEnd()
            }
        }
    }
    if (deleting) DeleteDialog(shown, category, { deleting = false }) { model.deleteCategory(category, it); id = it.id }
}

/** Large and in the middle like a title, but it can be typed in. A new category starts with the keyboard open. */
@Composable
private fun NameField(name: String, hint: String, onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { if (name.isEmpty()) focus.requestFocus() }
    val style = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center)
    OutlinedTextField(
        text, { text = it.take(30); onChange(text) }, Modifier.fillMaxWidth().padding(horizontal = 40.dp).focusRequester(focus).semantics { contentDescription = "Category name" },
        textStyle = style, singleLine = true, shape = RoundedCornerShape(18.dp),
        placeholder = { Text(hint, Modifier.fillMaxWidth(), style = style) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { keyboard.clearFocus() }),
    )
}

/** Asks where the category's transactions go. */
@Composable
private fun DeleteDialog(shown: Shown, category: Category, onClose: () -> Unit, onDelete: (Category) -> Unit) {
    val ledger = shown.ledger
    // What was in a subcategory usually stays in the main one.
    val others = listOfNotNull(category.parent) + (ledger.siblings(category) - category)
    var into by remember { mutableStateOf(others.find { it == category.parent || it == Category.OTHER || it == Category.OTHER_INCOME } ?: others.first()) }
    val count = remember(shown, category) { shown.overview.entries.count { it.kind != EntryKind.TRANSFER && it.categories.any { c -> c == category || c.top == category } } }
    AlertDialog(
        onClose, title = { Text("Delete ${ledger.nameOf(category)}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(if (count == 1) "Its transaction moves to ${ledger.nameOf(into)}." else if (count > 0) "Its $count transactions move to ${ledger.nameOf(into)}." else "It has no transactions. New ones would go to ${ledger.nameOf(into)}.")
                for (four in others.chunked(4)) Row(Modifier.fillMaxWidth()) {
                    for (i in 0 until 4) Box(Modifier.weight(1f), Alignment.Center) {
                        four.getOrNull(i)?.let { c -> Cell(c == into, Color.Transparent, ledger.nameOf(c), { into = c }) { CategoryBadge(c, size = badgeSize(c == into), label = null) } }
                    }
                }
            }
        },
        confirmButton = { TextButton({ onDelete(into); onClose() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun <T> Grid(items: List<T>, cell: @Composable (T) -> Unit) = Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
    for (row in items.chunked(6)) Row(Modifier.fillMaxWidth()) {
        for (i in 0 until 6) Box(Modifier.weight(1f), Alignment.Center) { if (i < row.size) cell(row[i]) }
    }
}

@Composable
private fun Cell(on: Boolean, color: Color, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Box(
        modifier.size(50.dp).pressable(shape, color, Role.RadioButton, onHold, onClick).then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, shape) else Modifier)
.semantics { selected = on; contentDescription = label },
        Alignment.Center, content = content,
    )
}

@Composable
private fun badgeSize(chosen: Boolean): Dp = animateDpAsState(if (chosen) 38.dp else 44.dp, bouncy(), label = "badge").value

@Composable
private fun NewCell(onClick: () -> Unit) = Cell(false, MaterialTheme.colorScheme.surfaceVariant, "New category", onClick) { Glyph("plus") }

/** A subcategory with its name, half as wide as the screen. */
@Composable
private fun SubPill(on: Boolean, name: String, onClick: () -> Unit, badge: @Composable () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(50.dp).pressable(shape, scheme.surfaceVariant, Role.RadioButton, onClick = onClick)
            .then(if (on) Modifier.border(3.dp, scheme.onBackground, shape) else Modifier).semantics(mergeDescendants = true) { selected = on }.padding(horizontal = 9.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        badge()
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * All categories as pictures, for sorting a transaction into one, with the chosen one's
 * subcategories opening below its row. The last cell adds a category; [onNew] gets the parent for
 * a subcategory, or null.
 */
@Composable
fun CategoryPicker(chosen: Category?, onNew: (Category?) -> Unit, income: Boolean = false, onChoose: (Category) -> Unit) {
    val ledger = LocalLedger.current
    val top = chosen?.top
    val hold = LocalHold.current
    val cells = (if (income) ledger.incomeCategories else ledger.categories) + null
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in cells.chunked(6)) {
            Grid(row) { c ->
                if (c == null) NewCell { onNew(null) }
                else Cell(c == top, Color.Transparent, ledger.nameOf(c), { onChoose(c) }, onHold = { hold(Held.OfCategory(c)) }) { CategoryBadge(c, size = badgeSize(c == top), label = null) }
            }
            if (top != null && top in row) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                val subs = ledger.subcategories(top)
                for (s in subs) SubChip(s == chosen, ledger.nameOf(s), { onChoose(if (s == chosen) top else s) }, onHold = { hold(Held.OfCategory(s)) }) { CategoryBadge(s, size = 28.dp, label = null) }
                SubChip(false, "Subcategory".takeIf { subs.isEmpty() }, { onNew(top) }, Modifier.semantics { contentDescription = "New subcategory" }) { Glyph("plus", size = 22.dp) }
            }
        }
    }
}

/** A subcategory only as wide as its name. */
@Composable
private fun SubChip(on: Boolean, name: String?, onClick: () -> Unit, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, badge: @Composable () -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.height(48.dp).pressable(shape, scheme.surfaceVariant, Role.RadioButton, onHold, onClick)
            .then(if (on) Modifier.border(3.dp, scheme.onBackground, shape) else Modifier).semantics(mergeDescendants = true) { selected = on }.padding(horizontal = 11.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        badge()
        if (name != null) Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
    }
}
