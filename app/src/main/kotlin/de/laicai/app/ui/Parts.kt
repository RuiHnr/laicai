package de.laicai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.R
import de.laicai.core.Account
import de.laicai.core.AccountKind
import de.laicai.core.BankBrand
import de.laicai.core.brand
import de.laicai.core.Category
import de.laicai.core.Entry
import de.laicai.core.EntryKind
import de.laicai.core.Ledger
import de.laicai.core.Money
import de.laicai.core.Period
import de.laicai.core.Span
import de.laicai.core.brand
import de.laicai.core.isRenamed
import de.laicai.core.nameOf
import de.laicai.core.styleOf
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The data behind the screens, for small parts that need a category's look or an account's logo. */
val LocalLedger = staticCompositionLocalOf { Ledger() }

private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val monthOnly = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val shortDayYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val headerDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val longDay = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/** The year only shows when it isn't this one. */
fun YearMonth.label(): String = format(if (year == LocalDate.now().year) monthOnly else monthName)
fun Period.label(): String = when (span) {
    Span.MONTH -> month.label()
    Span.YEAR -> "${month.year}"
    Span.ALL -> "All time"
}
/** Goes at the end of a sentence. */
fun Period.within(): String = if (span == Span.ALL) "so far" else "in ${label()}"
val Span.label: String get() = when (this) { Span.MONTH -> "Month"; Span.YEAR -> "Year"; Span.ALL -> "All time" }
fun LocalDate.short(): String = format(shortDay)
fun LocalDate.header(): String = if (year == LocalDate.now().year) format(headerDay) else format(longDay)
/** For a row that has no header with its day. */
fun LocalDate.inRow(): String = format(if (year == LocalDate.now().year) shortDay else shortDayYear)
fun LocalDate.long(): String = format(longDay)

@Composable
fun Glyph(name: String, label: String? = null, modifier: Modifier = Modifier, size: Dp = 26.dp, tint: Color = LocalContentColor.current, gold: Color = tint.gold().copy(alpha = tint.alpha)) {
    val part = AppIcons.gold(name) ?: return Icon(AppIcons[name], label, modifier.size(size), tint)
    Box(modifier.size(size)) {
        Icon(AppIcons[name], label, Modifier.size(size), tint)
        Icon(part, null, Modifier.size(size), gold)
    }
}

@Composable
fun GlyphButton(name: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = LocalContentColor.current) =
    IconButton(onClick, modifier.size(48.dp), enabled) { Glyph(name, label, tint = tint) }

private val TitleShape = RoundedCornerShape(15.dp)

/** For the actions next to the title of a [Page]: filled like the account and category buttons, so the waves stay behind them. */
@Composable
fun TitleButton(name: String, label: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.semantics { role = Role.Button }, shape = TitleShape, color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.size(44.dp), Alignment.Center) { Glyph(name, label) }
    }

/** The same with a word. */
@Composable
fun TitleButton(text: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.padding(end = 4.dp).semantics { role = Role.Button }, shape = TitleShape, color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.height(44.dp).padding(horizontal = 14.dp), Alignment.Center) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }

@Composable
fun categoryColor(category: Category): Color = LocalLaicaiColors.current.palette[LocalLedger.current.styleOf(category).color]

@Composable
fun categoryName(category: Category): String = LocalLedger.current.nameOf(category)

/** A solid square in the category's color with its icon. */
@Composable
fun CategoryBadge(category: Category, modifier: Modifier = Modifier, size: Dp = 44.dp, label: String? = categoryName(category)) =
    Badge(LocalLedger.current.styleOf(category).icon, categoryColor(category), modifier, size, label)

@Composable
fun Badge(icon: String, color: Color, modifier: Modifier = Modifier, size: Dp = 44.dp, label: String? = null) {
    // Gold parts would get lost on a category's color, but not on a plain one.
    val plain = MaterialTheme.colorScheme.run { color == surfaceVariant || color == background || color == surfaceContainerHighest }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(color).drawBehind { if (size >= 40.dp && !plain) badgeWaves(color) }, Alignment.Center) {
        Glyph(icon, label, size = size * 0.55f, tint = color.ink(), gold = if (plain) color.ink().gold() else color.ink())
    }
}

