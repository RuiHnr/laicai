package de.laicai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Merging
import de.laicai.core.Money

/** As high as the title it covers, so that nothing jumps when the selection starts. */
internal val SELECTION_TOP = 64.dp

/** Rows inside another one and paybacks that are used up only show on request, and belong to the row they are merged into. */
internal val Entry.isSelectable: Boolean get() = partOf == null && !(kind == EntryKind.INCOME && net == 0L)

/** Selects or unselects one more. */
internal fun List<String>.toggled(e: Entry): List<String> = if (e.tx.id in this) this - e.tx.id else this + e.tx.id

/** Goes over a list with the [picked] ones, and moves the first of them out from under the bar that comes in. [listed] is what the list shows. */
@Composable
internal fun SelectionOver(rows: LazyListState, picked: List<String>, shown: Shown, listed: List<Entry>, statusBar: Dp, onPick: (List<String>) -> Unit) {
    val selecting = picked.isNotEmpty()
    AnimatedVisibility(selecting, enter = fadeIn() + slideInVertically { -it / 3 }, exit = fadeOut() + slideOutVertically { -it / 3 }) {
        SelectionTop(picked.mapNotNull(shown.overview::entry), listed.filter { it.isSelectable }, statusBar, onPick)
    }
    val top = with(LocalDensity.current) { (SELECTION_TOP + statusBar).toPx() }
    LaunchedEffect(selecting) {
        val at = rows.layoutInfo.visibleItemsInfo.find { it.key == picked.firstOrNull() }?.let { it.offset + rows.layoutInfo.beforeContentPadding } ?: return@LaunchedEffect
        if (selecting && at < top) rows.animateScrollBy(at - top)
    }
}

/** Says what is selected, in place of the title. [listed] is what the list shows now; more can be selected in other months. */
@Composable
internal fun SelectionTop(selected: List<Entry>, listed: List<Entry>, statusBar: Dp, onSelect: (List<String>) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ids = selected.map { it.tx.id }
    val here = listed.map { it.tx.id }
    val elsewhere = (ids - here.toSet()).size
    val all = if (here.isNotEmpty() && ids.containsAll(here)) ToggleableState.On else if (elsewhere < ids.size) ToggleableState.Indeterminate else ToggleableState.Off
    Surface(color = scheme.surfaceVariant, contentColor = scheme.onSurface, shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = statusBar).height(SELECTION_TOP).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton("x", "Stop selecting", { onSelect(emptyList()) })
            Column(Modifier.weight(1f).padding(horizontal = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text("${ids.size} selected", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                // Transfers between your own accounts are no spending, so they don't add up to anything.
                val sum = Money.format(selected.filter { it.kind != EntryKind.TRANSFER }.sumOf { it.net }, sign = selected.none { it.kind == EntryKind.SPENDING })
                Text(if (elsewhere > 0) "$sum, $elsewhere not in this list" else sum, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1)
            }
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).triStateToggleable(all, role = Role.Checkbox) {
                    onSelect(if (all == ToggleableState.On) ids - here.toSet() else (ids + here).distinct())
                }.semantics { contentDescription = "Select all" }.height(48.dp).padding(horizontal = 12.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Text("All", style = MaterialTheme.typography.labelLarge)
                TriStateCheckbox(all, null)
            }
        }
    }
}

/** What can be done with all [selected] ones, in place of the tabs. [onDone] ends the selection. */
@Composable
internal fun SelectionBar(selected: List<Entry>, shown: Shown, model: AppModel, onMergeWith: (String) -> Unit, onDone: () -> Unit) {
    val hold = LocalHold.current
    val ids = selected.map { it.tx.id }
    val one = selected.singleOrNull()
    val lead = remember(selected) { Merging.leadOf(selected) }
    var merging by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.navigationBarsPadding().fillMaxWidth().height(72.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (selected.any(shown.overview::isDeleted)) {
                Action("Restore", "refresh") { model.restore(ids); onDone() }
                return@Row
            }
            val spending = selected.all { it.kind == EntryKind.SPENDING }
            // A single one goes on to choosing what it belongs to.
            Action("Merge", "arrows-join", if (one != null) one.kind != EntryKind.TRANSFER && !one.needsEuros else lead != null) { if (one != null) onMergeWith(ids[0]) else merging = true }
            // Spending and received money have categories of their own.
            Action("Category", "tag", spending || selected.all { it.kind == EntryKind.INCOME }) { hold(Held.Several(ids)) }
            val fixed = spending && selected.all { it.fixed }
            Action(if (fixed) "Not fixed" else "Fixed", "lock", spending) { model.setFixed(selected.map { it.tx }, !fixed); onDone() }
            Action("Delete", "trash") { model.delete(ids); onDone() }
            if (one != null) Action("More", "dots") { hold(Held.Transaction(ids[0])) }
        }
    }
    if (merging && lead != null) MergeDialog(shown, lead, selected - lead, model, { merging = false }, { merging = false; onDone() })
}

@Composable
private fun RowScope.Action(title: String, icon: String, enabled: Boolean = true, onClick: () -> Unit) = Column(
    Modifier.weight(1f).alpha(if (enabled) 1f else 0.35f)
        .then(
            if (enabled) Modifier.pressable(RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceVariant, Role.Button, onClick = onClick)
            else Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).semantics(mergeDescendants = true) { disabled() },
        ).fillMaxSize(),
    Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Glyph(icon, size = 24.dp, tint = MaterialTheme.colorScheme.onSurface)
    Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
}
