package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import de.laicai.app.Shown
import de.laicai.core.CardKind
import de.laicai.core.InsightCard
import de.laicai.core.cards
import java.time.YearMonth

/** A card with its place, because two can be set to the same category. */
private data class Slot(val place: Int, val card: InsightCard)

/** Your cards as short lines to drag, set and remove, and below them the others, already with your numbers. */
@Composable
fun CardsEditor(shown: Shown, month: YearMonth, padding: PaddingValues, onOptions: (Int) -> Unit, onChange: (String?, List<InsightCard>) -> Unit, onDone: () -> Unit) {
    val cards = shown.ledger.cards
    val slots = remember(cards) { cards.mapIndexed(::Slot) }
    val data = rememberCardData(shown, month, emptySet())
    val none = remember { CardLinks({ _, _, _ -> }, {}, {}, {}, {}, {}) }
    val fixed = remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(padding)) {
        ScreenTitle(EDIT_CARDS) {
            if (shown.ledger.insightCards != null) TextButton({ onChange("Cards reset", InsightCard.START) }) { Text("Reset") }
            GlyphButton("check", "Done", onDone)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
            ReorderGrid(slots, 1, 60.dp, { order -> onChange(null, order.map { it.card }) }, Modifier.padding(horizontal = 12.dp), {
                Text("Add a card", Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp), style = MaterialTheme.typography.titleMedium)
            }, handle = 56.dp) { slot -> CardLine(slot.card, { onOptions(slot.place) }) { onChange("Card removed", cards.filterIndexed { i, _ -> i != slot.place }) } }

            for (kind in CardKind.entries) if (kind.repeats || cards.none { it.kind == kind }) Column(Modifier.padding(bottom = 14.dp)) {
                Box {
                    Box(Modifier.clearAndSetSemantics {}) {
                        Card(InsightCard.of(kind), data, none, fixed, {}, {}, 0, null, if (kind == CardKind.RING) Modifier else Modifier.padding(12.dp, 5.dp))
                    }
                    // Over the whole card, so that a tap adds it instead of doing what the card does.
                    Box(
                        Modifier.matchParentSize().padding(12.dp, 5.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
                                onChange("Card added", cards + InsightCard.of(kind))
                                // Which category is the point of this card, so it asks right away.
                                if (kind == CardKind.CATEGORY) onOptions(cards.size)
                            }
                            .clearAndSetSemantics { contentDescription = "Add ${kind.title}" },
                    ) {
                        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(40.dp).clip(CircleShape).background(scheme.primary), Alignment.Center) { Glyph("plus", tint = scheme.onPrimary) }
                    }
                }
                Text(kind.why, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CardLine(card: InsightCard, onOptions: () -> Unit, onRemove: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val name = card.kind?.title.orEmpty()
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph("grip", tint = muted)
        Row(Modifier.weight(1f).padding(start = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f, fill = false), maxLines = 2, style = MaterialTheme.typography.bodyLarge)
            card.option()?.let { OptionChip(it, onOptions) }
        }
        GlyphButton("x", "Remove $name", onRemove)
    }
}

private val CardKind.why: String
    get() = when (this) {
        CardKind.RING -> "Where this month's money went."
        CardKind.NET -> "Your income minus everything you spent, fixed costs included."
        CardKind.AVERAGE -> "What a normal month costs you, without fixed costs."
        CardKind.PER_DAY -> "What's left of your limit, spread over the days until the month ends."
        CardKind.PACE -> "This month next to a usual one, and where it will probably end."
        CardKind.USUAL -> "Which categories make a month more expensive or cheaper."
        CardKind.CATEGORY -> "One category month by month. You can add this card several times."
        CardKind.SHOPS -> "Where most of your money goes, and how often you go there."
        CardKind.BIGGEST -> "The few purchases that made the month expensive."
        CardKind.IN_OUT -> "Whether money was left over, month by month."
        CardKind.REGULAR -> "What comes every month, and what got more expensive."
        CardKind.PAID_BACK -> "How much of your bills friends covered."
        CardKind.MONTHS -> "Your spending month by month, next to your limit."
        CardKind.INCOME -> "What you received this month."
        CardKind.ACCOUNTS -> "The balance of each account."
    }
