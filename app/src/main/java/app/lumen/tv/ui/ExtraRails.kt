package app.lumen.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.FocusTarget
import app.lumen.tv.domain.HdmiInput

/**
 * Complement Favorites with the real, installed non-favorite apps. Use the
 * same fixed geometry but an external caption treatment; original logos and
 * banners are never recolored. Geometry remains independent of artwork loads
 * and focus state so artwork cannot make the row jump.
 */
@Composable
internal fun ExploreRail(
    apps: List<AppTile>,
    actions: HomeActions,
    list: LazyListState,
    width: Dp,
    margin: Dp,
    gap: Dp,
    anchor: (FocusTarget) -> Modifier,
    focus: (FocusTarget) -> Unit,
    menu: (AppTile) -> Unit,
) {
    if (apps.isEmpty()) return

    RailHeading("More apps", margin)
    LazyRow(
        state = list,
        modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(apps, key = { "explore:${it.id}" }) { app ->
            val target = FocusTarget.ExploreApp(app.id)
            var artwork by remember(app, actions) { mutableStateOf<Artwork?>(null) }
            LaunchedEffect(app, actions) { artwork = actions.appArtwork(app) }
            Column(Modifier.width(width)) {
                FocusTile(
                    app.label,
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(anchor(target)),
                    onClick = { actions.launchApp(app) },
                    onLongClick = { menu(app) },
                    onFocus = { focus(target) },
                    radius = GalleryCardRadius,
                    containerColor = Color(0x352B3947),
                    idleBorderAlpha = if (artwork?.isIcon == false) .08f else .22f,
                    accent = artwork?.focusAccentArgb?.let { Color(it) },
                ) {
                    AppTileArt(artwork, app.label, showLabel = false)
                }
                // Banners already carry their brand; icon-only artwork
                // needs a readable caption. Preserve the same band height
                // while artwork is loading or the icon/banner type changes.
                if (artwork?.isIcon == true) TileCaption(app.label)
                else Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Explicit shortcuts for available hardware and wallpaper preferences. Unlike
 * the app/episode rows these are utility tiles, not fabricated media cards;
 * the icon shapes are deliberately simple, static functional affordances.
 */
@Composable
internal fun QuickActionsRail(
    inputs: List<HdmiInput>,
    actions: HomeActions,
    list: LazyListState,
    width: Dp,
    margin: Dp,
    gap: Dp,
    anchor: (FocusTarget) -> Modifier,
    focus: (FocusTarget) -> Unit,
    openWallpaper: () -> Unit,
    openAmbient: () -> Unit,
) {
    RailHeading("Quick access", margin)
    LazyRow(
        state = list,
        modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(inputs, key = { "input:${it.id}" }) { input ->
            val target = FocusTarget.Input(input.id)
            QuickAction(
                label = input.label,
                icon = QuickIcon.Input,
                width = width,
                modifier = anchor(target),
                onClick = { actions.launchHdmi(input) },
                onFocus = { focus(target) },
                accent = Color(0xFF81B4D8),
            )
        }
        item(key = "quick:wallpaper") {
            val target = FocusTarget.QuickWallpaper
            QuickAction(
                label = "Wallpapers",
                icon = QuickIcon.Wallpaper,
                width = width,
                modifier = anchor(target),
                onClick = openWallpaper,
                onFocus = { focus(target) },
                accent = Color(0xFFE5BC8C),
            )
        }
        item(key = "quick:ambient") {
            val target = FocusTarget.QuickAmbient
            QuickAction(
                label = "Ambient gallery",
                icon = QuickIcon.Ambient,
                width = width,
                modifier = anchor(target),
                onClick = openAmbient,
                onFocus = { focus(target) },
                accent = Color(0xFFF0D7AB),
            )
        }
    }
}

private enum class QuickIcon { Input, Wallpaper, Ambient }

/**
 * Keep the item slot the same dimensions as the app gallery for navigation;
 * within it the focusable control is a small, horizontally arranged capsule.
 */
@Composable
private fun QuickAction(
    label: String,
    icon: QuickIcon,
    width: Dp,
    modifier: Modifier,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    accent: Color,
) {
    Box(Modifier.width(width).aspectRatio(16f / 9f), contentAlignment = Alignment.TopCenter) {
        FocusTile(
            label,
            Modifier.fillMaxWidth().height(40.dp).then(modifier),
            onClick = onClick,
            onFocus = onFocus,
            radius = 20.dp,
            accent = accent,
            containerColor = Color(0x1F283A49),
            idleBorderAlpha = .38f,
        ) {
            QuickActionArt(label, icon)
        }
    }
}

@Composable
private fun QuickActionArt(label: String, icon: QuickIcon) {
    // A static brighter optical highlight and a compact line glyph.
    // No blur, scaling or background art is necessary for a utility.
    val surface = remember {
        Brush.verticalGradient(listOf(Color(0x45687F93), Color(0x16121C29)))
    }
    val glyph = Color(0xFFE2EAF1)
    Box(Modifier.fillMaxSize().background(surface)) {
        Row(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(22.dp, 18.dp)) {
                val stroke = Stroke(
                    width = 1.65.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val w = size.width
                val h = size.height
                when (icon) {
                    QuickIcon.Input -> {
                        // An HDMI socket outline including its inset pins.
                        val outline = Path().apply {
                            moveTo(.10f * w, .22f * h)
                            lineTo(.90f * w, .22f * h)
                            lineTo(.90f * w, .58f * h)
                            lineTo(.73f * w, .78f * h)
                            lineTo(.27f * w, .78f * h)
                            lineTo(.10f * w, .58f * h)
                            close()
                        }
                        drawPath(outline, glyph, style = stroke)
                        for (index in 0..4) {
                            val x = (.29f + index * .105f) * w
                            drawLine(glyph, Offset(x, .39f * h), Offset(x, .51f * h),
                                strokeWidth = stroke.width, cap = StrokeCap.Round)
                        }
                    }
                    QuickIcon.Ambient -> {
                        // A display frame with a small play glyph.
                        drawRoundRect(glyph,
                            topLeft = Offset(.05f * w, .10f * h),
                            size = Size(.90f * w, .80f * h),
                            cornerRadius = CornerRadius(3.dp.toPx()), style = stroke)
                        val play = Path().apply {
                            moveTo(.42f * w, .29f * h)
                            lineTo(.64f * w, .50f * h)
                            lineTo(.42f * w, .71f * h)
                            close()
                        }
                        drawPath(play, glyph, style = stroke)
                    }
                    QuickIcon.Wallpaper -> {
                        // Landscape-frame symbol: not a synthetic wallpaper.
                        drawRoundRect(
                            glyph,
                            topLeft = Offset(.05f * w, .10f * h),
                            size = Size(.90f * w, .80f * h),
                            cornerRadius = CornerRadius(3.dp.toPx()),
                            style = stroke,
                        )
                        drawCircle(glyph, radius = h * .095f, center = Offset(.73f * w, .34f * h), style = stroke)
                        val mountains = Path().apply {
                            moveTo(.16f * w, .76f * h)
                            lineTo(.37f * w, .43f * h)
                            lineTo(.56f * w, .68f * h)
                            lineTo(.67f * w, .55f * h)
                            lineTo(.86f * w, .76f * h)
                        }
                        drawPath(mountains, glyph, style = stroke)
                    }
                }
            }
            Text(
                label,
                color = Color(0xFFF1F4F7),
                style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
            )
        }
    }
}
