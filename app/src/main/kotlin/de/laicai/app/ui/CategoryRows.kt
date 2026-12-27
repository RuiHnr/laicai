package de.laicai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.core.Category

/** One line per main category. Where money went into subcategories, an arrow opens them; [parts] says which. Each is a [slip], unless they are [inCard], which fits them to a card's other lines. */
@Composable
fun CategoryRows(split: List<Pair<Category, Long>>, total: Long, parts: (Category) -> List<Pair<Category, Long>>, inCard: Boolean = false, onHold: (Category) -> Unit = {}, onCategory: (Category) -> Unit) = Column {
    // Without any arrow, the amounts can use its place.
    val arrows = split.any { parts(it.first).isNotEmpty() }
    val rest: @Composable () -> Unit = { Spacer(Modifier.width(if (arrows) 48.dp else if (inCard) 10.dp else 14.dp)) }
    for (row in split) key(row.first) {
        val (category, cents) = row
        Column(if (inCard) Modifier else Modifier.slip(row, split)) {
            val inside = parts(category)
            var open by rememberSaveable { mutableStateOf(false) }
            Line(category, categoryName(category), cents, total, { onCategory(category) }, { onHold(category) }, inCard = inCard) {
                if (inside.isEmpty()) rest()
                else {
                    val turn by animateFloatAsState(if (open) 180f else 0f, bouncy(), label = "arrow")
                    GlyphButton("chevron-down", "${if (open) "Hide" else "Show"} subcategories of ${categoryName(category)}", { open = !open }, Modifier.rotate(turn))
                }
            }
            AnimatedVisibility(open && inside.isNotEmpty()) {
                Column(Modifier.padding(bottom = 6.dp)) {
                    for ((sub, part) in inside) {
                        // What is in no subcategory has no list of its own to open.
                        val whole = sub == category
                        Line(sub, if (whole) "Not divided" else categoryName(sub), part, cents, if (whole) null else ({ onCategory(sub) }), { onHold(sub) }, small = true, inCard = inCard) { rest() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Line(category: Category, name: String, cents: Long, total: Long, onClick: (() -> Unit)?, onHold: () -> Unit, small: Boolean = false, inCard: Boolean = false, end: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickable(onLongClickLabel = MORE, onLongClick = onHold, onClick = onClick) else Modifier)
        .heightIn(min = if (small) 48.dp else if (inCard) 54.dp else 60.dp).padding(start = if (small) 38.dp else if (inCard) 16.dp else 14.dp, end = 6.dp),
    Arrangement.spacedBy(if (inCard) 12.dp else 14.dp), Alignment.CenterVertically,
) {
    CategoryBadge(category, size = if (small) 32.dp else if (inCard) 38.dp else 44.dp, label = null)
    val style = if (small) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = style)
    Text(percent(cents, total), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Amount(cents, Modifier.widthIn(min = 88.dp), style = style.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End))
        end()
    }
}
