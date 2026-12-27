package de.laicai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import de.laicai.app.Notice

/** A notice as Compose's snackbar wants it. [onOnlyThis] is the second choice next to undoing, where there is one. */
class NoticeVisuals(notice: Notice, onOnlyThis: () -> Unit) : SnackbarVisuals {
    override val message = notice.text
    override val actionLabel = if (notice.undo != null) "Undo" else null
    override val withDismissAction = notice.undo == null
    // Two choices take longer to read.
    override val duration = if (notice.undo != null && notice.onlyThis == null) SnackbarDuration.Short else SnackbarDuration.Long
    val onlyThis: (() -> Unit)? = onOnlyThis.takeIf { notice.onlyThis != null }
}

/** What just happened, with the ways to take it back. */
@Composable
fun NoticeBar(data: SnackbarData) {
    val scheme = MaterialTheme.colorScheme
    val onlyThis = (data.visuals as? NoticeVisuals)?.onlyThis
    CompositionLocalProvider(LocalContentColor provides scheme.inverseOnSurface) {
        Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(scheme.inverseSurface).padding(start = 18.dp, end = 6.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(data.visuals.message, Modifier.weight(1f).padding(top = 12.dp, bottom = if (onlyThis == null) 12.dp else 0.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                if (onlyThis == null) data.visuals.actionLabel?.let { NoticeButton(it, data::performAction) } ?: GlyphButton("x", "Dismiss", data::dismiss)
            }
            if (onlyThis != null) Row(Modifier.fillMaxWidth(), Arrangement.End) {
                NoticeButton("Only this one", onlyThis)
                NoticeButton(data.visuals.actionLabel.orEmpty(), data::performAction)
            }
        }
    }
}

@Composable
private fun NoticeButton(text: String, onClick: () -> Unit) =
    TextButton(onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)) { Text(text) }
