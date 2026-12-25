package de.laicai.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.laicai.app.AppModel
import de.laicai.app.BankState
import de.laicai.app.Loaded
import de.laicai.app.R
import de.laicai.app.Shown
import de.laicai.core.Category
import kotlinx.coroutines.flow.collectLatest
import java.time.YearMonth

@Composable
fun App(model: AppModel, locked: Boolean, phoneHasLock: Boolean, onUnlock: () -> Unit, confirm: (String, () -> Unit) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (locked) Locked(onUnlock)
        else when (val s = state) {
            Loaded.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            Loaded.Unreadable -> Unreadable(model)
            is Loaded.Ready -> Main(s.shown, model, phoneHasLock, confirm)
        }
    }
}

@Composable
private fun Locked(onUnlock: () -> Unit) = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    Text("Laicai is locked", style = MaterialTheme.typography.titleLarge)
    Button(onUnlock, Modifier.padding(top = 16.dp)) { Text("Unlock") }
}

@Composable
private fun Unreadable(model: AppModel) {
    val backup = rememberBackup(model)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.notices.collect { snackbar.showSnackbar(it.text) } }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text("Your saved data can't be opened", style = MaterialTheme.typography.titleLarge)
            Text("The phone no longer has the key for it, which can happen after a reset. Restore your last backup, or start again. The old file is kept either way.")
            Button(backup.restore) { Text("Restore a backup") }
            TextButton(model::startFresh) { Text("Start with an empty app") }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

private enum class Tab(val label: String) { HOME("Home"), LIST("Transactions"), INSIGHTS("Insights"), SETTINGS("Settings") }

@Composable
private fun Main(shown: Shown, model: AppModel, phoneHasLock: Boolean, confirm: (String, () -> Unit) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Open transactions, newest last. "pick:" marks the screen for choosing the other half of a merge.
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    var limitOpen by remember { mutableStateOf(false) }
    val busy by model.busy.collectAsStateWithLifecycle()
    val bankState by model.bankState.collectAsStateWithLifecycle()
    val hasLogin by model.hasLogin.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val month = YearMonth.now().minusMonths(monthOffset.toLong())
    fun showMonth(m: YearMonth) { monthOffset = java.time.temporal.ChronoUnit.MONTHS.between(m, YearMonth.now()).toInt().coerceAtLeast(0) }

    // Android has no reliable type for CSV files, so any file can be picked and the content decides.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.importFiles(it) }
    val import = { picker.launch(arrayOf("*/*")) }
    val connect = { confirm("Unlock your DKB login") { model.refreshFromBank() } }

    LaunchedEffect(Unit) {
        model.notices.collectLatest { n ->
            val result = snackbar.showSnackbar(n.text, if (n.undo != null) "Undo" else null, withDismissAction = n.undo == null, duration = if (n.undo != null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) model.undo(n)
        }
    }
    BackHandler(stack.isNotEmpty() || tab != Tab.HOME) { if (stack.isNotEmpty()) stack = stack.dropLast(1) else tab = Tab.HOME }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    for (t in Tab.entries) NavigationBarItem(t == tab, { tab = t }, { Icon(icon(t), null) }, label = { Text(t.label) })
                }
            },
            floatingActionButton = {
                if (shown.ledger.txs.isNotEmpty() && tab == Tab.HOME) {
                    if (hasLogin) ExtendedFloatingActionButton(connect) { Icon(Icons.Default.Refresh, null); Text("Refresh", Modifier.padding(start = 8.dp)) }
                    else ExtendedFloatingActionButton(import) { Icon(Icons.Default.Add, null); Text("Import", Modifier.padding(start = 8.dp)) }
                }
            },
        ) { padding ->
            when (tab) {
                Tab.HOME -> HomeScreen(
                    shown, androidx.compose.foundation.layout.PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
                    onOpen = { stack = listOf(it) }, onMerge = { s, c -> model.merge(s.payback.tx.id, c.bill.tx.id, mergedSoFar(shown, s.payback.tx.id, c.bill.tx.id) + c.amount) },
                    onDismiss = { model.dismiss(it.payback.tx.id) }, onImport = import, onSetLimit = { limitOpen = true }, onAll = { tab = Tab.LIST },
                )
                Tab.LIST -> ListScreen(shown, padding, month, ::showMonth, category, { category = null }) { stack = listOf(it) }
                Tab.INSIGHTS -> InsightsScreen(shown, padding, month, ::showMonth) { category = it; tab = Tab.LIST }
                Tab.SETTINGS -> SettingsScreen(shown, model, padding, hasLogin, phoneHasLock, import, { limitOpen = true }, connect, confirm)
            }
        }
        stack.lastOrNull()?.let { top ->
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val back = { stack = stack.dropLast(1) }
                if (top.startsWith("pick:")) PickScreen(shown, top.removePrefix("pick:"), model, back, back)
                else DetailScreen(shown, top, model, back, { stack = stack - it + it }, { stack = stack + "pick:$top" })
            }
        }
        if (busy) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (stack.isEmpty()) 88.dp else 24.dp))
    }
    if (limitOpen) LimitDialog(shown.ledger.monthlyLimit, { limitOpen = false }, model::setLimit)
    if (bankState != BankState.IDLE) AlertDialog(
        onDismissRequest = {},
        title = { Text(if (bankState == BankState.CONNECTING) "Talking to DKB" else "Approve in the DKB app") },
        text = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(if (bankState == BankState.CONNECTING) "This takes a moment." else "Open the DKB app and approve the request, then come back here. DKB may ask more than once.")
            }
        },
        confirmButton = { TextButton(model::cancelRefresh) { Text("Cancel") } },
    )
}

private fun mergedSoFar(shown: Shown, paybackId: String, billId: String) =
    shown.ledger.allocations.filter { it.paybackId == paybackId && it.billId == billId }.sumOf { it.amount }

@Composable
private fun icon(tab: Tab): ImageVector = when (tab) {
    Tab.HOME -> Icons.Default.Home
    Tab.LIST -> Icons.AutoMirrored.Filled.List
    Tab.INSIGHTS -> ImageVector.vectorResource(R.drawable.ic_insights)
    Tab.SETTINGS -> Icons.Default.Settings
}
