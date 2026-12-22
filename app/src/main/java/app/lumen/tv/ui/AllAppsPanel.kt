@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
            val targetIndex = remember(ordered, initialAppId) {
                ordered.indexOfFirst { it.id == initialAppId }.coerceAtLeast(0)
            }
            val targetId = ordered.getOrNull(targetIndex)?.id
            val requester = remember(targetId, initialHeaderFocus) { FocusRequester() }
            val focusHeader = initialHeaderFocus && onHeaderAction != null && headerActionLabel != null
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = targetIndex / columns * columns)
            var currentAppId by remember { mutableStateOf<String?>(null) }
            var initialFocusComplete by remember(targetId, initialHeaderFocus) { mutableStateOf(false) }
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
                            .then(if (focusHeader) Modifier.focusRequester(requester) else Modifier),
                            onClick = onHeaderAction,
                            onFocus = { if (focusHeader) initialFocusComplete = true }, radius = 9.dp) {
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
                    FocusTile("Close", Modifier.width(128.dp).height(44.dp).then(if (!focusHeader) Modifier.focusRequester(requester) else Modifier),
                        onClick = onClose, onFocus = { if (!focusHeader) initialFocusComplete = true }, radius = 9.dp) {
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
                        items(ordered, key = { it.id }) { app ->
                            var artwork by remember(app, actions) { mutableStateOf<Artwork?>(null) }
                            LaunchedEffect(app, actions) { artwork = actions.appArtwork(app) }
                            val favorite = app.id in favoriteIds
                            val tileModifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .then(if (!focusHeader && app.id == targetId) Modifier.focusRequester(requester) else Modifier)
                                .then(if (favorite) Modifier.semantics { stateDescription = "Favorite" } else Modifier)
                            Column {
                                FocusTile(app.label, tileModifier,
                                    onClick = { onLaunch(app) }, onLongClick = { onAppMenu(app) },
                                    onFocus = { currentAppId = app.id },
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

            LaunchedEffect(targetId, windowFocused, focusHeader) {
                if (!windowFocused || initialFocusComplete) return@LaunchedEffect
                if (!focusHeader && targetId != null && grid.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                    grid.scrollToItem(targetIndex)
                }
                // Lazy item nodes and the dialog window can attach on different
                // frames. Retry briefly without interfering with D-pad movement.
                repeat(4) {
                    withFrameNanos { }
                    if (initialFocusComplete) return@LaunchedEffect
                    try {
                        requester.requestFocus()
                    } catch (_: IllegalStateException) {
                        // Target node has not attached yet.
                    }
                    if (!focusHeader && targetId != null && currentAppId == targetId) {
                        initialFocusComplete = true
                        return@LaunchedEffect
                    }
                }
            }
        }
    }
}
