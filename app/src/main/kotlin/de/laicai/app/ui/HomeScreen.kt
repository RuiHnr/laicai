package de.laicai.app.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.laicai.app.Shown
import de.laicai.app.data.Freshness
import de.laicai.core.EntryFilter
import de.laicai.core.Money
import de.laicai.core.MonthSummary
import de.laicai.core.Suggestion
import java.time.YearMonth

@Composable
fun HomeScreen(
    shown: Shown, padding: PaddingValues, block: MonthBlockState, canRefresh: Boolean, updating: Boolean, onOpen: (String) -> Unit,
    onSuggestion: (Suggestion) -> Unit, onMerge: (Suggestion, Suggestion.Candidate) -> Unit, onDismiss: (Suggestion) -> Unit, onImport: () -> Unit, onRefresh: () -> Unit,
    onSetLimit: () -> Unit, onList: (EntryFilter) -> Unit,
    freshness: Freshness? = null, onApprove: () -> Unit = {}, backupDue: Boolean = false, onBackup: () -> Unit = {}, onLater: () -> Unit = {},
    /** The recent ones can be selected like in the full list. */
    picked: List<String> = emptyList(), onPick: (List<String>) -> Unit = {},
) {
    val summary = remember(shown) { shown.overview.summary(YearMonth.now()) }
    val recent = remember(shown) { shown.overview.visible.take(8) }
    val prefs = LocalContext.current.getSharedPreferences("screens", Context.MODE_PRIVATE)
    var recentOpen by remember { mutableStateOf(prefs.getBoolean("recentOpen", true)) }
    val list = rememberLazyListState()
    val follow = remember(block, list) { block.follow(list) }
    val hold = LocalHold.current
    OnTapAgain { list.animateScrollToItem(0) }
    val selecting = picked.isNotEmpty()
    Page(bottom = padding.calculateBottomPadding()) {
        LazyColumn(Modifier.fillMaxSize().nestedScroll(follow), list, contentPadding = PaddingValues(top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp)) {
            item(key = "month") { MonthBlock(summary, block, { onList(EntryFilter(categories = setOf(it), fixed = false)) }, Modifier.padding(horizontal = 12.dp), { hold(Held.Month(summary.month)) }, { hold(Held.OfCategory(it, summary.month, withFixed = false)) }) }
            item(key = "tiles") { Tiles(summary, onSetLimit, onList) }
            if (shown.ledger.txs.isEmpty()) item { FirstSteps(onImport) }
            // An approval has to be given again, while an update that failed can simply be tried once more.
            if (freshness?.problem == true && !updating) item(key = "connection") {
                Nudge(if (freshness.needsApproval) "key" else "refresh", freshness.text, if (freshness.needsApproval) "Tap to renew it" else "Tap to try again", if (freshness.needsApproval) onApprove else onRefresh, Modifier.animateItem(placementSpec = null))
            }
            items(shown.overview.withoutEuros.take(2), key = { "e" + it.tx.id }) { e ->
                Nudge("cash", "What was ${e.money().trimStart('\u2212', '+')} in euros?", "${e.title}, ${e.tx.date.inRow()}", { onOpen(e.tx.id) }, Modifier.animateItem(placementSpec = null))
            }
            if (backupDue && shown.ledger.txs.isNotEmpty()) item(key = "backup") {
                Nudge("database-export", "Save a backup", "Your data is only on this phone", onBackup, Modifier.animateItem(placementSpec = null), onLater)
            }
            items(shown.suggestions.take(2), key = { "s" + it.payback.tx.id }) { s ->
                SuggestionCard(s, { onMerge(s, s.candidates.first()) }, { onDismiss(s) }, { onSuggestion(s) }, Modifier.animateItem(placementSpec = null))
            }
            if (recent.isNotEmpty()) {
                item(key = "recent") {
                    val turn by animateFloatAsState(if (recentOpen) 180f else 0f, label = "recent")
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Recent", style = MaterialTheme.typography.titleMedium)
                            if (freshness?.problem == false) Text(if (updating) "Updating" else freshness.text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (updating) Box(Modifier.size(48.dp), Alignment.Center) { SpinningCoin(Modifier.size(24.dp), MaterialTheme.colorScheme.background) }
                        else if (canRefresh) GlyphButton("refresh", "Refresh from your bank", onRefresh) else GlyphButton("plus", "Import CSV files", onImport)
                        GlyphButton("chevron-down", if (recentOpen) "Hide recent transactions" else "Show recent transactions", {
                            recentOpen = !recentOpen
                            prefs.edit().putBoolean("recentOpen", recentOpen).apply()
                        }, Modifier.rotate(turn))
                    }
                }
                if (recentOpen) {
                    items(recent, key = { it.tx.id }) { e ->
                        val toggle = { onPick(picked.toggled(e)) }
                        EntryRow(e, { if (selecting) toggle() else onOpen(e.tx.id) }, Modifier.animateItem(placementSpec = null).slip(e, recent), selected = (e.tx.id in picked).takeIf { selecting }, onHold = toggle)
                    }
                }
            }
            item(key = "end") { PageEnd() }
        }
        SelectionOver(list, picked, shown, if (recentOpen) recent else emptyList(), padding.calculateTopPadding(), onPick)
    }
}

