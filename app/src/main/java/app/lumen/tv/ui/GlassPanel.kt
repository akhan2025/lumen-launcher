package app.lumen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

// A restrained, translucent optical surface. No live backdrop blur or
// offscreen compositing: the low-power TV draws a single gradient and rim.
private val GlassFill = Brush.verticalGradient(
    listOf(Color(0xE3273545), Color(0xEC101923)),
)
private val GlassRim = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = .32f), Color.White.copy(alpha = .09f)),
)

internal fun Modifier.glassPanel(shape: Shape): Modifier =
    background(GlassFill, shape).border(1.dp, GlassRim, shape)
