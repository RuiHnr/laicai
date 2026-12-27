package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Entry
import de.laicai.core.Money
import de.laicai.core.Suggestion
import de.laicai.core.nameOf

/**
 * A suggested merge with both sides in full: who paid, for what, and what the bill costs you
 * afterwards. When other bills fit too, they can be picked here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestionScreen(
    shown: Shown, paybackId: String, onBack: () -> Unit, onOpen: (String) -> Unit, onPick: () -> Unit,
    onMerge: (Suggestion, Suggestion.Candidate) -> Unit, onDismiss: () -> Unit,
) {
    val current = remember(shown, paybackId) { shown.suggestions.find { it.payback.tx.id == paybackId } }
    // Once it is merged or dismissed the suggestion is gone, but it stays in view while the screen slides away.
    var last by remember { mutableStateOf(current) }
    if (current != null) last = current
    LaunchedEffect(current == null) { if (current == null) onBack() }
    val s = last ?: return
    var billId by rememberSaveable(paybackId) { mutableStateOf<String?>(null) }
    val chosen = s.candidates.find { it.bill.tx.id == billId } ?: s.candidates.first()
    val bill = chosen.bill
    Page {
        Scaffold(
            topBar = { TopAppBar({ Text("Merge these?") }, navigationIcon = { GlyphButton("arrow-left", "Back", onBack) }, colors = pageBar()) },
            containerColor = Color.Transparent,
            bottomBar = {
                Column(Modifier.navigationBarsPadding()) {
                    BigButton("Merge", "arrows-join", { if (current != null) onMerge(s, chosen) })
                    TextButton({ if (current != null) onDismiss() }, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp).heightIn(min = 48.dp)) { Text("Not a payback") }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Side(s.payback, chosen.amount, onOpen)
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
                        Glyph("arrows-join", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Side(bill, bill.net, onOpen)

                val after = bill.net + chosen.amount
                Row(Modifier.fillMaxWidth().padding(20.dp, 20.dp, 20.dp, 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text("You pay", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Amount(-bill.net, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, strike = true)
                    Amount(-after, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
                }

                if (s.candidates.size > 1) {
                    SectionTitle("Which one was it for?")
                    for (c in s.candidates) {
                        val pick = { billId = c.bill.tx.id }
                        Row(Modifier.fillMaxWidth().slip(c, s.candidates).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(c === chosen, pick)
                            EntryRow(c.bill, pick, Modifier.weight(1f), dated = true, titleLines = 4)
                        }
                    }
                }
                TextButton(onPick, Modifier.padding(start = 8.dp, top = 8.dp)) { Text(if (s.candidates.size > 1) "Another one" else "Merge with another one") }
                PageEnd()
            }
        }
    }
}

/** One transaction with nothing cut off. A tap opens it. */
@Composable
private fun Side(e: Entry, amount: Long, onOpen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accounts = LocalLedger.current.accounts
    val hold = LocalHold.current
    val account = accounts.find { it.id == e.tx.accountId }
    Column(
        Modifier.fillMaxWidth().padding(12.dp, 12.dp, 12.dp, 0.dp).clip(RoundedCornerShape(24.dp)).background(scheme.surfaceVariant)
            .combinedClickable(onClickLabel = "Open this transaction", onLongClickLabel = MORE, onLongClick = { hold(Held.Transaction(e.tx.id)) }) { onOpen(e.tx.id) }.padding(16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            EntryBadge(e)
            Column(Modifier.weight(1f)) {
                Text(e.title, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(e.tx.date.long(), account?.let(accounts::nameOf)).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        // The bank's text often says what the money was for. Merged rows have one each.
        val purposes = e.txs.map { it.purpose.trim() }.filter { it.isNotEmpty() }.distinct()
        if (purposes.isNotEmpty()) Text(purposes.joinToString("\n"), style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Amount(amount, sign = amount > 0, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = if (amount > 0) LocalLaicaiColors.current.goodText else scheme.onSurface)
            if (e.net != e.gross) Text("of ${Money.format(e.gross)}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}
