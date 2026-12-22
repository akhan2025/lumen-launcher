package app.lumen.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface

internal val TileBase = Color(0xD5181F2D)
internal val Muted = Color.White.copy(alpha = .70f)

@Composable
internal fun FocusTile(
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    radius: Dp = 14.dp,
    accent: Color? = null,
    containerColor: Color = TileBase,
    idleBorderAlpha: Float = .13f,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Focus is a draw-only state change. Avoid a per-tile graphics layer
    // and animation frames on low-power TVs; the crisp outline responds
    // immediately to the remote while tile geometry remains unchanged.
    val shape = remember(radius) { RoundedCornerShape(radius) }
    // Keep the cached paths/brushes attached when a parent recomposes
    // for unrelated content. Only size, visual styling and the focus draw
    // state should affect this edge, not freshly allocated draw lambdas.
    val edge = remember(radius, accent, idleBorderAlpha) {
        Modifier.drawWithCache {
            val corner = radius.toPx()
            val activeWidth = 2.5.dp.toPx()
            val idleWidth = 1.dp.toPx()
            val activeColor = accent?.let { lerp(Color.White, it, .58f) } ?: Color(0xFFF0D7AB)
            // A static glass-style edge: opalescent on top and
            // saturated below, without any actual blur/composition.
            val highlight = Brush.verticalGradient(
                listOf(lerp(activeColor, Color.White, .35f), activeColor),
            )
            val idleColor = Color.White.copy(alpha = idleBorderAlpha)
            val activeBorder = Stroke(activeWidth)
            val activeUnderlay = Stroke(activeWidth + 1.75.dp.toPx())
            val idleBorder = Stroke(idleWidth)
            val underlayColor = Color.Black.copy(alpha = .42f)
            val activeOrigin = Offset(activeWidth / 2f, activeWidth / 2f)
            val idleOrigin = Offset(idleWidth / 2f, idleWidth / 2f)
            val activeBounds = Size((size.width - activeWidth).coerceAtLeast(0f),
                (size.height - activeWidth).coerceAtLeast(0f))
            val idleBounds = Size((size.width - idleWidth).coerceAtLeast(0f),
                (size.height - idleWidth).coerceAtLeast(0f))
            val activeCorners = CornerRadius((corner - activeWidth / 2f).coerceAtLeast(0f))
            val idleCorners = CornerRadius((corner - idleWidth / 2f).coerceAtLeast(0f))
            onDrawWithContent {
                drawContent()
                // Resolve focus in the draw phase; no per-key
                // geometry changes, remeasurement or scaling.
                if (focused) {
                    drawRoundRect(underlayColor, activeOrigin, activeBounds, activeCorners,
                        style = activeUnderlay)
                    drawRoundRect(highlight, activeOrigin, activeBounds, activeCorners,
                        style = activeBorder)
                } else if (idleBorderAlpha > 0f) {
                    drawRoundRect(idleColor, idleOrigin, idleBounds, idleCorners,
                        style = idleBorder)
                }
            }
        }
    }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                }
            }
            .semantics { contentDescription = label },
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f,
            disabledScale = 1f, focusedDisabledScale = 1f),
        border = ClickableSurfaceDefaults.border(border = Border.None, focusedBorder = Border.None,
            pressedBorder = Border.None, disabledBorder = Border.None, focusedDisabledBorder = Border.None),
        glow = ClickableSurfaceDefaults.glow(glow = Glow.None, focusedGlow = Glow.None, pressedGlow = Glow.None),
        colors = ClickableSurfaceDefaults.colors(containerColor = containerColor, focusedContainerColor = containerColor, pressedContainerColor = containerColor),
    ) {
        Box(
            Modifier.fillMaxSize().clip(shape)
                .then(edge),
            content = content,
        )
    }
}
