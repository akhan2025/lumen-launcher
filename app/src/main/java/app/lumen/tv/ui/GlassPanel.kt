package app.lumen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

// A restrained optical surface: dark ink for legible text over varied
// wallpapers, with a cooler top highlight and single warm-neutral rim.
// Static draws only; no backdrop blur, shadows or offscreen compositing.
private val GlassFill = Brush.verticalGradient(
    listOf(Color(0xF0212B39), Color(0xF5101722)),
)
private val GlassRim = Brush.verticalGradient(
    listOf(Color(0x70E2ECF5), Color(0x1BE2ECF5)),
)

internal fun Modifier.glassPanel(shape: Shape): Modifier =
    background(GlassFill, shape).border(1.dp, GlassRim, shape)
