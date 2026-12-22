@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.data.WallpaperFiles
import app.lumen.tv.domain.WallpaperChoice
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Decode only small previews (even when a thumbnail is absent). The
// byte-accounted cache is bounded at 2 MiB and all file/cache work is on IO.
private object WallpaperThumbnails {
    private val cache = object : LruCache<String, ImageBitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun get(context: Context, choice: WallpaperChoice): ImageBitmap? {
        return WallpaperFiles.source(context, choice, thumbnail = true)?.let { getFile(it) }
            ?: WallpaperFiles.source(context, choice)?.let { getFile(it) }
    }

    private fun getFile(file: File): ImageBitmap? {
        // Replacing an existing local pack while the app is alive must not
        // leave old thumbnails in the cache.
        val key = "${file.path}:${file.lastModified()}:${file.length()}"
        cache.get(key)?.let { return it }
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val width = info.size.width
                val height = info.size.height
                val scale = minOf(1.0, 320.0 / width, 180.0 / height)
                decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM)
            }.asImageBitmap()
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
        bitmap?.let { cache.put(key, it) }
        return bitmap
    }
}

@Composable
internal fun WallpaperPreview(choice: WallpaperChoice, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    var image by remember(choice) { mutableStateOf<ImageBitmap?>(null) }
    var loaded by remember(choice) { mutableStateOf(false) }
    LaunchedEffect(context, choice) {
        image = withContext(Dispatchers.IO) { WallpaperThumbnails.get(context, choice) }
        loaded = true
    }
    val preview = image
    if (preview != null) {
        Image(preview, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(
            modifier.background(Brush.verticalGradient(listOf(LumenBackground, LumenBackgroundEnd))),
            contentAlignment = Alignment.Center,
        ) {
            if (loaded && choice != WallpaperChoice.Gradient) {
                Text("Image unavailable", color = Muted, fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun WallpaperPicker(
    current: WallpaperChoice,
    onSelect: (WallpaperChoice) -> Unit,
    onClose: () -> Unit,
    active: WallpaperChoice = current,
) {
    val context = LocalContext.current.applicationContext
    var installed by remember(context) { mutableStateOf<List<WallpaperChoice>?>(null) }
    LaunchedEffect(context) {
        installed = withContext(Dispatchers.IO) { WallpaperFiles.available(context) }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val choices = installed
        if (choices == null) {
            val shape = RoundedCornerShape(20.dp)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading wallpapers…", Modifier.glassPanel(shape).padding(24.dp),
                    color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            return@Dialog
        }
        // A missing local file does not overwrite the persisted selection.
        val effectiveActive = active.takeIf { it in choices } ?: WallpaperChoice.Gradient
        // If opening immediately while the saved photograph is still being
        // decoded, focus that available anchor instead of jumping to Gradient.
        // The Current badge nevertheless describes the actual visible image.
        val focusChoice = current.takeIf {
            effectiveActive == WallpaperChoice.Gradient && it in choices
        } ?: effectiveActive
        val currentIndex = choices.indexOf(focusChoice)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val panelWidth = (maxWidth * .9f).coerceAtMost(880.dp)
            val columns = if (panelWidth >= 600.dp) 3 else 2
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = currentIndex / columns * columns)
            val requesters = remember(choices) { List(choices.size) { FocusRequester() } }
            var focusedIndex by remember { mutableIntStateOf(currentIndex) }
            var pendingIndex by remember { mutableStateOf<Int?>(currentIndex) }
            var actualIndex by remember { mutableStateOf<Int?>(null) }
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            val shape = RoundedCornerShape(20.dp)

            Column(
                Modifier.width(panelWidth).heightIn(max = (maxHeight * .88f).coerceAtMost(470.dp))
                    .glassPanel(shape)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .onPreviewKeyEvent { event ->
                        // Explicit grid-index routing keeps the final, partial
                        // row reachable, even when focus must scroll a lazy row in.
                        val direction = when (event.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            Key.DirectionUp -> -columns
                            Key.DirectionDown -> columns
                            else -> 0
                        }
                        if (direction == 0) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            val origin = pendingIndex ?: focusedIndex
                            val target = when (event.key) {
                                Key.DirectionLeft -> (origin - 1).takeIf { origin % columns > 0 }
                                Key.DirectionRight -> (origin + 1).takeIf {
                                    origin % columns < columns - 1 && it < choices.size
                                }
                                Key.DirectionUp -> (origin - columns).takeIf { it >= 0 }
                                Key.DirectionDown -> (origin + columns).coerceAtMost(choices.lastIndex)
                                    .takeIf { choices.lastIndex / columns > origin / columns }
                                else -> null
                            }
                            if (target != null) {
                                pendingIndex = target
                                // Avoid a layout wait for already-attached cells.
                                if (grid.layoutInfo.visibleItemsInfo.any { it.index == target }) {
                                    try {
                                        requesters[target].requestFocus()
                                    } catch (_: IllegalStateException) {
                                        // Effect below retries once the focus node attaches.
                                    }
                                }
                            }
                        }
                        true
                    },
            ) {
                Text("Wallpaper library", color = Color.White, style = MaterialTheme.typography.headlineLarge,
                    fontSize = 28.sp, lineHeight = 34.sp)
                if (choices.size == 1) {
                    Text("No local wallpaper pack installed.", color = Muted, fontSize = 15.sp)
                } else if (current !in choices) {
                    Text("Saved wallpaper is unavailable.", color = Muted, fontSize = 15.sp)
                } else if (current != effectiveActive) {
                    Text("Showing ${effectiveActive.label} · Saved: ${current.label}", color = Muted, fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns), state = grid,
                    modifier = Modifier.fillMaxWidth().focusGroup(),
                    contentPadding = PaddingValues(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(choices, key = { _, choice -> choice.id }) { index, choice ->
                        val selected = effectiveActive == choice
                        val saved = current == choice && !selected
                        Column {
                            FocusTile(
                                choice.label,
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusRequester(requesters[index])
                                    .then(if (selected || saved) Modifier.semantics {
                                        stateDescription = when {
                                            saved -> "Saved wallpaper"
                                            active != effectiveActive -> "Fallback wallpaper"
                                            else -> "Current wallpaper"
                                        }
                                    } else Modifier),
                                onClick = {
                                    if (pendingIndex == null || actualIndex == pendingIndex) onSelect(choice)
                                },
                                onFocus = {
                                    actualIndex = index
                                    focusedIndex = index
                                    if (pendingIndex == index) pendingIndex = null
                                },
                            ) {
                                WallpaperPreview(choice, Modifier.fillMaxSize())
                                if (selected || saved) {
                                    Text(when {
                                        saved -> "Saved"
                                        active != effectiveActive -> "Fallback"
                                        else -> "Current"
                                    }, Modifier.align(Alignment.TopEnd).padding(8.dp)
                                        .background(Color(0xE6181C23), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = Color(0xFFF0D7AB), fontSize = 12.sp)
                                }
                            }
                            Text(choice.label, Modifier.padding(start = 2.dp, top = 5.dp),
                                color = if (selected) Color(0xFFF0D7AB) else Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            choice.artist?.let { artist ->
                                Text(artist, Modifier.padding(start = 2.dp), color = Muted,
                                    fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            LaunchedEffect(pendingIndex, windowFocused, columns) {
                val target = pendingIndex ?: return@LaunchedEffect
                if (!windowFocused) return@LaunchedEffect
                if (grid.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                    grid.scrollToItem(target / columns * columns)
                }
                repeat(4) {
                    withFrameNanos { }
                    if (pendingIndex != target) return@LaunchedEffect
                    try {
                        requesters[target].requestFocus()
                    } catch (_: IllegalStateException) {
                        // Dialog and lazy item attachment can happen on different frames.
                    }
                    if (actualIndex == target) {
                        pendingIndex = null
                        return@LaunchedEffect
                    }
                }
            }
        }
    }
}
