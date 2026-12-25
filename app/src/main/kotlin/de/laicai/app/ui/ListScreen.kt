package de.laicai.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.EntryKind
import java.time.YearMonth

@Composable
fun ListScreen(shown: Shown, padding: PaddingValues, month: YearMonth, onMonth: (YearMonth) -> Unit, category: Category?, onClearCategory: () -> Unit, onOpen: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var transfers by rememberSaveable { mutableStateOf(false) }
    val list = remember(shown, month, query, transfers, category) {
        val base = if (transfers) shown.overview.entries else shown.overview.visible
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        base.filter { e ->
            (words.isNotEmpty() || e.month == month) && (category == null || (e.kind == EntryKind.SPENDING && e.category == category)) &&
                words.all { it in "${e.title} ${e.tx.name} ${e.tx.purpose} ${e.category.label}".lowercase() }
        }
    }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp), singleLine = true,
            placeholder = { Text("Search all months") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "Clear search") } },
        )
        if (query.isBlank()) MonthSwitcher(month, onMonth)
        Row(Modifier.padding(horizontal = 16.dp)) {
            if (category != null) {
                FilterChip(true, onClearCategory, { Text(category.label) }, Modifier.padding(end = 8.dp), trailingIcon = { Icon(Icons.Default.Close, "Remove filter") })
            }
            FilterChip(transfers, { transfers = !transfers }, { Text("Show hidden ones") })
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 80.dp)) {
            if (transfers) item {
                Text(
                    "Includes transfers between your accounts and paybacks that are merged into a bill.",
                    Modifier.padding(20.dp, 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list.isEmpty()) item {
                Text(if (query.isBlank()) "Nothing in ${month.label()}." else "Nothing found.", Modifier.padding(20.dp, 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(list, key = { it.tx.id }) { EntryRow(it, { onOpen(it.tx.id) }) }
        }
    }
}
