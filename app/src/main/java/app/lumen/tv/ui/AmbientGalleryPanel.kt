@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import app.lumen.tv.data.AmbientGalleryFiles
import app.lumen.tv.data.AmbientPhoto
import app.lumen.tv.domain.AmbientGallerySession
import app.lumen.tv.domain.AmbientCategory
import app.lumen.tv.domain.AmbientOrder
import app.lumen.tv.domain.AmbientInterval
import app.lumen.tv.domain.WallpaperChoice
import kotlinx.coroutines.delay

private const val AmbientChromeMillis = 5_000L

/** Manual, full-screen exhibit. No system screensaver, wake lock or Home wallpaper mutation. */
@Composable
internal fun AmbientGalleryPanel(
    start: WallpaperChoice,
    photos: List<WallpaperChoice>,
    category: AmbientCategory,
    order: AmbientOrder,
    interval: AmbientInterval,
    exitLabel: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var session by remember(start, photos, order) { mutableStateOf(AmbientGallerySession.create(photos, start, order)) }
    // Keep just the last good frame until the requested photo has decoded.
    var displayed by remember(start, photos, order) { mutableStateOf<AmbientPhoto?>(null) }
    val desired = session.current
    LaunchedEffect(context, start, photos, order, desired) {
        val requested = desired
        if (requested == WallpaperChoice.Gradient) {
            displayed = null
            return@LaunchedEffect
        }
        if (displayed?.choice == requested) return@LaunchedEffect
        val next = AmbientGalleryFiles.load(context, requested)
        // A stale result must never overwrite a newer directional request.
        if (session.current == requested) {
            if (next != null) displayed = next
            else session = session.unavailable(requested)
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = false,
        decorFitsSystemWindows = false,
    )) {
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val foreground = windowFocused && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
        val requester = remember { FocusRequester() }
        var chromeVisible by remember { mutableStateOf(true) }
        var interaction by remember { mutableIntStateOf(0) }
        var centerDown by remember { mutableStateOf(false) }
        val playing = session.playing

        LaunchedEffect(windowFocused) {
            if (windowFocused) {
                // Dialog window focus arrives after the window is attached.
                // This node is the only D-pad target in the exhibit.
                repeat(3) {
                    withFrameNanos { }
                    try { requester.requestFocus() } catch (_: IllegalStateException) { }
                }
            } else {
                centerDown = false
            }
        }
        LaunchedEffect(foreground) {
            if (!foreground) {
                session = session.pause()
                centerDown = false
            }
        }
        LaunchedEffect(playing, desired, displayed?.choice, foreground, interaction, interval) {
            if (!playing || !foreground || displayed?.choice != desired) return@LaunchedEffect
            // Wait through the next Compose frame after publication; do not
            // include queue/decode time in the dwell interval.
            withFrameNanos { }
            delay(interval.millis)
            if (session.playing && session.current == desired && displayed?.choice == desired) {
                session = session.step(forward = true)
            }
        }
        LaunchedEffect(interaction, foreground, displayed?.choice) {
            chromeVisible = true
            if (foreground) {
                delay(AmbientChromeMillis)
                chromeVisible = false
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .testTag("ambient-surface")
                .semantics { stateDescription = if (playing) "Rotation playing" else "Rotation paused" }
                .onPreviewKeyEvent { event ->
                    val center = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                    when {
                        center -> {
                            if (event.type == KeyEventType.KeyDown) centerDown = true
                            else if (event.type == KeyEventType.KeyUp && centerDown) {
                                centerDown = false
                                session = session.togglePlay()
                                interaction++
                            }
                            true
                        }
                        event.key == Key.DirectionLeft || event.key == Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyDown) {
                                session = session.step(forward = event.key == Key.DirectionRight)
                                interaction++
                            }
                            true
                        }
                        event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                            if (event.type == KeyEventType.KeyDown) interaction++
                            true
                        }
                        else -> false
                    }
                }.focusRequester(requester).focusable(),
        ) {
            val frame = displayed
            val empty = session.photos.isEmpty()
            if (frame != null && !empty) {
                Image(frame.image, contentDescription = null, modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit)
            } else {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(LumenBackground, LumenBackgroundEnd))),
                    contentAlignment = Alignment.Center) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (empty) "No photos available" else "Opening gallery…", color = Color.White,
                            fontFamily = FontFamily.Serif, fontSize = 32.sp)
                        if (empty) {
                            Spacer(Modifier.height(8.dp))
                            Text(if (category == AmbientCategory.All)
                                "Install a local wallpaper pack to display your photographs and art."
                                else "No local photos in ${category.label}. Choose another collection or install a pack.",
                                color = Muted, fontSize = 16.sp)
                            Spacer(Modifier.height(10.dp))
                            Text(exitLabel, color = Color.White, fontSize = 16.sp)
                        }
                    }
                }
            }
            if (chromeVisible && frame != null && !empty) {
                val margin = if (maxWidth < 720.dp || maxHeight < 460.dp) 24.dp else 48.dp
                val titleSize = if (maxWidth < 720.dp) 27.sp else 36.sp
                val photoCount = session.photos.size
                val frameIndex = session.photos.indexOf(frame.choice) + 1
                val switching = frame.choice != desired
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .padding(horizontal = margin, vertical = 28.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Ambient Gallery · ${category.label}", color = Color(0xFFF0D7AB), fontSize = 11.sp,
                                letterSpacing = 1.4.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Text(frame.choice.label, Modifier.testTag("ambient-title"), color = Color.White,
                                fontFamily = FontFamily.Serif, fontSize = titleSize,
                                lineHeight = 40.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            (frame.credit ?: frame.choice.artist)?.let { credit ->
                                Text(credit, color = Color(0xFFE5E1D8), fontSize = 15.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(9.dp))
                            Text(if (switching) "Loading next scene…" else if (photoCount > 1)
                                "←  →  Browse     ·     OK  Play / pause     ·     Back  Exit"
                                else "Back  Exit", color = Muted, fontSize = 13.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (photoCount > 1) {
                            val progress = if (order == AmbientOrder.Ordered) "$frameIndex / $photoCount" else "$photoCount photos"
                            val status = if (playing) "Playing" else "Paused"
                            Text("$status · ${order.label} · $progress",
                                color = Color.White, fontSize = 13.sp,
                                modifier = Modifier.background(Color(0xAA15191E), RoundedCornerShape(30.dp))
                                    .padding(horizontal = 14.dp, vertical = 9.dp))
                        }
                    }
                }
            }
        }
    }
}
