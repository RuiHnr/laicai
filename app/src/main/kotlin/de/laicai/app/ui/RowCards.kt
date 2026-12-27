package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** One row of a card that is cut into slips, one per row. Only the card's outer corners, at its [first] and [last] row, are fully round. */
@Composable
fun Modifier.slip(first: Boolean, last: Boolean): Modifier {
    val top = if (first) 24.dp else 6.dp
    val bottom = if (last) 24.dp else 6.dp
    return padding(start = 12.dp, end = 12.dp, top = if (first) 5.dp else 0.dp, bottom = if (last) 5.dp else 3.dp)
        .clip(RoundedCornerShape(top, top, bottom, bottom)).background(MaterialTheme.colorScheme.surfaceVariant)
}

/** The same for a row of [rows]. */
@Composable
fun <T> Modifier.slip(row: T, rows: List<T>) = slip(row == rows.first(), row == rows.last())

/** A row that is a card of its own. */
@Composable
fun Modifier.rowCard() = padding(horizontal = 12.dp, vertical = 3.5.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
