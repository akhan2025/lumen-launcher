package app.lumen.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.lumen.tv.domain.FocusTarget
import app.lumen.tv.domain.WallpaperChoice

private val GalleryInk = Color(0xFFF7F4EE)

/** Actual visible scene, not the persisted anchor or a focused app.
 * The existing wallpaper loader swaps this metadata and image together.
 */
@Composable
internal fun GalleryMasthead(
    choice: WallpaperChoice,
    modifier: Modifier,
    height: Dp,
    pickerModifier: Modifier,
    onPickerFocus: () -> Unit,
    onPicker: () -> Unit,
) {
    val compact = height < 145.dp
    val titleSize = (height.value * .29f).coerceIn(27f, 65f)
    Row(
        modifier.padding(bottom = if (compact) 8.dp else 18.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(Modifier.weight(1f)) {
            if (height >= 110.dp && choice != WallpaperChoice.Gradient) {
                Text("IN THE GALLERY", color = GalleryInk.copy(alpha = .76f),
                    fontSize = 10.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 2.1.sp, maxLines = 1)
                Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
            }
            Text(
                choice.label, Modifier.testTag("gallery-scene-title"),
                color = GalleryInk,
                fontFamily = FontFamily.Serif, fontSize = titleSize.sp,
                lineHeight = (titleSize * 1.13f).sp, letterSpacing = (-1).sp,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
            )
            if (choice.artist != null && height >= 120.dp) {
                Spacer(Modifier.height(3.dp))
                Text(choice.artist, color = GalleryInk.copy(alpha = .82f),
                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FocusTile(
            "Change scene",
            Modifier.width(if (compact) 117.dp else 142.dp).height(35.dp).then(pickerModifier),
            onClick = onPicker, onFocus = onPickerFocus,
            radius = 19.dp, accent = Color(0xFFEADBC3),
            containerColor = Color(0x27101B24), idleBorderAlpha = .40f,
        ) {
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                SceneGlyph()
                Text("Change scene", color = GalleryInk, fontSize = if (compact) 12.sp else 14.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SceneGlyph() {
    Canvas(Modifier.size(17.dp, 14.dp)) {
        val stroke = 1.15.dp.toPx()
        drawRoundRect(GalleryInk, cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(stroke))
        val mountains = Path().apply {
            moveTo(size.width * .1f, size.height * .8f)
            lineTo(size.width * .37f, size.height * .43f)
            lineTo(size.width * .58f, size.height * .69f)
            lineTo(size.width * .76f, size.height * .51f)
            lineTo(size.width * .9f, size.height * .7f)
        }
        drawPath(mountains, GalleryInk, style = Stroke(stroke))
        drawCircle(GalleryInk, size.height * .07f, Offset(size.width * .75f, size.height * .24f))
    }
}

/** Only photos available in the local pack are shown. Thumbnails reuse the
 * picker's bounded, IO-only decode cache. No downloads or invented entries. */
@Composable
internal fun GalleryScenesRail(
    scenes: List<WallpaperChoice>,
    active: WallpaperChoice,
    list: LazyListState,
    width: Dp,
    margin: Dp,
    gap: Dp,
    anchor: (FocusTarget) -> Modifier,
    onFocus: (FocusTarget) -> Unit,
    onSelect: (WallpaperChoice) -> Unit,
    onExhibit: (WallpaperChoice) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(end = margin),
        verticalAlignment = Alignment.CenterVertically) {
        RailHeading("Scenes", margin)
        Spacer(Modifier.width(12.dp))
        Text("Hold OK to view", color = Muted, fontSize = 12.sp, maxLines = 1)
    }
    LazyRow(
        state = list,
        modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(scenes, key = { it.id }) { choice ->
            val target = FocusTarget.Scene(choice)
            val current = choice == active
            Column(Modifier.width(width)) {
                FocusTile(
                    "Scene: ${choice.label}",
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(anchor(target))
                        .then(if (current) Modifier.semantics { stateDescription = "Current wallpaper" } else Modifier),
                    onClick = { onSelect(choice) },
                    onLongClick = { onExhibit(choice) },
                    onFocus = { onFocus(target) },
                    radius = GalleryCardRadius,
                    accent = Color(0xFFF0D7AB),
                    containerColor = Color(0x180D1C24),
                    idleBorderAlpha = .16f,
                ) {
                    WallpaperPreview(choice, Modifier.fillMaxSize())
                }
                Row(Modifier.fillMaxWidth().height(25.dp).padding(top = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(choice.label, Modifier.weight(1f), color = GalleryInk, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (current) {
                        Spacer(Modifier.width(6.dp))
                        Text("Current", color = Color(0xFFF0D7AB), fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