/** What you can still spend, in green and a little larger, or in red once nothing is left, next to fixed costs and money received. */
@Composable
private fun Tiles(s: MonthSummary, onSetLimit: () -> Unit, onList: (EntryFilter) -> Unit) {
    val colors = LocalLaicaiColors.current
    val plain = MaterialTheme.colorScheme.surfaceVariant
    val left = s.left?.let { rolling(it) }
    val hold = LocalHold.current
    val month = { hold(Held.Month(s.month)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        when {
            left == null -> Tile("Limit", "lantern", "Set", colors.good, 1.3f, month, onSetLimit)
            left >= 0 -> Tile("Left", "coins", Money.format(left), if (s.limitReached) colors.bad else colors.good, 1.3f, month, onSetLimit)
            else -> Tile("Over", "coins", Money.format(-left), colors.bad, 1.3f, month, onSetLimit)
        }
        Tile("Fixed", "lock", Money.format(rolling(s.fixed)), plain, 1f, { hold(Held.Fixed(s.month)) }) { onList(EntryFilter(fixed = true)) }
        Tile("Income", "coins", Money.format(rolling(s.received)), plain, 1f, { hold(Held.Income(s.month)) }) { onList(EntryFilter(direction = EntryFilter.Direction.RECEIVED)) }
    }
}

@Composable
private fun RowScope.Tile(label: String, icon: String, value: String, color: Color, weight: Float, onHold: () -> Unit, onClick: () -> Unit) {
    val strong = weight > 1f
    val ink = if (strong) Color.White else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.weight(weight).height(104.dp).pressable(RoundedCornerShape(22.dp), color, onHold = onHold, onClick = onClick).drawBehind { if (strong && icon == "coins") flap(0f, size.width, 34.dp.toPx(), 50.dp.toPx(), color) }.padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, size = 22.dp, tint = ink)
            Text(label, color = ink, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FittingText(value, ink, if (strong) MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.titleMedium)
    }
}

/** One line that shrinks rather than being cut off, for large amounts in small places. */
@Composable
fun FittingText(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) = BasicText(
    text, modifier, style.copy(color = color), maxLines = 1, softWrap = false,
    autoSize = TextAutoSize.StepBased(12.sp, style.fontSize, 0.5.sp),
)

@Composable
private fun FirstSteps(onImport: () -> Unit) = Column(Modifier.padding(top = 20.dp)) {
    Text("Start with your bank's file", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
    Text(
        "Download a CSV file from DKB or PayPal and pick it here. Importing the same days twice is fine.",
        Modifier.padding(20.dp, 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    BigButton("Import CSV files", "file-import", onImport)
}

/** Offers the best match. Tapping the card shows both sides in full, see [SuggestionScreen]. */
@Composable
private fun SuggestionCard(s: Suggestion, onMerge: () -> Unit, onDismiss: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val bill = s.candidates.first().bill
    val scheme = MaterialTheme.colorScheme
    val hold = LocalHold.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).pressable(RoundedCornerShape(24.dp), scheme.surfaceVariant, onHold = { hold(Held.Transaction(s.payback.tx.id)) }, onClick = onOpen)
            .heightIn(min = 76.dp).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Amount(s.payback.net, sign = true, color = LocalLaicaiColors.current.goodText, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(s.payback.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("for", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                SpendingBadge(bill, 26.dp)
                Text(bill.title, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("?", style = MaterialTheme.typography.bodyLarge)
            }
        }
        FilledIconButton(onDismiss, Modifier.size(48.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(scheme.background, scheme.onBackground)) { Glyph("x", "Not a payback", size = 24.dp) }
        FilledIconButton(onMerge, Modifier.size(48.dp), shape = CircleShape) { Glyph("check", "Merge ${s.payback.title} into ${bill.title}", size = 26.dp) }
    }
}

/** Something that needs you, in one row. With [onLater], it can be put off. */
@Composable
private fun Nudge(icon: String, title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier, onLater: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).pressable(RoundedCornerShape(24.dp), scheme.surfaceVariant, onClick = onClick)
            .heightIn(min = 68.dp).padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Glyph(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        if (onLater != null) GlyphButton("x", "Remind me in a month", onLater) else Glyph("chevron-right", tint = scheme.onSurfaceVariant)
    }
}
