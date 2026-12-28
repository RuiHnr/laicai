package de.laicai.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.Shown
import de.laicai.core.Entry
import de.laicai.core.EuroSource
import de.laicai.core.Foreign
import de.laicai.core.Money
import de.laicai.core.OtherCurrencies
import kotlin.math.abs

/** For a payment in another currency: asks for its euros, or says where they come from. */
@Composable
fun EurosPart(shown: Shown, e: Entry, model: AppModel) {
    val foreign = e.tx.foreign?.takeIf { e.parts.isEmpty() } ?: return
    var open by remember(e.tx.id) { mutableStateOf(false) }
    val size = Money.format(foreign.copy(amount = abs(foreign.amount)))
    if (e.needsEuros) {
        val options = remember(shown, e) { OtherCurrencies.options(shown.ledger, e.tx) }
        Text("PayPal didn't say what this was in euros, so it isn't counted yet.", Modifier.padding(20.dp, 20.dp, 20.dp, 4.dp), style = MaterialTheme.typography.bodyLarge)
        if (options.isNotEmpty()) {
            SectionTitle("Is it one of these?")
            Panel {
                for (o in options) shown.overview.entry(o.id)?.let { row ->
                    MergedRow("${row.title}, ${o.date.inRow()}", { EntryLogos(row, 28.dp) }, -abs(o.amount), { model.setEurosFrom(e.tx.id, o) })
                }
            }
        }
        BigButton("Enter the amount in €", "cash", { open = true })
    } else {
        val yours = foreign.source == EuroSource.YOU
        Row(
            Modifier.fillMaxWidth().clickable(yours) { open = true }.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Glyph("cash")
            val from = when (foreign.source) { EuroSource.YOU -> "you"; EuroSource.BANK -> "your bank"; else -> "PayPal" }
            Text("Paid as $size, euros from $from".let { if (foreign.amount > 0) it.replaceFirst("Paid", "Received") else it }, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (yours) Glyph("pencil", "Change the amount in €", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (open) EurosDialog(foreign, abs(e.tx.amount), { open = false }) { model.setEuros(e.tx.id, it) }
}

private enum class Way { EUROS, PER_EURO, PER_UNIT }

/** Takes the amount itself or an exchange rate, in whichever direction the receipt has it. */
@Composable
private fun EurosDialog(foreign: Foreign, now: Long, onClose: () -> Unit, onSave: (Long) -> Unit) {
    var way by remember { mutableStateOf(Way.EUROS) }
    var text by remember { mutableStateOf(if (now == 0L) "" else Money.format(now).removeSuffix("\u00a0€")) }
    val unit = Money.symbol(foreign.currency)
    val cents = (if (way == Way.EUROS) Money.parse(text) else Money.parseRate(text)?.let { Money.convert(foreign, it, ofForeign = way == Way.PER_UNIT) })?.takeIf { it > 0 }
    AlertDialog(
        onClose,
        title = { Text("What was ${Money.format(foreign.copy(amount = abs(foreign.amount)))} in euros?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((w, label) in listOf(Way.EUROS to "Amount", Way.PER_EURO to "1 € = … $unit", Way.PER_UNIT to "1 $unit = … €")) {
                        FilterChip(way == w, { if (way != w) { way = w; text = "" } }, { Text(label) })
                    }
                }
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusFirst(), singleLine = true, isError = text.isNotBlank() && cents == null,
                    label = { Text(when (way) { Way.EUROS -> "Amount in €"; Way.PER_EURO -> "$unit for 1 €"; Way.PER_UNIT -> "€ for 1 $unit" }) },
                    supportingText = { Text(if (way != Way.EUROS && cents != null) "Makes ${Money.format(cents)}" else "PayPal shows it in the details of the payment.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = { TextButton({ onSave(cents!!); onClose() }, enabled = cents != null) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
