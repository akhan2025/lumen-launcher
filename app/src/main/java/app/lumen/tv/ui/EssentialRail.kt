package app.lumen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.domain.FocusTarget

internal val EssentialBackground = Color(0xFF0B1015)
private val EssentialSurface = Color(0xFF223337)
private val EssentialMint = Color(0xFFC7F0DB)
private val EssentialMuted = Color(0xFFAABBC1)
private val EssentialStroke = Color(0x24DBEBF1)

/**
 * Essential's stationary navigation, independent of the vertically scrolling body.
 * The caller provides a bounded width (128 dp or more recommended) and the logical
 * anchors; this rail deliberately never requests or remembers navigation focus itself.
 */
@Composable
internal fun EssentialRail(
    modifier: Modifier,
    anchor: (FocusTarget) -> Modifier,
    onFocus: (FocusTarget) -> Unit,
    onHome: () -> Unit,
    onApps: () -> Unit,
    onWatchNext: () -> Unit,
    onPersonalize: () -> Unit,
) {
    BoxWithConstraints(modifier.drawBehind {
        val edge = size.width - .5.dp.toPx()
        drawLine(EssentialStroke, Offset(edge, 0f), Offset(edge, size.height), strokeWidth = 1.dp.toPx())
    }) {
        val compact = maxWidth < 152.dp
        val tileHeight = if (maxHeight < 250.dp) 38.dp else 43.dp
        Column(
            Modifier.fillMaxSize().padding(top = 4.dp, end = if (compact) 7.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // These are shortcuts within the Home surface (All Apps and Personalize
            // open shared overlays). The Home marker denotes the current surface;
            // the remote's independent focus ring still tracks whichever item is focused.
            EssentialNavItem("Home", FocusTarget.EssentialHome, EssentialGlyph.Home,
                true, tileHeight, compact, anchor, onFocus, onHome)
            EssentialNavItem("All apps", FocusTarget.EssentialApps, EssentialGlyph.Apps,
                false, tileHeight, compact, anchor, onFocus, onApps)
            EssentialNavItem("Watch next", FocusTarget.EssentialWatchNext, EssentialGlyph.Watch,
                false, tileHeight, compact, anchor, onFocus, onWatchNext)
            Spacer(Modifier.height(3.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(EssentialStroke))
            Spacer(Modifier.height(3.dp))
            EssentialNavItem("Personalize", FocusTarget.EssentialPersonalize, EssentialGlyph.Settings,
                false, tileHeight, compact, anchor, onFocus, onPersonalize)
        }
    }
}

private enum class EssentialGlyph { Home, Apps, Watch, Settings }

@Composable
private fun EssentialNavItem(
    title: String,
    target: FocusTarget,
    glyph: EssentialGlyph,
    selected: Boolean,
    height: Dp,
    compact: Boolean,
    anchor: (FocusTarget) -> Modifier,
    onFocus: (FocusTarget) -> Unit,
    onClick: () -> Unit,
) {
    val foreground = if (selected) Color(0xFFF3F8F5) else EssentialMuted
    FocusTile(
        label = if (target == FocusTarget.EssentialApps) "All apps shortcut" else title,
        modifier = Modifier.fillMaxWidth().height(height).then(anchor(target)),
        onClick = onClick,
        onFocus = { onFocus(target) },
        radius = 9.dp,
        accent = EssentialMint,
        containerColor = if (selected) EssentialSurface else Color.Transparent,
        idleBorderAlpha = 0f,
    ) {
        if (selected) {
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 4.dp)
                    .height(20.dp).width(3.dp)
                    .background(EssentialMint, RoundedCornerShape(2.dp)),
            )
        }
        Row(
            Modifier.align(Alignment.CenterStart).fillMaxWidth()
                .padding(start = if (compact) 10.dp else 13.dp, end = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            EssentialNavGlyph(glyph, if (selected) EssentialMint else EssentialMuted,
                Modifier.size(if (compact) 17.dp else 20.dp))
            Text(
                title,
                color = foreground,
                style = MaterialTheme.typography.titleMedium,
                fontSize = if (compact) 13.sp else 15.sp,
                lineHeight = 18.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Hand-drawn, scaled line glyphs keep the minimalist rail readable without assets.
 * The glyph geometry depends only on the slot size/density and its immutable icon.
 * Cache paths, stroke and control positions so a sibling's scrolling/focus redraw
 * does not recreate vector geometry or nested collections for the fixed sidebar.
 */
@Composable
private fun EssentialNavGlyph(glyph: EssentialGlyph, ink: Color, modifier: Modifier) {
    val drawing = remember(glyph, ink) {
        Modifier.drawWithCache {
            val d = size.minDimension
            fun p(x: Float, y: Float) = Offset(d * x, d * y)
            val weight = 1.45.dp.toPx()
            val stroke = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (glyph) {
                EssentialGlyph.Home -> {
                    val path = Path().apply {
                        moveTo(d * .13f, d * .46f)
                        lineTo(d * .50f, d * .15f)
                        lineTo(d * .87f, d * .46f)
                        moveTo(d * .23f, d * .43f)
                        lineTo(d * .23f, d * .85f)
                        lineTo(d * .41f, d * .85f)
                        lineTo(d * .41f, d * .61f)
                        lineTo(d * .59f, d * .61f)
                        lineTo(d * .59f, d * .85f)
                        lineTo(d * .77f, d * .85f)
                        lineTo(d * .77f, d * .43f)
                    }
                    onDrawBehind { drawPath(path, ink, style = stroke) }
                }
                EssentialGlyph.Apps -> {
                    val origins = listOf(p(.16f, .16f), p(.16f, .55f), p(.55f, .16f), p(.55f, .55f))
                    val bounds = Size(d * .29f, d * .29f)
                    val corner = CornerRadius(d * .055f)
                    onDrawBehind {
                        origins.forEach { origin ->
                            drawRoundRect(ink, origin, bounds, corner, style = stroke)
                        }
                    }
                }
                EssentialGlyph.Watch -> {
                    val origin = p(.12f, .24f)
                    val bounds = Size(d * .76f, d * .52f)
                    val corner = CornerRadius(d * .095f)
                    val path = Path().apply {
                        moveTo(d * .43f, d * .37f)
                        lineTo(d * .63f, d * .50f)
                        lineTo(d * .43f, d * .63f)
                        close()
                    }
                    onDrawBehind {
                        drawRoundRect(ink, origin, bounds, corner, style = stroke)
                        drawPath(path, ink, style = stroke)
                    }
                }
                EssentialGlyph.Settings -> {
                    // Three controls, with gaps where their knobs are rendered.
                    // Keep the existing line-cap and knob geometry in cached pixel coordinates.
                    val controls = listOf(.28f to .42f, .50f to .69f, .72f to .36f)
                    val tracks = Path().apply {
                        controls.forEach { (y, knob) ->
                            moveTo(d * .14f, d * y)
                            lineTo(d * (knob - .09f), d * y)
                            moveTo(d * (knob + .09f), d * y)
                            lineTo(d * .86f, d * y)
                        }
                    }
                    val knobs = controls.map { (y, knob) -> p(knob, y) }
                    val knobRadius = d * .073f
                    onDrawBehind {
                        drawPath(tracks, ink, style = stroke)
                        knobs.forEach { drawCircle(ink, knobRadius, it, style = stroke) }
                    }
                }
            }
        }
    }
    Spacer(modifier.then(drawing))
}
