package de.laicai.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.Category
import de.laicai.core.Money
import de.laicai.core.MonthSummary
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun InsightsScreen(shown: Shown, padding: PaddingValues, month: YearMonth, onMonth: (YearMonth) -> Unit, onCategory: (Category) -> Unit) {
    val summary = remember(shown, month) { shown.overview.summary(month) }
    val history = remember(shown, month) { (5L downTo 0L).map { shown.overview.summary(month.minusMonths(it)) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
        if (shown.ledger.accounts.isNotEmpty()) {
            SectionTitle("Accounts")
            for (a in shown.ledger.accounts) {
                Row(Modifier.fillMaxWidth().padding(20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name)
                        Text(a.balanceDate?.let { "As of ${it.short()}" } ?: "No balance in the file", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    a.balance?.let { Amount(it, style = MaterialTheme.typography.titleMedium) }
                }
            }
            val known = shown.ledger.accounts.mapNotNull { it.balance }
            if (known.size > 1) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(20.dp, 10.dp)) {
                    Text("Together", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Amount(known.sum(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        MonthSwitcher(month, onMonth, Modifier.padding(top = 16.dp))
        SectionTitle("Where it went")
        if (summary.byCategory.isEmpty()) Text("No spending in ${month.label()}.", Modifier.padding(20.dp, 4.dp), color = muted)
        val top = summary.byCategory.maxOfOrNull { it.second } ?: 1
        for ((category, cents) in summary.byCategory) {
            Column(Modifier.fillMaxWidth().clickable { onCategory(category) }.padding(20.dp, 8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(category.label, Modifier.weight(1f))
                    Amount(cents)
                }
                Box(
                    Modifier.padding(top = 6.dp).fillMaxWidth((cents.toFloat() / top).coerceAtLeast(0.01f)).height(8.dp)
                        .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        SectionTitle("Last six months")
        Text("Without fixed costs. Tap a month to see it.", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = muted)
        MonthBars(history, month, onMonth)
    }
}

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

@Composable
private fun MonthBars(history: List<MonthSummary>, selected: YearMonth, onMonth: (YearMonth) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val limit = history.last().limit?.takeIf { it > 0 }
    val top = maxOf(history.maxOf { it.spent }, limit ?: 0, 1)
    Column(Modifier.fillMaxWidth().padding(20.dp, 16.dp)) {
        Box(Modifier.fillMaxWidth().height(160.dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                for (m in history) {
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clickable { onMonth(m.month) }
                            .semantics { contentDescription = "${m.month.label()}: ${Money.format(m.spent)}" },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        if (m.spent > 0) Box(
                            Modifier.widthIn(max = 28.dp).fillMaxWidth().fillMaxHeight(m.spent.toFloat() / top)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (m.month == selected) colors.primary else colors.primary.copy(alpha = 0.45f)),
                        )
                    }
                }
            }
            if (limit != null) Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1 - limit.toFloat() / top)
                drawLine(colors.onSurfaceVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in history) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(m.month.format(shortMonth), style = MaterialTheme.typography.bodySmall, fontWeight = if (m.month == selected) FontWeight.Bold else null)
                Text("${(m.spent + 50) / 100}\u00a0€", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
        if (limit != null) Text("Dashed line: your limit of ${Money.format(limit)}", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