/** The badge of a row: a known brand's logo with the plain badge in its corner, or just the plain badge. */
@Composable
fun EntryBadge(entry: Entry, size: Dp = 44.dp) {
    val brand = entry.brand
    if (brand == null) PlainBadge(entry, size) else BrandBadge(brand, size) { PlainBadge(entry, it) }
}

/** The category's badge. A split purchase shows its two largest parts side by side. */
@Composable
fun SpendingBadge(entry: Entry, size: Dp = 44.dp) {
    if (entry.split.isEmpty()) return CategoryBadge(entry.category, size = size)
    val ledger = LocalLedger.current
    val halves = entry.split.sortedByDescending { it.second }.take(2).map { it.first }
    Row(Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).semantics { contentDescription = entry.categoryName }) {
        for (c in halves) {
            val color = categoryColor(c)
            Box(Modifier.weight(1f).fillMaxHeight().background(color), Alignment.Center) {
                // Too small to make out in the corner of a logo, where the colors have to do.
                if (size >= 26.dp) Glyph(ledger.styleOf(c).icon, size = size * 0.4f, tint = color.ink(), gold = color.ink())
            }
        }
    }
}

/** The category, or two arrows for money that only moves between your accounts. */
@Composable
private fun PlainBadge(entry: Entry, size: Dp) = when (entry.kind) {
    EntryKind.SPENDING -> SpendingBadge(entry, size)
    EntryKind.INCOME -> CategoryBadge(entry.category, size = size)
    EntryKind.TRANSFER -> Badge("transfer", MaterialTheme.colorScheme.surfaceContainerHighest, size = size, label = "Between your accounts")
}

@Composable
fun AccountLogo(kind: AccountKind, modifier: Modifier = Modifier, size: Dp = 20.dp, label: String? = kind.brand.label) = BankLogo(kind.brand, modifier, size, label)

@Composable
fun BankLogo(brand: BankBrand, modifier: Modifier = Modifier, size: Dp = 20.dp, label: String? = brand.label) = Image(
    painterResource(
        when (brand) {
            BankBrand.DKB -> R.drawable.logo_dkb
            BankBrand.PAYPAL -> R.drawable.logo_paypal
            BankBrand.SPARKASSE -> R.drawable.logo_sparkasse
        },
    ),
    label, modifier.size(size),
)

/** The accounts an entry came through. Merged rows can have several, but each logo shows once. */
@Composable
fun EntryLogos(entry: Entry, size: Dp = 20.dp) {
    val accounts = LocalLedger.current.accounts
    entry.txs.map { it.accountId }.distinct().mapNotNull { id -> accounts.find { it.id == id }?.kind }
        .distinctBy { it.brand }.forEach { AccountLogo(it, size = size) }
}

/** "DKB card" needs telling apart from "DKB account", but a lone account doesn't need its name next to its logo. */
fun List<Account>.needsName(account: Account): Boolean = count { it.kind.brand == account.kind.brand } > 1

@Composable
fun Amount(cents: Long, modifier: Modifier = Modifier, sign: Boolean = false, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, strike: Boolean = false) =
    Text(
        Money.format(cents, sign), modifier, color = color, maxLines = 1, softWrap = false,
        style = style.copy(textDecoration = if (strike) TextDecoration.LineThrough else null),
    )

/** What an entry came to, in its own currency while nobody knows the euros. */
fun Entry.money(cents: Long = net): String = tx.foreign?.takeIf { needsEuros }?.let { Money.format(it, kind == EntryKind.INCOME) } ?: Money.format(cents, kind == EntryKind.INCOME)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)

/** The large title of a tab, with its actions on the right. */
@Composable
fun ScreenTitle(text: String, actions: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 12.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
        actions()
    }

@Composable
fun PeriodSwitcher(period: Period, onChange: (YearMonth) -> Unit, modifier: Modifier = Modifier, onHold: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val unit = if (period.span == Span.YEAR) "year" else "month"
        val now = YearMonth.now()
        if (period.span != Span.ALL) GlyphButton("chevron-left", "Previous $unit", { period.previous?.let { onChange(it.month) } })
        Text(period.label(), Modifier.weight(1f).combinedClickable(onClickLabel = "Back to this $unit", onLongClickLabel = MORE, onLongClick = onHold) { onChange(now) }.padding(12.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (period.span != Span.ALL) GlyphButton("chevron-right", "Next $unit", { period.next(now)?.let { onChange(it.month) } }, enabled = period.next(now) != null)
    }

/** The one main action of a screen. */
@Composable
fun BigButton(text: String, icon: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    Button(onClick, modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 54.dp), enabled, contentPadding = PaddingValues(horizontal = 20.dp)) {
        Glyph(icon, size = 24.dp)
        Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
    }

/** A setting with an icon and a switch. The whole row can be tapped. */
@Composable
fun Toggle(title: String, icon: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val change = { next: Boolean ->
        haptics.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onChange(next)
    }
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Switch) { change(!on) }.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        CoinSwitch(on, change)
    }
}

