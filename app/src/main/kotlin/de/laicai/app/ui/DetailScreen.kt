package de.laicai.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Merchants
import de.laicai.core.Money
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onOpen: (String) -> Unit, onPick: () -> Unit) {
    val e = shown.overview.entry(id) ?: return onBack()
    val tx = e.tx
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val sameShop = remember(shown, id) { Merchants.key(tx).let { k -> shown.overview.entries.count { Merchants.key(it.tx) == k } } }
    var everywhere by rememberSaveable(id) { mutableStateOf(true) }

    Scaffold(topBar = { TopAppBar({}, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) }) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(bottom = 32.dp)) {
            Column(Modifier.padding(20.dp, 0.dp, 20.dp, 12.dp)) {
                Text(e.title, style = MaterialTheme.typography.titleLarge)
                Amount(e.net, sign = e.kind == EntryKind.INCOME, style = MaterialTheme.typography.displayMedium)
                if (e.net != tx.amount) {
                    val what = if (e.kind == EntryKind.SPENDING) "Your share. You paid ${Money.format(-tx.amount)} in total." else "Not merged yet, of ${Money.format(tx.amount)} received."
                    Text(what)
                }
                Text(tx.date.long(), color = muted)
                Text(shown.ledger.accounts.find { it.id == tx.accountId }?.name.orEmpty(), color = muted)
                if (tx.purpose.isNotBlank()) Text(tx.purpose, Modifier.padding(top = 8.dp))
            }

            when (e.kind) {
                EntryKind.SPENDING -> {
                    if (e.paybacks.isNotEmpty()) SectionTitle("Paid back")
                    for (p in e.paybacks) MergedRow(shown.overview.entry(p.tx.id)?.title ?: p.tx.name, p.amount, { onOpen(p.tx.id) }) { model.unmerge(p.tx.id, id) }
                    if (e.net < 0) Button(onPick, Modifier.fillMaxWidth().padding(20.dp, 8.dp)) { Text(if (e.paybacks.isEmpty()) "Merge a payback into this" else "Merge another payback") }

                    SectionTitle("Category")
                    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in Category.entries) FilterChip(c == e.category, { model.setCategory(tx, c, everywhere) }, { Text(c.label) })
                    }
                    Toggle("Fixed cost", "Doesn't count towards your monthly limit", e.fixed) { model.setFixed(tx, it, everywhere) }
                    if (sameShop > 1) Toggle("Apply to all from ${e.title}", "Category and fixed cost, for all $sameShop and for new ones", everywhere) { everywhere = it }
                    else Toggle("Remember for ${e.title}", "Category and fixed cost, for new ones too", everywhere) { everywhere = it }
                }
                EntryKind.INCOME -> {
                    val into = shown.ledger.allocations.filter { it.paybackId == id }
                    if (into.isNotEmpty()) SectionTitle("Merged into")
                    for (a in into) MergedRow(shown.overview.entry(a.billId)?.title.orEmpty(), a.amount, { onOpen(a.billId) }) { model.unmerge(id, a.billId) }
                    if (e.net > 0) Button(onPick, Modifier.fillMaxWidth().padding(20.dp, 8.dp)) { Text(if (into.isEmpty()) "Merge into a bill" else "Merge the rest into another bill") }
                }
                EntryKind.TRANSFER -> {
                    val pair = shown.overview.pairOf(id)
                    val other = pair?.let { shown.overview.entry(if (it.bankId == id) it.otherId else it.bankId) }
                    Text(
                        if (other != null) "This is the same money as the one below in another account, so it isn't counted here." else "This money moved between your own accounts, so it isn't counted.",
                        Modifier.padding(20.dp, 8.dp),
                    )
                    if (other != null) {
                        EntryRow(other, { onOpen(other.tx.id) })
                        OutlinedButton({ model.unpair(id) }, Modifier.padding(20.dp, 8.dp)) { Text("These don't belong together") }
                    }
                }
            }
            if (shown.overview.pairOf(id) == null && tx.role == de.laicai.core.TxRole.NORMAL) {
                HorizontalDivider(Modifier.padding(20.dp, 16.dp, 20.dp, 0.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Toggle("Between my own accounts", "For example to your savings. Not counted as spending or income.", id in shown.ledger.ownTransfers) { model.setOwnTransfer(tx, it) }
            }
        }
    }
}

@Composable
private fun MergedRow(title: String, cents: Long, onOpen: () -> Unit, onUndo: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Amount(cents)
        TextButton(onUndo) { Text("Undo") }
    }

@Composable
fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.heightIn(min = 64.dp).padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onChange)
    }

/** Choose the other half of a merge: bills for a payback, or paybacks for a bill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickScreen(shown: Shown, id: String, model: AppModel, onBack: () -> Unit, onDone: () -> Unit) {
    val e = shown.overview.entry(id) ?: return onBack()
    val picksBill = e.tx.amount > 0
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Entry?>(null) }
    val options = remember(shown, id, query) {
        shown.overview.visible
            .filter { if (picksBill) it.kind == EntryKind.SPENDING && it.net < 0 else it.kind == EntryKind.INCOME && it.net > 0 }
            .filter { query.isBlank() || query.trim().lowercase() in "${it.title} ${it.tx.purpose}".lowercase() }
            .sortedBy { abs(java.time.temporal.ChronoUnit.DAYS.between(it.tx.date, e.tx.date)) }
    }
    Scaffold(topBar = {
        TopAppBar({ Text(if (picksBill) "Which bill is this for?" else "Who paid you back?") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 32.dp)) {
            item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp), singleLine = true, placeholder = { Text("Search") }) }
            if (options.isEmpty()) item { Text(if (picksBill) "No bills found." else "No received money found.", Modifier.padding(20.dp)) }
            items(options, key = { it.tx.id }) { EntryRow(it, { chosen = it }) }
        }
    }
    chosen?.let { other ->
        val payback = if (picksBill) e else other
        val bill = if (picksBill) other else e
        val most = minOf(payback.net, -bill.net)
        var text by remember(other) { mutableStateOf(Money.format(most).removeSuffix("\u00a0€")) }
        val cents = Money.parse(text)
        val valid = cents != null && cents in 1..most
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("Merge into ${bill.title}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        text, { text = it }, label = { Text("Amount in €") }, singleLine = true, isError = !valid,
                        supportingText = { Text("At most ${Money.format(most)}. Enter less to split a payback.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (valid) Text("${bill.title} then costs you ${Money.format(-bill.net - cents!!)}.")
                }
            },
            confirmButton = { TextButton({ model.merge(payback.tx.id, bill.tx.id, already(shown, payback, bill) + cents!!); onDone() }, enabled = valid) { Text("Merge") } },
            dismissButton = { TextButton({ chosen = null }) { Text("Cancel") } },
        )
    }
}

/** Merging replaces an earlier merge of the same two, so what was already merged is added on top. */
private fun already(shown: Shown, payback: Entry, bill: Entry) =
    shown.ledger.allocations.filter { it.paybackId == payback.tx.id && it.billId == bill.tx.id }.sumOf { it.amount }
