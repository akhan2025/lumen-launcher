@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.domain.AppCollection
import app.lumen.tv.domain.MaxCollectionName
import app.lumen.tv.domain.collectionNameError

/**
 * Remote-only text entry: letter-case switch, digits, spaces and punctuation.
 * No external keyboard/IME is required, and names never leave local storage.
 */
@Composable
internal fun CollectionNamePanel(
    initialName: String,
    collections: List<AppCollection>,
    existingId: String?,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    RemoteNamePanel(
        initialName = initialName,
        title = if (existingId == null) "New collection" else "Rename collection",
        maxLength = MaxCollectionName,
        previewTag = "collection-name-preview",
        validateName = { collectionNameError(it, collections, existingId) },
        onSave = onSave,
        onClose = onClose,
    )
}

/** Shared, TV-friendly text-entry surface. Domain-specific validation remains
 * with the caller; the keyboard invokes the latest validator at Save. */
@Composable
internal fun RemoteNamePanel(
    initialName: String,
    title: String,
    maxLength: Int,
    previewTag: String,
    validateName: (String) -> String?,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var value by remember(initialName) { mutableStateOf(initialName) }
    var upper by remember { mutableStateOf(initialName.isEmpty()) }
    var attemptedSave by remember { mutableStateOf(false) }
    val error = validateName(value)
    val currentValidateName by rememberUpdatedState(validateName)
    val currentOnSave by rememberUpdatedState(onSave)
    fun append(character: String) {
        if (value.length + character.length <= maxLength) value += character
    }
    fun submit() {
        attemptedSave = true
        // The remote key may outlive the composition that first supplied
        // its click lambda. Validate the current buffer against the latest
        // domain data at activation (not the previously composed error).
        val name = value.trim()
        if (currentValidateName(name) == null) {
            currentOnSave(name)
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val compact = maxHeight < 470.dp
            val gap = if (compact) 4.dp else 7.dp
            val height = if (compact) 31.dp else 42.dp
            val width = (maxWidth * .92f).coerceAtMost(660.dp)
            val firstKey = remember { FocusRequester() }
            var initialized by remember { mutableStateOf(false) }
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            val letters = if (upper) "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789" else "abcdefghijklmnopqrstuvwxyz0123456789"
            Column(
                Modifier.width(width).glassPanel(RoundedCornerShape(20.dp))
                    .padding(horizontal = if (compact) 13.dp else 22.dp, vertical = if (compact) 10.dp else 17.dp)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) initialized = true
                        false
                    },
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                Text(title,
                    color = Color.White, style = MaterialTheme.typography.headlineLarge,
                    fontSize = if (compact) 21.sp else 27.sp, maxLines = 1)
                Row(Modifier.fillMaxWidth().height(if (compact) 35.dp else 46.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(value.ifBlank { "Type a name" }, Modifier.weight(1f).testTag(previewTag),
                        color = if (value.isBlank()) Muted else Color.White, fontSize = 21.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${value.length}/$maxLength", color = Muted, fontSize = 12.sp)
                }
                // Reserve the status line so validation cannot move the keyboard or focus.
                Text(if (attemptedSave && error != null) error else "Choose characters with the remote, then Save.",
                    color = if (attemptedSave && error != null) Color(0xFFF0D7AB) else Muted,
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                letters.chunked(9).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEachIndexed { columnIndex, character ->
                            key(rowIndex, columnIndex) {
                                val first = rowIndex == 0 && columnIndex == 0
                                NameKey(character.toString(), character.toString(), Modifier.weight(1f).height(height)
                                    .then(if (first) Modifier.focusRequester(firstKey) else Modifier),
                                    onFocus = { if (first) initialized = true },
                                    onClick = { append(character.toString()) })
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    NameKey("Change letter case", "Aa", Modifier.weight(1f).height(height), onClick = { upper = !upper })
                    NameKey("Space", "Space", Modifier.weight(1.6f).height(height), onClick = { append(" ") })
                    NameKey("Hyphen", "-", Modifier.weight(1f).height(height), onClick = { append("-") })
                    NameKey("Apostrophe", "'", Modifier.weight(1f).height(height), onClick = { append("'") })
                    NameKey("Backspace", "⌫", Modifier.weight(1f).height(height), onClick = { value = value.dropLast(1) })
                    NameKey("Save", "Save", Modifier.weight(1.2f).height(height), onClick = { submit() }, primary = true)
                    NameKey("Cancel", "Cancel", Modifier.weight(1.3f).height(height), onClick = onClose)
                }
            }
            LaunchedEffect(windowFocused) {
                if (!windowFocused || initialized) return@LaunchedEffect
                repeat(5) {
                    withFrameNanos { }
                    if (initialized) return@LaunchedEffect
                    try { firstKey.requestFocus() } catch (_: IllegalStateException) { }
                }
            }
        }
    }
}

@Composable
private fun NameKey(
    description: String,
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onFocus: () -> Unit = {},
    primary: Boolean = false,
) {
    val currentClick by rememberUpdatedState(onClick)
    // Keep the TV surface's handler stable while the action itself follows
    // the current key label/case and save validation across recompositions.
    val activate = remember { { currentClick() } }
    FocusTile(description, modifier, activate, onFocus, radius = 7.dp,
        containerColor = if (primary) Color(0xE32E3A4A) else TileBase) {
        Text(label, Modifier.align(Alignment.Center), color = Color.White,
            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
