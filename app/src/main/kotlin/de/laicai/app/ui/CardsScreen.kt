package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import de.laicai.core.Period
import de.laicai.core.cards
import kotlinx.coroutines.launch

/** All cards that aren't there yet, already with your numbers. A tap adds one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCard(shown: Shown, now: CardData, onClose: () -> Unit, onAdd: (CardKind) -> Unit) {
    val cards = shown.ledger.cards
    // Some only have something to show for a month.
    val month = rememberCardData(shown, Period(now.month), now.only)
    val none = remember { CardLinks({ _, _, _, _ -> }, {}, {}, {}, {}, {}) }
    val fixed = remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onClose, sheetState = sheet, containerColor = scheme.background) { Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        Text("Add a card", Modifier.padding(20.dp, 0.dp, 20.dp, 10.dp), style = MaterialTheme.typography.titleLarge)
        for (kind in CardKind.entries) if (kind.repeats || cards.none { it.kind == kind }) Column(Modifier.padding(bottom = 14.dp)) {
            Box {
                Box(Modifier.clearAndSetSemantics {}) {
                    Card(InsightCard.of(kind), if (kind.fits(now.span)) now else month, none, fixed, {}, {}, 0, null, if (kind == CardKind.RING) Modifier else Modifier.padding(12.dp, 5.dp))
                }
                // Over the whole card, so that a tap adds it instead of doing what the card does.
                Box(
                    Modifier.matchParentSize().padding(12.dp, 5.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
                        scope.launch { sheet.hide() }.invokeOnCompletion { onClose(); onAdd(kind) }
                    }.clearAndSetSemantics { contentDescription = "Add ${kind.title}" },
                ) {
                    Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(40.dp).clip(CircleShape).background(scheme.primary), Alignment.Center) { Glyph("plus", tint = scheme.onPrimary) }
                }
            }
            Text(kind.why, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    } }
}

private val CardKind.why: String
    get() = when (this) {
        CardKind.RING -> "Where your money went."
        CardKind.NET -> "Your income minus everything you spent, fixed costs included."
        CardKind.AVERAGE -> "What a normal month costs you, without fixed costs."
        CardKind.PER_DAY -> "What's left of your limit, spread over the days until the month ends."
        CardKind.PACE -> "This month next to a usual one, and where it will probably end."
        CardKind.USUAL -> "Which categories make a month more expensive or cheaper."
        CardKind.CATEGORY -> "One category month by month. You can add this card several times."
        CardKind.SHOPS -> "Where most of your money goes, and how often you go there."
        CardKind.FAVORITES -> "The shop that gets most of your money, for each category."
        CardKind.BIGGEST -> "Your most expensive purchases."
        CardKind.IN_OUT -> "Whether money was left over, month by month."
        CardKind.REGULAR -> "What comes every month, and what got more expensive."
        CardKind.PAID_BACK -> "How much of your bills friends covered."
        CardKind.MONTHS -> "Your spending month by month, next to your limit."
        CardKind.INCOME -> "What you received, and what for."
        CardKind.ACCOUNTS -> "The balance of each account."
    }
