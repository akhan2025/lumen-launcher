@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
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
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientChromeVisibility
import app.lumen.tv.domain.AmbientCaption
import app.lumen.tv.domain.AmbientFraming
import app.lumen.tv.domain.AmbientOrder
import app.lumen.tv.domain.AmbientInterval
import app.lumen.tv.domain.IdleDismissKey
import app.lumen.tv.domain.WallpaperChoice
import kotlinx.coroutines.delay

private const val AmbientChromeMillis = 5_000L

/** Manual, full-screen exhibit. No system screensaver, wake lock or Home wallpaper mutation. */
@Composable
internal fun AmbientGalleryPanel(
    start: AmbientEntry,
    photos: List<AmbientEntry>,
    category: AmbientCategory,
    order: AmbientOrder,
    interval: AmbientInterval,
    framing: AmbientFraming,
    caption: AmbientCaption,
    exitLabel: String,
    exhibitionTitle: String? = null,
    idleMode: Boolean = false,
    initialPhoto: (() -> AmbientPhoto?)? = null,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var session by remember(start, photos, order) { mutableStateOf(AmbientGallerySession.create(photos, start, order)) }
    // Keep just the last good frame until the requested photo has decoded.
    var displayed by remember(start, photos, order) { mutableStateOf(initialPhoto?.invoke()?.takeIf { it.choice.id == start.id }) }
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
        var chrome by remember { mutableStateOf(AmbientChromeVisibility()) }
        var interaction by remember { mutableIntStateOf(0) }
        var centerDown by remember { mutableStateOf(false) }
        val dismissKey = remember { IdleDismissKey() }
        var idleForegroundSeen by remember { mutableStateOf(false) }
        var idleStarted by remember { mutableStateOf(false) }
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
                dismissKey.clear()
            }
        }
        LaunchedEffect(foreground) {
            if (!foreground) {
                session = session.pause()
                centerDown = false
                // Ignore the initial unfocused attach. Once the idle exhibit
                // really owned the window, losing foreground ends its session.
                if (idleMode && idleForegroundSeen) onClose()
            } else {
                if (idleMode) idleForegroundSeen = true
                chrome = chrome.revealAutomatically()
                interaction++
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
        val frameReady = displayed != null
        if (idleMode) {
            LaunchedEffect(session.photos.isEmpty()) {
                if (session.photos.isEmpty()) onClose()
            }
            LaunchedEffect(foreground, frameReady) {
                if (foreground && frameReady && !idleStarted) {
                    idleStarted = true
                    session = session.togglePlay()
                }
            }
        }
        LaunchedEffect(frameReady) {
            // Reveal once when the first frame arrives (even after a slow
            // load), not on every automatically rotated photo.
            if (frameReady) {
                chrome = chrome.revealAutomatically()
                interaction++
            }
        }
        LaunchedEffect(interaction, foreground) {
            if (foreground && chrome.visible) {
                delay(AmbientChromeMillis)
                chrome = chrome.timeout()
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .testTag("ambient-surface")
                .semantics { stateDescription = if (playing) "Rotation playing" else "Rotation paused" }
                .onPreviewKeyEvent { event ->
                    if (idleMode && ordinaryIdleKey(event.nativeKeyEvent.keyCode)) {
                        val code = event.nativeKeyEvent.keyCode
                        if (event.type == KeyEventType.KeyDown) dismissKey.down(code)
                        else if (event.type == KeyEventType.KeyUp && dismissKey.up(code)) onClose()
                        return@onPreviewKeyEvent true
                    }
                    val center = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                    when {
                        center -> {
                            if (event.type == KeyEventType.KeyDown) centerDown = true
                            else if (event.type == KeyEventType.KeyUp && centerDown) {
                                centerDown = false
                                session = session.togglePlay()
                                chrome = chrome.revealFromInput()
                                interaction++
                            }
                            true
                        }
                        event.key == Key.DirectionLeft || event.key == Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyDown) {
                                session = session.step(forward = event.key == Key.DirectionRight)
                                chrome = chrome.revealFromInput()
                                interaction++
                            }
                            true
                        }
                        event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                chrome = chrome.toggle()
                                interaction++
                            }
                            true
                        }
                        else -> false
                    }
                }.focusRequester(requester).focusable(),
        ) {
            val frame = displayed
            val empty = session.photos.isEmpty()
            if (frame != null && !empty) {
                Image(frame.image, contentDescription = frame.choice.label,
                    modifier = Modifier.fillMaxSize().testTag("ambient-artwork"),
                    contentScale = if (framing == AmbientFraming.Fill) ContentScale.Crop else ContentScale.Fit)
            } else {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(LumenBackground, LumenBackgroundEnd))),
                    contentAlignment = Alignment.Center) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (empty) "No photos available" else "Opening gallery…", color = Color.White,
                            fontFamily = FontFamily.Serif, fontSize = 32.sp)
                        if (empty) {
                            Spacer(Modifier.height(8.dp))
                            Text(when {
                                exhibitionTitle != null -> "No available artwork in this exhibition. Edit its selection or reinstall the missing photos."
                                category == AmbientCategory.All -> "Install a local wallpaper pack to display your photographs and art."
                                else -> "No local photos in ${category.label}. Choose another collection or install a pack."
                            },
                                color = Muted, fontSize = 16.sp)
                            Spacer(Modifier.height(10.dp))
                            Text(exitLabel, color = Color.White, fontSize = 16.sp)
                        }
                    }
                }
            }
            if (chrome.visible && frame != null && !empty) {
                val compact = maxWidth < 880.dp || maxHeight < 500.dp
                val photoCount = session.photos.size
                val frameIndex = session.photos.indexOf(frame.choice) + 1
                AmbientExhibitChrome(
                    frame = frame, collectionLabel = exhibitionTitle ?: category.label, caption = caption, framing = framing,
                    progress = if (photoCount == 1) "1 photo"
                        else if (order == AmbientOrder.Ordered) "$frameIndex / $photoCount" else "$photoCount photos",
                    status = if (playing) "Playing" else "Paused",
                    order = order, canRotate = photoCount > 1, switching = frame.choice != desired,
                    compact = compact, idleMode = idleMode, modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/** A small museum label and a separate remote legend, both temporary.
 * A plain matte is readable against white art as well as dark photography.
 * Nothing is blurred, continuously animated, or baked into the image. */
@Composable
private fun AmbientExhibitChrome(
    frame: AmbientPhoto,
    collectionLabel: String,
    caption: AmbientCaption,
    framing: AmbientFraming,
    progress: String,
    status: String,
    order: AmbientOrder,
    canRotate: Boolean,
    switching: Boolean,
    compact: Boolean,
    idleMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val paper = Color(0xFFF5F0E6)
    val gold = Color(0xFFE8D3A5)
    val matte = Color(0xE6141412)
    val margin = if (compact) 20.dp else 38.dp
    val gap = if (compact) 12.dp else 24.dp
    Row(modifier.fillMaxWidth().padding(horizontal = margin, vertical = margin)
        .testTag("ambient-chrome"), verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(gap)) {
        if (caption == AmbientCaption.Discreet) {
            Column(Modifier.weight(1f).testTag("ambient-caption").background(matte)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(gold))
                Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 20.dp,
                    vertical = if (compact) 9.dp else 14.dp)) {
                    Text(collectionLabel, color = gold, fontSize = if (compact) 11.sp else 13.sp,
                        lineHeight = if (compact) 13.sp else 16.sp, letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Text(frame.choice.label, Modifier.testTag("ambient-title"), color = paper,
                        fontFamily = FontFamily.Serif, fontSize = if (compact) 24.sp else 36.sp,
                        lineHeight = if (compact) 27.sp else 40.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    (frame.credit ?: frame.choice.artist)?.let { credit ->
                        Spacer(Modifier.height(3.dp))
                        Text(credit, color = paper.copy(alpha = .84f), fontSize = if (compact) 12.sp else 15.sp,
                            lineHeight = if (compact) 15.sp else 18.sp, maxLines = 4,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else Spacer(Modifier.weight(1f))
        Column(Modifier.width(if (compact) 204.dp else 250.dp)
            .testTag("ambient-controls").background(matte)
            .padding(horizontal = if (compact) 11.dp else 16.dp, vertical = if (compact) 9.dp else 13.dp)) {
            Text(if (switching) "Opening next photo…" else if (canRotate) "$status  ·  ${order.label}"
                    else "Single photo",
                color = paper, fontSize = if (compact) 14.sp else 16.sp,
                fontWeight = FontWeight.Medium, lineHeight = if (compact) 17.sp else 20.sp, maxLines = 1)
            Text(if (framing == AmbientFraming.Fill) "$progress  ·  Fill (crop)" else progress,
                color = gold, fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 15.sp else 17.sp,
                maxLines = 1)
            Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
            if (idleMode) {
                Text("Press a navigation key to return", color = paper.copy(alpha = .82f),
                    fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 15.sp else 17.sp,
                    maxLines = 2)
            } else {
                if (canRotate) {
                    Text("←  →  Browse    OK  Play / pause", color = paper.copy(alpha = .82f),
                        fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 15.sp else 17.sp,
                        maxLines = 1)
                }
                Text("↑  ↓  Hide    Back  Exit", color = paper.copy(alpha = .82f),
                    fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 15.sp else 17.sp,
                    maxLines = 1)
            }
        }
    }
}

/** Deliberately exclude system keys: Home, TV input, power, volume, media and
 * vendor shortcuts keep their normal OS behavior. This is dialog-local only. */
private fun ordinaryIdleKey(code: Int): Boolean =
    code in android.view.KeyEvent.KEYCODE_DPAD_UP..android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
        code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 ||
        code == android.view.KeyEvent.KEYCODE_ENTER ||
        code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
        code == android.view.KeyEvent.KEYCODE_BACK ||
        code == android.view.KeyEvent.KEYCODE_ESCAPE ||
        code == android.view.KeyEvent.KEYCODE_MENU
