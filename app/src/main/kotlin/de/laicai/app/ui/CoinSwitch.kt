package de.laicai.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** A switch whose knob is an old coin. Turned on, it rolls over to the right, turns gold and leaves waves behind. */
@Composable
fun CoinSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    // Springs a little past its place, which the colors don't follow.
    val way by animateFloatAsState(if (on) 1f else 0f, spring(0.7f, 380f), label = "coin")
    Canvas(modifier.minimumInteractiveComponentSize().toggleable(on, interactionSource = null, indication = null, role = Role.Switch, onValueChange = onChange).size(58.dp, 34.dp).clip(CircleShape)) {
        val gilded = way.coerceIn(0f, 1f)
        val track = lerp(lerp(scheme.surfaceVariant, scheme.onSurface, 0.16f), if (dark) Color(0xFF55555C) else Color(0xFF111111), gilded)
        val face = lerp(if (dark) Color(0xFFB9B9BF) else Color.White, Gold, gilded)
        val edge = lerp(lerp(scheme.surfaceVariant, scheme.onSurface, 0.45f), Color(0xFFB87A14), gilded)
        drawRect(track)
        waves(9.dp.toPx(), track, lerp(track, Gold, gilded), stroke = 0.8.dp.toPx()) { x, _ -> 0.75f * (1 - x * 1.15f) }

        val gap = 3.5.dp.toPx()
        val r = size.height / 2 - gap
        val middle = Offset(lerp(gap + r, size.width - gap - r, way), center.y)
        val line = Stroke(1.3.dp.toPx())
        val hole = r * 0.62f
        drawCircle(face, r, middle)
        drawCircle(edge, r - 2.6.dp.toPx(), middle, style = line)
        rotate(270f * way, middle) {
            val corner = Offset(middle.x - hole / 2, middle.y - hole / 2)
            drawRoundRect(track, corner, Size(hole, hole), CornerRadius(hole * 0.12f))
            drawRoundRect(edge, corner, Size(hole, hole), CornerRadius(hole * 0.12f), style = line)
        }
    }
}
