@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.AppTile
import java.util.Locale

private sealed interface GridFocus {
    data class App(val id: String) : GridFocus
    object Header : GridFocus
    object Close : GridFocus
}

/**
 * The app catalogue is deliberately independent of the Home rail: choosing a
 * favorite never makes another installed app unreachable. Only the currently
 * visible grid cells request their app artwork.
 */
@Composable
internal fun AllAppsPanel(
    apps: List<AppTile>,
    actions: HomeActions,
    favoriteIds: Set<String>,
    onAppMenu: (AppTile) -> Unit,
    onLaunch: (AppTile) -> Unit,
    onClose: () -> Unit,
    initialAppId: String? = null,
    title: String = "All apps",
    preserveOrder: Boolean = false,
    headerActionLabel: String? = null,
    onHeaderAction: (() -> Unit)? = null,
    initialHeaderFocus: Boolean = false,
    emptyMessage: String = "No apps are visible. Restore hidden apps in Settings.",
) {
    val ordered = remember(apps, preserveOrder) {
        if (preserveOrder) apps else apps.sortedWith(compareBy<AppTile> { it.label.lowercase(Locale.ROOT) }.thenBy { it.id })
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val panelWidth = (maxWidth * .88f).coerceAtMost(1020.dp)
            val columns = if (panelWidth >= 900.dp) 5 else 4
            val initialIndex = ordered.indexOfFirst { it.id == initialAppId }.coerceAtLeast(0)
            val hasHeader = onHeaderAction != null && headerActionLabel != null
            val initialTarget = if (initialHeaderFocus && hasHeader) GridFocus.Header
                else ordered.getOrNull(initialIndex)?.let { GridFocus.App(it.id) } ?: GridFocus.Close
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex / columns * columns)
            // Lazy cells keep their own requester for their keyed lifetime. A
            // catalogue refresh can remove another cell without rebuilding the
            // focus modifier on the currently focused app.
            val cellRequesters = remember { mutableMapOf<String, FocusRequester>() }
            val headerRequester = remember { FocusRequester() }
            val closeRequester = remember { FocusRequester() }
            var lastFocus by remember { mutableStateOf<GridFocus?>(null) }
            var lastAppIndex by remember { mutableIntStateOf(initialIndex) }
            var initialFocusComplete by remember { mutableStateOf(false) }
            val ids = remember(ordered) { ordered.map { it.id } }
            fun valid(focus: GridFocus?) = when (focus) {
                is GridFocus.App -> focus.id in ids
                GridFocus.Header -> hasHeader
                GridFocus.Close -> ordered.isEmpty()
                null -> false
            }
            val fallback = ordered.getOrNull(lastAppIndex.coerceIn(0, ordered.lastIndex.coerceAtLeast(0)))
                ?.let { GridFocus.App(it.id) } ?: if (hasHeader) GridFocus.Header else GridFocus.Close
            val recovery = if (!initialFocusComplete) initialTarget
                else if (!valid(lastFocus)) fallback else null
            fun recordFocus(focus: GridFocus, index: Int? = null) {
                lastFocus = focus
                if (index != null) lastAppIndex = index
                if (focus == recovery) initialFocusComplete = true
            }
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            val shape = RoundedCornerShape(20.dp)

            Column(
                Modifier.width(panelWidth).heightIn(max = 450.dp)
                    .glassPanel(shape)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .onPreviewKeyEvent { event ->
                        // Never steal focus back after the viewer's first real key press.
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> initialFocusComplete = true
                            }
                        }
                        false
                    },
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, modifier = Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.headlineLarge,
                        fontSize = 28.sp, lineHeight = 34.sp, maxLines = 1,
                    )
                    if (onHeaderAction != null && headerActionLabel != null) {
                        Spacer(Modifier.width(12.dp))
                        FocusTile(headerActionLabel, Modifier.width(132.dp).height(42.dp)
                            .focusRequester(headerRequester),
                            onClick = onHeaderAction,
                            onFocus = { recordFocus(GridFocus.Header) }, radius = 9.dp) {
                            Text(headerActionLabel, Modifier.align(Alignment.Center), color = Color.White, fontSize = 15.sp)
                        }
                    } else if (ordered.isNotEmpty()) {
                        Text("Hold OK for app options", color = Muted,
                            style = MaterialTheme.typography.titleMedium, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (ordered.isEmpty()) {
                    Text(emptyMessage, color = Muted,
                        style = MaterialTheme.typography.titleMedium, fontSize = 16.sp)
                    Spacer(Modifier.height(12.dp))
                    FocusTile("Close", Modifier.width(128.dp).height(44.dp).focusRequester(closeRequester),
                        onClick = onClose, onFocus = { recordFocus(GridFocus.Close) }, radius = 9.dp) {
                        Text("Close", Modifier.align(Alignment.Center), color = Color.White, fontSize = 16.sp)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns), state = grid,
                        modifier = Modifier.fillMaxWidth().focusGroup(),
                        contentPadding = PaddingValues(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(ordered, key = { _, app -> app.id }) { index, app ->
                            val cellRequester = remember { FocusRequester() }
                            DisposableEffect(app.id, cellRequester) {
                                cellRequesters[app.id] = cellRequester
                                onDispose {
                                    if (cellRequesters[app.id] === cellRequester) cellRequesters.remove(app.id)
                                }
                            }
                            var artwork by remember(app, actions) { mutableStateOf<Artwork?>(null) }
                            LaunchedEffect(app, actions) { artwork = actions.appArtwork(app) }
                            val favorite = app.id in favoriteIds
                            val tileModifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .focusRequester(cellRequester)
                                .then(if (favorite) Modifier.semantics { stateDescription = "Favorite" } else Modifier)
                            Column {
                                FocusTile(app.label, tileModifier,
                                    onClick = { onLaunch(app) }, onLongClick = { onAppMenu(app) },
                                    onFocus = { recordFocus(GridFocus.App(app.id), index) },
                                    accent = artwork?.focusAccentArgb?.let { Color(it) }) {
                                    AppTileArt(artwork, app.label, showLabel = false)
                                    if (favorite) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(21.dp)
                                                .background(Color(0xE61C2027), RoundedCornerShape(5.dp))
                                                .clearAndSetSemantics { },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("★", color = Color(0xFFF0D7AB), fontSize = 13.sp)
                                        }
                                    }
                                }
                                TileCaption(app.label)
                            }
                        }
                    }
                }
            }

            LaunchedEffect(recovery, windowFocused, ids) {
                if (!windowFocused || recovery == null) return@LaunchedEffect
                if (recovery is GridFocus.App) {
                    val index = ids.indexOf(recovery.id)
                    if (index < 0) return@LaunchedEffect
                    if (grid.layoutInfo.visibleItemsInfo.none { it.key == recovery.id }) grid.scrollToItem(index)
                }
                // The request is only for the initial target or a removed
                // focused cell. If native focus already found a valid survivor,
                // leave it alone, even when the initial app/list changed.
                repeat(5) {
                    withFrameNanos { }
                    if (initialFocusComplete && valid(lastFocus)) return@LaunchedEffect
                    val requester = when (recovery) {
                        is GridFocus.App -> cellRequesters[recovery.id]
                        GridFocus.Header -> headerRequester
                        GridFocus.Close -> closeRequester
                    } ?: return@repeat
                    try {
                        requester.requestFocus()
                    } catch (_: IllegalStateException) {
                        // Lazy item or dialog window has not attached yet.
                    }
                    if (lastFocus == recovery) {
                        initialFocusComplete = true
                        return@LaunchedEffect
                    }
                }
            }
        }
    }
}
