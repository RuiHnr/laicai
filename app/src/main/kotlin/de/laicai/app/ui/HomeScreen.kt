package de.laicai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.MonthSummary
import de.laicai.core.Money
import de.laicai.core.Suggestion
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(
    shown: Shown, padding: PaddingValues, onOpen: (String) -> Unit, onMerge: (Suggestion, Suggestion.Candidate) -> Unit,
    onDismiss: (Suggestion) -> Unit, onImport: () -> Unit, onSetLimit: () -> Unit, onAll: () -> Unit,
) {
    val month = YearMonth.now()
    val recent = shown.overview.visible.take(8)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item { LimitHeader(shown.overview.summary(month), onSetLimit) }
        if (shown.ledger.txs.isEmpty()) {
            item { FirstSteps(onImport) }
        }
        if (shown.suggestions.isNotEmpty()) {
            item { SectionTitle(if (shown.suggestions.size == 1) "Is this a payback?" else "Are these paybacks?") }
            items(shown.suggestions.take(5), key = { "s" + it.payback.tx.id }) { s ->
                SuggestionCard(s, { onMerge(s, it) }, { onDismiss(s) }, { onOpen(s.payback.tx.id) })
            }
        }
        if (recent.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    SectionTitle("Recent", Modifier.weight(1f))
                    TextButton(onAll, Modifier.padding(end = 8.dp)) { Text("See all") }
                }
            }
            items(recent, key = { it.tx.id }) { EntryRow(it, { onOpen(it.tx.id) }) }
        }
    }
}

@Composable
private fun LimitHeader(s: MonthSummary, onSetLimit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(20.dp, 24.dp, 20.dp, 8.dp)) {
        val limit = s.limit
        val left = s.left
        if (limit == null || left == null) {
            Text("Spent in ${s.month.label()}", color = colors.onSurfaceVariant)
            Amount(s.spent, style = MaterialTheme.typography.displayMedium)
            TextButton(onSetLimit, contentPadding = PaddingValues(0.dp)) { Text("Set a monthly limit") }
        } else {
            Text(if (left >= 0) "Left in ${s.month.label()}" else "Over your limit in ${s.month.label()}", color = if (left >= 0) colors.onSurfaceVariant else colors.error)
            Amount(kotlin.math.abs(left), style = MaterialTheme.typography.displayMedium, color = if (left >= 0) colors.onBackground else colors.error)
            LinearProgressIndicator(
                progress = { if (limit <= 0) 1f else (s.spent.toFloat() / limit).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(10.dp),
                color = if (left >= 0) colors.primary else colors.error, trackColor = colors.surfaceVariant,
                strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            )
            Text("${Money.format(s.spent)} of ${Money.format(limit)} spent${perDay(left)}", style = MaterialTheme.typography.bodyMedium)
        }
        if (s.fixed == 0L && s.spent > 0) {
            Text(
                "Tap your rent or a subscription in the list and mark it as a fixed cost, so it doesn't count here.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
        if (s.fixed > 0 || s.received > 0) {
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Small("Fixed costs", s.fixed)
                Small("Received", s.received)
            }
        }
    }
}

private fun perDay(left: Long): String {
    val today = LocalDate.now()
    val days = today.lengthOfMonth() - today.dayOfMonth + 1
    return if (left <= 0 || days < 2) "" else ", about ${Money.format(left / days)} a day left"
}

@Composable
private fun Small(label: String, cents: Long) = Column {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Amount(cents, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun FirstSteps(onImport: () -> Unit) = Column(Modifier.padding(20.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Start with your bank's file", style = MaterialTheme.typography.titleLarge)
    Text("Download a CSV file from DKB's web banking, and one from PayPal's website if you use it. Then pick them here. You can pick several at once, and importing the same days twice is fine.")
    Button(onImport) { Text("Import CSV files") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionCard(s: Suggestion, onMerge: (Suggestion.Candidate) -> Unit, onDismiss: () -> Unit, onOpen: () -> Unit) {
    Card(
        onOpen, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer),
    ) {
        Column(Modifier.padding(16.dp, 14.dp, 16.dp, 8.dp)) {
            Text("${s.payback.title} sent you ${Money.format(s.payback.net)}", style = MaterialTheme.typography.titleMedium)
            val note = s.payback.tx.purpose
            Text(listOf(s.payback.tx.date.short(), note).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2)
            for ((i, c) in s.candidates.withIndex()) {
                val text = "${c.bill.title}, ${c.bill.tx.date.short()}, ${Money.format(-c.bill.net)}"
                if (i == 0) {
                    Button({ onMerge(c) }, Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Merge into $text") }
                } else {
                    TextButton({ onMerge(c) }, Modifier.fillMaxWidth()) { Text("or $text") }
                }
            }
            TextButton(onDismiss, Modifier.align(Alignment.End)) { Text("Not a payback") }
        }
    }
}
