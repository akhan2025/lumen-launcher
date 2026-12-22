package app.lumen.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.artworkKey
import app.lumen.tv.domain.playbackPresentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CinemaInk = Color(0xFF0E161F)
private val CinemaGold = Color(0xFFE6BD87)
private val CinemaText = Color(0xFFF4F0E9)

/**
 * Cinema's feature is a real provider-published Watch Next item; callers
 * decide which item is featured. No focus-dependent selection, synthetic
 * metadata or remote title lookup is performed here.
 *
 * Size and composition remain the same with or without an image. A stable
 * artwork key retains the decoded image when playback metadata refreshes.
 * FocusTile supplies the stationary draw-only focus treatment.
 */
@Composable
internal fun CinemaHero(
    program: WatchNextItem,
    actions: HomeActions,
    allowOnlineArtwork: Boolean,
    modifier: Modifier,
    height: Dp,
    resumeModifier: Modifier,
    detailsModifier: Modifier,
    onResumeFocus: () -> Unit,
    onDetailsFocus: () -> Unit,
    onResume: () -> Unit,
    onDetails: () -> Unit,
) {
    val artworkKey = program.artworkKey()
    var artwork by remember(actions, artworkKey, allowOnlineArtwork) {
        mutableStateOf<Artwork?>(null)
    }
    LaunchedEffect(actions, artworkKey, allowOnlineArtwork) {
        artwork = actions.programArtwork(program, allowOnlineArtwork)
    }

    val shape = remember { RoundedCornerShape(16.dp) }

    BoxWithConstraints(
        modifier.height(height).clip(shape).testTag("cinema-hero"),
    ) {
        val textWidth = when {
            maxWidth < 400.dp -> .78f
            maxWidth < 620.dp -> .64f
            else -> .55f
        }
        val source = artwork?.bitmap
        val rasterSize = remember(constraints.maxWidth, constraints.maxHeight) {
            cinemaBackdropSize(constraints.maxWidth, constraints.maxHeight)
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // Keyed state means a new program or size never briefly displays the
        // previous raster. Focus movement and playback progress are not keys.
        var raster by remember(source, rasterSize, textWidth, rtl) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(source, rasterSize, textWidth, rtl) {
            if (source != null && rasterSize != null) {
                raster = withContext(Dispatchers.Default) {
                    renderCinemaBackdrop(source, rasterSize, textWidth, rtl)?.asImageBitmap()
                }
            }
        }
        val backdrop = raster
        if (backdrop != null) {
            // One opaque image instead of drawing the large art plus two
            // full-hero alpha scrims each time the scene is rendered.
            Image(backdrop, contentDescription = null, modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.FillBounds)
        } else {
            // Immediate, visually identical fallback while the static raster
            // is prepared, when artwork is missing, or on a provider failure.
            val base = remember {
                Brush.horizontalGradient(listOf(CinemaInk, Color(0xFF14202C), Color(0xFF213446)))
            }
            val verticalScrim = remember {
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    .61f to Color.Transparent,
                    1f to CinemaInk.copy(alpha = .69f),
                )
            }
            val horizontalScrim = remember(textWidth) {
                Brush.horizontalGradient(
                    0f to CinemaInk,
                    (textWidth - .19f) to CinemaInk,
                    textWidth to CinemaInk.copy(alpha = .87f),
                    (textWidth + (1f - textWidth) * .48f) to CinemaInk.copy(alpha = .36f),
                    1f to CinemaInk.copy(alpha = 0f),
                )
            }
            Box(Modifier.matchParentSize().background(base))
            source?.let { bitmap ->
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth(.68f).fillMaxHeight()
                        .align(Alignment.CenterEnd),
                    alignment = Alignment.CenterEnd,
                    contentScale = ContentScale.Fit,
                )
            }
            Box(Modifier.matchParentSize().background(horizontalScrim))
            Box(Modifier.matchParentSize().background(verticalScrim))
        }

        val h = maxHeight
        val tiny = h < 120.dp
        val compact = h < 195.dp
        val verticalInset = when {
            tiny -> 6.dp
            compact -> 12.dp
            else -> 16.dp
        }
        val horizontalInset = if (maxWidth < 620.dp) 13.dp else 22.dp
        val actionHeight = when {
            tiny -> 28.dp
            compact -> 34.dp
            else -> 39.dp
        }
        val titleSize = (h.value * .16f).coerceIn(24f, 54f)
        val playback = program.playbackPresentation()

        Column(
            Modifier.fillMaxWidth(textWidth).fillMaxHeight()
                .align(Alignment.CenterStart)
                .padding(horizontal = horizontalInset, vertical = verticalInset),
        ) {
            // Buttons get their own fixed measured band. Long titles and
            // tiny TV viewports cannot crowd the two actions off-screen.
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
            ) {
                if (h >= 138.dp) {
                    Text(
                        "CONTINUE WATCHING",
                        color = CinemaGold,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = if (compact) 10.sp else 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.8.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
                }

                Text(
                    program.title,
                    Modifier.testTag("cinema-feature-title"),
                    color = CinemaText,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Normal,
                    fontSize = titleSize.sp,
                    lineHeight = (titleSize * 1.11f).sp,
                    letterSpacing = (-.9f).sp,
                    maxLines = if (h >= 225.dp) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = program.subtitle?.takeIf(String::isNotBlank)
                if (subtitle != null && h >= 165.dp) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        subtitle,
                        color = CinemaText.copy(alpha = .78f),
                        fontSize = if (compact) 12.sp else 15.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (playback != null) {
                    Spacer(Modifier.height(if (tiny) 2.dp else 7.dp))
                    CinemaPlaybackMeter(playback.fraction, playback.remainingMinutes, compact)
                }
            }
            Spacer(Modifier.height(if (tiny) 4.dp else 8.dp))

            Row(
                Modifier.widthIn(max = 258.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FocusTile(
                    label = "Resume featured",
                    modifier = Modifier.weight(.58f).height(actionHeight).then(resumeModifier),
                    onClick = onResume,
                    onFocus = onResumeFocus,
                    radius = 8.dp,
                    accent = Color(0xFFD49B5C),
                    containerColor = Color(0xFFF0E6D5),
                    idleBorderAlpha = .18f,
                ) {
                    Row(
                        Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Canvas(Modifier.size(if (tiny) 9.dp else 11.dp)) {
                            drawPath(
                                Path().apply {
                                    moveTo(size.width * .13f, 0f)
                                    lineTo(size.width, size.height / 2f)
                                    lineTo(size.width * .13f, size.height)
                                    close()
                                },
                                color = CinemaInk,
                            )
                        }
                        Text("Resume", color = CinemaInk,
                            fontSize = if (tiny) 12.sp else 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                FocusTile(
                    label = "Details featured",
                    modifier = Modifier.weight(.42f).height(actionHeight).then(detailsModifier),
                    onClick = onDetails,
                    onFocus = onDetailsFocus,
                    radius = 8.dp,
                    accent = CinemaGold,
                    containerColor = Color(0x243B5062),
                    idleBorderAlpha = .31f,
                ) {
                    Text(
                        "Details", Modifier.align(Alignment.Center),
                        color = CinemaText, fontSize = if (tiny) 12.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The timeline and time label exist only for valid provider playback data. */
@Composable
private fun CinemaPlaybackMeter(fraction: Float, remainingMinutes: Long?, compact: Boolean) {
    val shape = remember { RoundedCornerShape(2.dp) }
    Row(
        Modifier.widthIn(max = 252.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier.weight(1f).height(3.dp).clip(shape)
                .background(Color.White.copy(alpha = .17f))
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                },
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(CinemaGold, shape))
        }
        if (remainingMinutes != null) {
            Text(
                "${remainingMinutes} min left",
                color = CinemaText.copy(alpha = .76f),
                fontSize = if (compact) 10.sp else 12.sp,
                lineHeight = 14.sp,
                maxLines = 1,
            )
        }
    }
}
