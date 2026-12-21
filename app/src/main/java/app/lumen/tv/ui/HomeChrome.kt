package app.lumen.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.domain.FocusTarget
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A single, fixed-height Home header. Both actionable targets retain their existing focus anchors. */
@Composable
internal fun HomeHeader(
    margin: Dp,
    anchor: (FocusTarget) -> Modifier,
    onFocus: (FocusTarget) -> Unit,
    onHdmi: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = margin).drawBehind {
            // A fine rule separates fixed system controls from the movable gallery.
            drawLine(Color.White.copy(alpha = .19f), Offset(0f, size.height - 1.dp.toPx()),
                Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.dp.toPx())
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Canvas(Modifier.size(25.dp)) {
                // A restrained mark that reads as a luminous aperture, not a navigable control.
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(Color(0xFFF0D7AB), size.minDimension * .16f, center)
                drawCircle(Color(0xBFF0D7AB), size.minDimension * .39f, center,
                    style = Stroke(1.2.dp.toPx()))
                drawCircle(Color(0x46F0D7AB), size.minDimension * .49f, center,
                    style = Stroke(.75.dp.toPx()))
            }
            Text(
                "LUMEN", color = Color(0xFFF5F2EB),
                style = MaterialTheme.typography.titleMedium,
                fontSize = 21.sp, letterSpacing = 3.9.sp, lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        Clock()
        Spacer(Modifier.width(21.dp))
        UtilityButton("HDMI", FocusTarget.Hdmi, 88.dp, anchor, onFocus, onHdmi)
        Spacer(Modifier.width(9.dp))
        UtilityButton("Settings", FocusTarget.Settings, 112.dp, anchor, onFocus, onSettings)
    }
}

@Composable
private fun UtilityButton(
    label: String,
    target: FocusTarget,
    width: Dp,
    anchor: (FocusTarget) -> Modifier,
    onFocus: (FocusTarget) -> Unit,
    onClick: () -> Unit,
) {
    FocusTile(
        label,
        Modifier.width(width).height(34.dp).then(anchor(target)),
        onClick = onClick, onFocus = { onFocus(target) },
        radius = 17.dp, accent = Color(0xFFD8E6EA),
        containerColor = Color.White.copy(alpha = .09f),
        idleBorderAlpha = .18f,
    ) {
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Canvas(Modifier.size(13.dp)) {
                val stroke = 1.25.dp.toPx()
                val ink = Color(0xFFDEE4ED)
                val w = size.width
                val h = size.height
                if (target == FocusTarget.Hdmi) {
                    drawRoundRect(ink, Offset(w * .07f, h * .24f), Size(w * .86f, h * .52f),
                        CornerRadius(w * .16f), style = Stroke(stroke))
                    for (i in 0..2) {
                        val x = w * (.30f + i * .20f)
                        drawLine(ink, Offset(x, h * .43f), Offset(x, h * .57f), stroke, StrokeCap.Round)
                    }
                } else {
                    val center = Offset(w / 2f, h / 2f)
                    drawCircle(ink, w * .29f, center, style = Stroke(stroke))
                    drawCircle(ink, w * .095f, center, style = Stroke(stroke))
                    for (i in 0..7) {
                        val theta = i * PI / 4.0
                        val dx = cos(theta).toFloat()
                        val dy = sin(theta).toFloat()
                        drawLine(ink, center + Offset(dx * w * .31f, dy * h * .31f),
                            center + Offset(dx * w * .45f, dy * h * .45f), stroke, StrokeCap.Round)
                    }
                }
            }
            Text(label, color = Color(0xFFF2F4F8), style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
        }
    }
}