/**
 * One line in any transaction list, on a card that the [modifier] draws, such as a [slip]. A merged bill shows your share, with the original amount struck
 * through. [amount] can be less, when only one part of a split purchase is meant. Holding it down
 * shows more about it, or does [onHold]. While several are being selected, [selected] says whether this one is.
 */
@Composable
fun EntryRow(entry: Entry, onClick: () -> Unit, modifier: Modifier = Modifier, amount: Long = entry.net, dated: Boolean = false, titleLines: Int = 2, selected: Boolean? = null, enabled: Boolean = true, onHold: (() -> Unit)? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val transfer = entry.kind == EntryKind.TRANSFER
    val hold = LocalHold.current
    val card = MaterialTheme.colorScheme.surfaceVariant
    val back by animateColorAsState(MaterialTheme.colorScheme.primary.copy(alpha = if (selected == true) 0.13f else 0f), label = "selected")
    Row(
        modifier.fillMaxWidth().drawBehind { if (entry.kind == EntryKind.INCOME && amount > 0) gotWaves(card); drawRect(back) }
            .combinedClickable(
                enabled, role = Role.Checkbox.takeIf { selected != null },
                onLongClickLabel = if (selected != null) null else if (onHold != null) "Select" else MORE,
                onLongClick = onHold ?: { hold(Held.Transaction(entry.tx.id)) }, onClick = onClick,
            )
            .then(if (selected != null) Modifier.semantics { toggleableState = ToggleableState(selected) } else Modifier).alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(selected != null, enter = expandHorizontally(bouncy()) + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Checkbox(selected == true, null, Modifier.padding(end = 14.dp).clearAndSetSemantics {}, enabled)
            }
            EntryBadge(entry)
        }
        Column(Modifier.weight(1f)) {
            Text(entry.title, maxLines = titleLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = if (transfer) muted else Color.Unspecified)
            // The logo alone doesn't say which of several accounts at one bank this is, but your own name for it does.
            val accounts = LocalLedger.current.accounts
            val account = accounts.find { it.id == entry.tx.accountId }?.takeIf { it.isRenamed && accounts.needsName(it) }?.name
            listOfNotNull(entry.tx.date.inRow().takeIf { dated }, account).takeIf { it.isNotEmpty() }
                ?.let { Text(it.joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = muted) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (entry.parts.isNotEmpty()) Glyph("arrows-join", "${entry.parts.size} merged", size = 19.dp, tint = muted)
            if (entry.kind == EntryKind.SPENDING && entry.fixed) Glyph("lock", "Fixed cost", size = 18.dp, tint = muted)
            EntryLogos(entry)
        }
        Column(horizontalAlignment = Alignment.End) {
            val income = entry.kind == EntryKind.INCOME
            if (entry.needsEuros) Text("not in € yet", style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, softWrap = false)
            else if (amount != entry.net) Text("of ${Money.format(entry.net)}", style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, softWrap = false)
            else if (entry.net != entry.gross) Amount(entry.gross, style = MaterialTheme.typography.labelSmall, color = muted, strike = true)
            Text(
                entry.money(amount), maxLines = 1, softWrap = false, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (transfer) muted else if (income) LocalLaicaiColors.current.goodText else Color.Unspecified,
            )
        }
    }
}

/** Changes a name. An empty one goes back to the original, which [hint] explains. */
@Composable
fun NameDialog(current: String, hint: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    // Everything is selected, so typing replaces it.
    var text by remember { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
    AlertDialog(
        onClose, title = { Text("Name") },
        text = { OutlinedTextField(text, { text = it }, Modifier.focusFirst(), singleLine = true, supportingText = { Text(hint) }) },
        confirmButton = { TextButton({ if (text.text != current) onSave(text.text); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}


/** Opens the keyboard for this field as soon as it appears. */
@Composable
fun Modifier.focusFirst(): Modifier {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    return focusRequester(focus)
}
