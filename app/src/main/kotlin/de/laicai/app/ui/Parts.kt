package de.laicai.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Money
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val longDay = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)

fun YearMonth.label(): String = format(monthName)
fun LocalDate.short(): String = format(shortDay)
fun LocalDate.long(): String = format(longDay)

@Composable
fun Amount(cents: Long, modifier: Modifier = Modifier, sign: Boolean = false, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, strike: Boolean = false) =
    Text(
        Money.format(cents, sign), modifier, color = color, maxLines = 1, softWrap = false,
        style = style.copy(fontFeatureSettings = TABULAR, textDecoration = if (strike) TextDecoration.LineThrough else null),
    )

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)

@Composable
fun MonthSwitcher(month: YearMonth, onChange: (YearMonth) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onChange(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
        Text(month.label(), Modifier.weight(1f).clickable { onChange(YearMonth.now()) }.padding(12.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton({ onChange(month.plusMonths(1)) }, enabled = month < YearMonth.now()) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
    }

/** One line in any transaction list. A merged bill shows your share, with the original amount struck through. */
@Composable
fun EntryRow(entry: Entry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val detail = when {
        entry.kind == EntryKind.TRANSFER -> "Between your accounts"
        entry.paybacks.isNotEmpty() -> "${entry.category.label} · your share after ${entry.paybacks.size} ${if (entry.paybacks.size == 1) "payback" else "paybacks"}"
        entry.kind == EntryKind.INCOME -> if (entry.net != entry.tx.amount) "Received · rest after merging" else "Received"
        entry.fixed -> "${entry.category.label} · fixed"
        else -> entry.category.label
    }
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = if (entry.kind == EntryKind.TRANSFER) muted else Color.Unspecified)
            Text("${entry.tx.date.short()} · $detail", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            val income = entry.kind == EntryKind.INCOME
            Amount(
                entry.net, sign = income, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (entry.kind == EntryKind.TRANSFER) muted else if (income) MaterialTheme.colorScheme.primary else Color.Unspecified,
            )
            if (entry.net != entry.tx.amount) Amount(entry.tx.amount, style = MaterialTheme.typography.bodySmall, color = muted, strike = true)
        }
    }
}
