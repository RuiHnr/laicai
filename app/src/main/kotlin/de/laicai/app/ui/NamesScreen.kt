package de.laicai.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.ShownName
import de.laicai.core.names
import de.laicai.core.search

/** What shops and people are called: the names you gave them, and all others to rename. */
@Composable
fun NamesScreen(shown: Shown, model: AppModel, onBack: () -> Unit) = RuleFrame("Names", onBack) { padding ->
    val names = remember(shown) { shown.overview.names() }
    var typed by rememberSaveable { mutableStateOf("") }
    var changing by remember { mutableStateOf<ShownName?>(null) }
    val found = remember(names, typed) { names.search(typed) }
    val (own, others) = found.partition { it.renamed }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = padding) {
        item {
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp).semantics { contentDescription = "Search names" },
                singleLine = true, placeholder = { Text("Search a shop or person") }, shape = RoundedCornerShape(18.dp),
            )
        }
        if (own.isNotEmpty()) item { SectionTitle("Renamed") }
        items(own, key = { "own ${it.title}" }) { n -> NameRow(n, Modifier.slip(n, own), { model.renameAll(n.title, "") }) { changing = n } }
        if (others.isNotEmpty()) item { SectionTitle(if (names.any { it.renamed }) "Others" else "Tap one to rename it") }
        items(others, key = { "other ${it.title}" }) { n -> NameRow(n, Modifier.slip(n, others)) { changing = n } }
        if (found.isEmpty()) item { Text(if (names.isEmpty()) "Shops and people appear here once there are transactions." else "Nothing found.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { PageEnd() }
    }
    changing?.let { n -> NameDialog(n.title, renameHint(n.count), { changing = null }) { model.renameAll(n.title, it) } }
}

/** Says how far a new name reaches. */
fun renameHint(count: Int) = "${if (count > 1) "For all $count with this name, and new ones." else "Also for new ones from here."} Leave it empty to use the original name."

@Composable
private fun NameRow(name: ShownName, modifier: Modifier, onReset: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clickable(onClickLabel = "Rename", onClick = onClick).heightIn(min = 62.dp).padding(start = 16.dp, end = if (onReset == null) 16.dp else 4.dp, top = 8.dp, bottom = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val count = if (name.count == 1) "1 transaction" else "${name.count} transactions"
        val before = name.originals.filter { it != name.title }
        Text(name.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Text(if (onReset != null && before.isNotEmpty()) "Was ${before.joinToString(", ")}" else count, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = muted)
    }
    if (onReset != null) GlyphButton("x", "Use the original name of ${name.title}", onReset) else Glyph("pencil", size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}
