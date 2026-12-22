package app.lumen.tv.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.*
import java.util.Date
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun Clock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
    val dateFormat = remember {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), Locale.getDefault())
    }
    LaunchedEffect(context) {
        while (true) {
            now = Date()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Column(Modifier.width(86.dp).testTag("home-clock"), horizontalAlignment = Alignment.End) {
        Text(timeFormat.format(now), color = Color.White, style = MaterialTheme.typography.titleMedium,
            fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1)
        Text(dateFormat.format(now), color = Color.White.copy(alpha = .70f), fontSize = 10.sp,
            lineHeight = 13.sp, maxLines = 1)
    }
}

/**
 * A stable editorial shelf, not a cursor preview. The current provider's
 * featured program may change when viewing history refreshes, but navigating
 * apps and program tiles never changes the hero or requests different art.
 *
 * Keep the existing focus/wallpaper arguments for callers during the navigation
 * refactor; intentionally do not read either of them.
 */
@Composable
internal fun FocusedShelf(
    state: HomeUiState,
    focused: State<FocusTarget>,
    actions: HomeActions,
    modifier: Modifier,
    height: Dp,
    hasWallpaper: Boolean,
    featuredModifier: Modifier,
    onFeaturedFocus: () -> Unit,
    onFeaturedClick: (WatchNextItem) -> Unit,
) {
    val program = remember(state.programs) { featuredProgram(state) }
    val shelf = remember(program) {
        program?.let { ShelfContent.Program(it) } ?: ShelfContent.Empty
    }
    val allowOnline = state.loaded && state.prefs.onlineArtwork
    val imageKey = shelf.artworkKey()
    var tagged by remember(actions, imageKey, allowOnline) { mutableStateOf<ShelfArtwork<Artwork>?>(null) }
    LaunchedEffect(actions, imageKey, allowOnline) {
        if (program != null) tagged = actions.shelfArtwork(shelf, allowOnline)
    }
    TopShelf(shelf, tagged?.forShelf(shelf), modifier, height, featuredModifier, onFeaturedFocus, onFeaturedClick)
}

@Composable
private fun TopShelf(
    shelf: ShelfContent,
    artwork: Artwork?,
    modifier: Modifier,
    height: Dp,
    featuredModifier: Modifier,
    onFeaturedFocus: () -> Unit,
    onFeaturedClick: (WatchNextItem) -> Unit,
) {
    val program = (shelf as? ShelfContent.Program)?.item
    if (program == null) {
        // No fabricated feature or duplicate brand lockup. A vacant shelf is
        // intentionally a window onto the selected ambient photograph.
        Box(modifier)
        return
    }

    val duration = program.durationMs.coerceAtLeast(0L)
    val position = program.positionMs.coerceIn(0L, duration)
    val progress = if (duration > 0L) (position.toDouble() / duration).toFloat() else null
    val remaining = duration - position
    val subtitle = program.subtitle?.takeIf(String::isNotBlank)
    val remainingLabel = remaining.takeIf { it > 0L }?.let { "${(it - 1) / 60_000 + 1} min left" }

    // A gallery spread on the original wallpaper: visual art on the left
    // and editorial type on the right, with no enclosing surface. Keep the
    // two slots fixed while artwork loads or focus moves between rows.
    val micro = height < 92.dp
    val compact = height < 135.dp
    val roomy = height >= 180.dp
    val large = height >= 215.dp
    val resumeTint = remember {
        Brush.verticalGradient(listOf(Color(0xF7F6FCFF), Color(0xE0CADBE9)))
    }
    val ink = Color(0xFF203347)

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(
            if (micro) 12.dp else if (compact) 18.dp else 30.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(.55f).fillMaxHeight().padding(vertical = 2.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            // If the provider has no image, leave this as a window onto the
            // ambient wallpaper rather than inventing content or a grey box.
            artwork?.let { FeatureImage(it, Modifier.fillMaxSize(), compact) }
        }

        Column(Modifier.weight(.45f)) {
            if (height >= 125.dp) {
                Text(
                    "Continue watching",
                    color = Color(0xFFDDE7F0),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = if (compact) 11.sp else 13.sp,
                    lineHeight = if (compact) 14.sp else 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = .7.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
            }
            Text(
                program.title, Modifier.testTag("shelf-title"),
                color = Color.White, style = MaterialTheme.typography.headlineLarge,
                fontSize = when {
                    micro -> 21.sp
                    compact -> 28.sp
                    large -> 43.sp
                    else -> 36.sp
                },
                lineHeight = when {
                    micro -> 23.sp
                    compact -> 30.sp
                    large -> 47.sp
                    else -> 39.sp
                },
                maxLines = if (roomy) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
            if (height >= 104.dp && (subtitle != null || remainingLabel != null)) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Preserve the time label ahead of a long subtitle.
                    if (subtitle != null) {
                        FeatureMetadata(
                            subtitle, compact,
                            if (remainingLabel != null) Modifier.weight(1f, fill = false) else Modifier,
                        )
                    }
                    if (remainingLabel != null) {
                        if (subtitle != null) FeatureMetadata("  ·  ", compact)
                        FeatureMetadata(remainingLabel, compact)
                    }
                }
            }
            if (height >= 125.dp && progress != null) {
                Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                PlaybackMeter(
                    progress,
                    Modifier.width(if (roomy) 170.dp else 120.dp),
                )
            }
            Spacer(Modifier.height(if (micro) 4.dp else if (compact) 7.dp else 13.dp))
            FocusTile(
                label = "Resume featured",
                modifier = Modifier.width(if (micro) 108.dp else if (compact) 125.dp else 148.dp)
                    .height(if (micro) 25.dp else if (compact) 29.dp else 38.dp)
                    .then(featuredModifier),
                onClick = { onFeaturedClick(program) },
                onFocus = onFeaturedFocus,
                radius = 22.dp,
                // The opal fill is always readable; the existing stationary
                // focus outline gets a stronger blue edge on this light CTA.
                accent = Color(0xFF316EB3),
            ) {
                Box(Modifier.matchParentSize().background(resumeTint))
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.size(if (micro) 10.dp else 12.dp)) {
                        drawPath(
                            Path().apply {
                                moveTo(size.width * .13f, 0f)
                                lineTo(size.width, size.height / 2f)
                                lineTo(size.width * .13f, size.height)
                                close()
                            },
                            ink,
                        )
                    }
                    Text(
                        "Resume", color = ink, style = MaterialTheme.typography.titleMedium,
                        fontSize = if (micro) 13.sp else 15.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureMetadata(text: String, compact: Boolean, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = Color.White.copy(alpha = .80f),
        style = MaterialTheme.typography.bodyLarge,
        fontSize = if (compact) 13.sp else 15.sp,
        lineHeight = if (compact) 16.sp else 19.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PlaybackMeter(progress: Float, modifier: Modifier) {
    // Genuine duration/position from Watch Next; no animation or dummy fill.
    val shape = remember { RoundedCornerShape(3.dp) }
    Box(modifier.height(3.dp).clip(shape).background(Color.White.copy(alpha = .21f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f))
            .background(Color(0xFFD9E3EA)))
    }
}

@Composable
private fun FeatureImage(artwork: Artwork, modifier: Modifier, compact: Boolean) {
    val bitmap = artwork.bitmap
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val aspect = remember(bitmap) {
        bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
    }
    val shape = remember(compact) { RoundedCornerShape(if (compact) 10.dp else 15.dp) }
    val opticalEdge = remember {
        Brush.verticalGradient(listOf(Color(0x80EFF6FC), Color(0x29465D74)))
    }
    BoxWithConstraints(modifier) {
        // Size the edge to the actual image, not to a background placeholder.
        // Both landscape and portrait provider art keep their intrinsic ratio.
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        Box(
            Modifier.align(if (aspect > 1.25f) Alignment.CenterStart else Alignment.Center)
                .size(width, height)
                .clip(shape)
                .border(1.dp, opticalEdge, shape),
        ) {
            Image(
                image, contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
