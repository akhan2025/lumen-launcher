@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

internal data class PanelOption(
    val key: String,
    val label: String,
    val selected: Boolean = false,
    val secondaryLabel: String? = null,
    val select: () -> Unit,
) {
    // Keep existing positional callback references as well as trailing lambdas.
    constructor(key: String, label: String, select: () -> Unit) :
        this(key, label, false, null, select)
}

@Composable
internal fun ModalPanel(
    title: String,
    detail: String?,
    options: List<PanelOption>,
    close: () -> Unit,
    detailMaxLines: Int? = null,
    initialFocusKey: String? = null,
    onFocusChanged: (String) -> Unit = {},
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The dialog's window already excludes system insets. Bound the
            // options list to the available TV viewport, and let short menus
            // shrink rather than reserve a screenful of unused space.
            val compact = maxWidth < 720.dp || maxHeight < 420.dp
            val panelWidth = (maxWidth * .88f).coerceAtMost(480.dp)
            val panelHeight = (maxHeight * .88f).coerceAtMost(460.dp)
            val shape = RoundedCornerShape(20.dp)

            key(title) {
                val visibleOptions = options.ifEmpty { listOf(PanelOption("close", "Close", close)) }
                val keys = visibleOptions.map { it.key }
                val selectedIndex = visibleOptions.indexOfFirst { it.selected }
                val requesters = visibleOptions.map { option -> key(option.key) { remember { FocusRequester() } } }
                val initialIndex = panelFocusIndex(keys, selectedIndex, initialFocusKey)
                val list = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex.coerceAtLeast(0))
                var observedKey by remember { mutableStateOf<String?>(null) }
                var rememberedKey by remember { mutableStateOf(initialFocusKey?.takeIf { it in keys }) }
                val currentFocusChanged by rememberUpdatedState(onFocusChanged)
                fun rememberFocus(key: String) {
                    rememberedKey = key
                    currentFocusChanged(key)
                }
                var initialFocusComplete by remember { mutableStateOf(false) }
                var navigationEpoch by remember { mutableIntStateOf(0) }
                val windowFocused = LocalWindowInfo.current.isWindowFocused

                Column(
                    Modifier.width(panelWidth).heightIn(max = panelHeight)
                        .glassPanel(shape)
                        .padding(horizontal = if (compact) 18.dp else 24.dp, vertical = if (compact) 14.dp else 20.dp)
                        .onPreviewKeyEvent { event ->
                            // Once the viewer supplies an input, native focus
                            // navigation owns the list. An initial autofocus
                            // retry must not jump back to the selected value.
                            if (event.type == KeyEventType.KeyDown) {
                                when (event.key) {
                                    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                        navigationEpoch++
                                        initialFocusComplete = true
                                        observedKey?.let(::rememberFocus)
                                    }
                                }
                            }
                            false
                        },
                ) {
                    Text(title, color = Color.White,
                        style = MaterialTheme.typography.headlineLarge,
                        fontSize = if (compact) 24.sp else 28.sp,
                        lineHeight = if (compact) 28.sp else 34.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!detail.isNullOrBlank()) {
                        Text(detail, Modifier.padding(top = 6.dp), color = Muted,
                            style = MaterialTheme.typography.titleMedium, fontSize = 15.sp,
                            lineHeight = 20.sp, maxLines = detailMaxLines ?: if (compact) 2 else 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        state = list,
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusGroup(),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        items(visibleOptions.size, key = { index -> visibleOptions[index].key }) { index ->
                            val option = visibleOptions[index]
                            val secondary = option.secondaryLabel?.takeIf { it.isNotBlank() }
                            val choiceSemantics = if (selectedIndex >= 0) {
                                Modifier.semantics { selected = option.selected }
                            } else Modifier
                            val optionHeight = if (secondary != null) {
                                if (compact) 62.dp else 72.dp
                            } else if (compact) 46.dp else 50.dp
                            FocusTile(
                                option.label,
                                Modifier.fillMaxWidth().height(optionHeight)
                                    .focusRequester(requesters[index])
                                    .onFocusChanged { if (!it.isFocused && observedKey == option.key) observedKey = null }
                                    .then(choiceSemantics),
                                onClick = {
                                    rememberFocus(option.key)
                                    initialFocusComplete = true
                                    option.select()
                                },
                                onFocus = {
                                    observedKey = option.key
                                    val target = panelFocusIndex(keys, selectedIndex, rememberedKey)
                                    if (initialFocusComplete || keys.getOrNull(target) == option.key) {
                                        rememberFocus(option.key)
                                        initialFocusComplete = true
                                    }
                                },
                                radius = 10.dp,
                                accent = Color(0xFFF0D7AB),
                                containerColor = if (option.selected) Color(0xE32E3A4A) else Color(0xB8182330),
                                idleBorderAlpha = if (option.selected) .35f else .12f,
                            ) {
                                Row(Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(option.label, color = if (option.selected) Color(0xFFF0D7AB) else Color.White,
                                            style = MaterialTheme.typography.titleMedium, fontSize = 16.sp,
                                            lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (secondary != null) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(secondary, color = Muted, style = MaterialTheme.typography.bodyMedium,
                                                fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2,
                                                overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (option.selected) {
                                        Spacer(Modifier.width(10.dp))
                                        Text("✓", Modifier.clearAndSetSemantics {}, color = Color(0xFFF0D7AB),
                                            fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Lazy nodes and dialog windows attach on different frames.
                // Bootstrap selected/first focus, then recover only after an
                // option list change or window re-entry. A stable focused key
                // is not moved just because a label or selection refreshes.
                LaunchedEffect(keys, selectedIndex, windowFocused) {
                    if (!windowFocused) return@LaunchedEffect
                    val index = panelFocusIndex(keys, selectedIndex, rememberedKey)
                    val targetKey = keys.getOrNull(index) ?: return@LaunchedEffect
                    if (initialFocusComplete && observedKey == targetKey) return@LaunchedEffect
                    val epoch = navigationEpoch
                    if (list.layoutInfo.visibleItemsInfo.none { it.key == targetKey }) list.scrollToItem(index)
                    repeat(5) {
                        withFrameNanos { }
                        // Native focus wins if the viewer has already moved to
                        // a different valid tile while recovery is pending.
                        if (navigationEpoch != epoch) return@LaunchedEffect
                        if (initialFocusComplete && observedKey == targetKey) return@LaunchedEffect
                        try {
                            requesters[index].requestFocus()
                        } catch (_: IllegalStateException) {
                            // Item has not attached to this dialog frame yet.
                        }
                        if (observedKey == targetKey) {
                            rememberFocus(targetKey)
                            initialFocusComplete = true
                            return@LaunchedEffect
                        }
                    }
                }
            }
        }
    }
}
