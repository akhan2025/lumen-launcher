@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import app.lumen.tv.domain.*

private val ExhibitionMatte = Color(0xFF141412)
private val ExhibitionTile = Color(0xFF1D1D19)
private val ExhibitionGold = Color(0xFFE8D3A5)
private val ExhibitionPaper = Color(0xFFF5F0E6)

private data class CollectionCard(
    val category: AmbientCategory,
    val photos: List<AmbientEntry>,
) {
    val key = "category:" + category.id
    val count = when (photos.size) {
        1 -> "1 installed photo"
        else -> "${photos.size} installed photos"
    }
}

/** A photography-first exhibition index. The featured All collection and
 * four category previews never reflow as focus moves; no live backdrop or
 * full-resolution decode runs here. */
@Composable
internal fun AmbientLibraryPanel(
    pack: List<AmbientEntry>,
    representatives: Map<AmbientCategory, AmbientEntry?>,
    previews: Map<AmbientEntry, ImageBitmap>,
    current: AmbientCategory,
    preferences: AmbientPreferences,
    initialFocusKey: String?,
    onFocusChanged: (String) -> Unit,
    openCollection: (AmbientCategory) -> Unit,
    openOrder: () -> Unit,
    openInterval: () -> Unit,
    openFraming: () -> Unit,
    openCaption: () -> Unit,
    close: () -> Unit,
    openExhibitions: (() -> Unit)? = null,
    openSchedule: (() -> Unit)? = null,
) {
    val cards = remember(pack) {
        AmbientCategory.values().associateWith { CollectionCard(it, ambientPhotos(pack, it)) }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false,
    )) {
        val all = cards.getValue(AmbientCategory.All).key
        val landscapes = cards.getValue(AmbientCategory.Landscapes).key
        val wildlife = cards.getValue(AmbientCategory.Wildlife).key
        val cities = cards.getValue(AmbientCategory.Cities).key
        val fineArt = cards.getValue(AmbientCategory.FineArt).key
        val controlKeys = listOf("playback", "duration", "framing", "caption", "back")
        val exhibitionsKey = "personal-exhibitions".takeIf { openExhibitions != null }
        val scheduleKey = "schedule".takeIf { openSchedule != null }
        val headerKey = exhibitionsKey ?: scheduleKey
        val keys = listOf(all, landscapes, wildlife, cities, fineArt) + controlKeys + listOfNotNull(exhibitionsKey, scheduleKey)
        val requesters = remember(keys) { keys.associateWith { FocusRequester() } }
        // Geometry and navigation are explicitly paired. Left/Right never
        // scroll the screen, and vertical motion has a deterministic target.
        // Controls are separate from the artwork: Down enters that rail; Up
        // returns to its nearest collection.
        val nav = remember(keys) {
            val result = mutableMapOf<String, List<String?>>()
            // Direction order: [left, right, up, down].
            result[all] = listOf(null, landscapes, headerKey, "playback")
            result[landscapes] = listOf(all, wildlife, headerKey, cities)
            result[wildlife] = listOf(landscapes, null, headerKey, fineArt)
            if (exhibitionsKey != null) result[exhibitionsKey] = listOf(null, scheduleKey, null, wildlife)
            if (scheduleKey != null) result[scheduleKey] = listOf(exhibitionsKey, null, null, wildlife)
            result[cities] = listOf(all, fineArt, landscapes, "framing")
            result[fineArt] = listOf(cities, null, wildlife, "caption")
            val above = listOf(all, all, cities, fineArt, fineArt)
            controlKeys.forEachIndexed { index, key ->
                result[key] = listOf(controlKeys.getOrNull(index - 1),
                    controlKeys.getOrNull(index + 1), above[index], null)
            }
            result.toMap()
        }
        var rememberedKey by remember { mutableStateOf(
            initialFocusKey?.takeIf { it in keys } ?: cards.getValue(current).key
        ) }
        var observedKey by remember { mutableStateOf<String?>(null) }
        var focusSettled by remember { mutableStateOf(false) }
        var navigationEpoch by remember { mutableIntStateOf(0) }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        fun target(key: String): Modifier {
            val directions = nav.getValue(key)
            fun at(index: Int) = directions[index]?.let(requesters::get) ?: FocusRequester.Cancel
            return Modifier.focusRequester(requesters.getValue(key)).focusProperties {
                left = at(0)
                right = at(1)
                up = at(2)
                down = at(3)
            }
        }
        fun focused(key: String) {
            observedKey = key
            if (focusSettled || key == rememberedKey) {
                rememberedKey = key
                focusSettled = true
                onFocusChanged(key)
            }
        }

        LaunchedEffect(windowFocused) {
            if (windowFocused) {
                val wanted = rememberedKey
                val epoch = navigationEpoch
                // The window gains focus after its Compose nodes attach.
                // Restore the remembered tile, unless the user has already
                // given actual input while initial focus was pending.
                repeat(5) {
                    withFrameNanos { }
                    if (epoch != navigationEpoch || observedKey == wanted) return@LaunchedEffect
                    try { requesters.getValue(wanted).requestFocus() }
                    catch (_: IllegalStateException) { }
                }
            } else {
                observedKey = null
                focusSettled = false
            }
        }

        BoxWithConstraints(Modifier.fillMaxSize().background(ExhibitionMatte).testTag("ambient-library")
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            navigationEpoch++
                            focusSettled = true
                            observedKey?.let(::focused)
                        }
                    }
                }
                false
            }) {
            val compact = maxWidth < 880.dp || maxHeight < 500.dp
            val margin = if (compact) 20.dp else 40.dp
            val gap = if (compact) 8.dp else 14.dp
            Column(Modifier.fillMaxSize().padding(horizontal = margin, vertical = if (compact) 18.dp else 30.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("Ambient gallery", color = ExhibitionPaper, fontFamily = FontFamily.Serif,
                            fontSize = if (compact) 30.sp else 42.sp,
                            lineHeight = if (compact) 34.sp else 46.sp, maxLines = 1)
                        Text("Choose a collection to begin", color = ExhibitionPaper.copy(alpha = .64f),
                            fontSize = if (compact) 12.sp else 15.sp, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (openExhibitions != null && exhibitionsKey != null) {
                            ExhibitionControl("My exhibitions", null,
                                Modifier.width(if (compact) 132.dp else 168.dp)
                                    .height(if (compact) 38.dp else 46.dp).then(target(exhibitionsKey)),
                                compact, openExhibitions, { focused(exhibitionsKey) })
                        }
                        if (openSchedule != null && scheduleKey != null) {
                            ExhibitionControl("Schedule", if (preferences.schedule.enabled) "On" else "Off",
                                Modifier.width(if (compact) 100.dp else 120.dp)
                                    .height(if (compact) 38.dp else 46.dp).then(target(scheduleKey)),
                                compact, openSchedule, { focused(scheduleKey) })
                        }
                        if (headerKey == null) {
                            Text("Local library", color = ExhibitionGold, fontSize = if (compact) 12.sp else 15.sp,
                                maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(gap))
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    val featured = cards.getValue(AmbientCategory.All)
                    ExhibitionCard(featured, representatives[featured.category]?.let(previews::get), current,
                        Modifier.weight(.9f).fillMaxHeight().then(target(all)), true, compact,
                        { openCollection(featured.category) }, { focused(all) })
                    Column(Modifier.weight(1.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        listOf(listOf(AmbientCategory.Landscapes, AmbientCategory.Wildlife),
                            listOf(AmbientCategory.Cities, AmbientCategory.FineArt)).forEach { row ->
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                row.forEach { category ->
                                    val card = cards.getValue(category)
                                    ExhibitionCard(card, representatives[card.category]?.let(previews::get), current,
                                        Modifier.weight(1f).fillMaxHeight().then(target(card.key)), false,
                                        compact, { openCollection(category) }, { focused(card.key) })
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(ExhibitionPaper.copy(alpha = .16f)))
                Spacer(Modifier.height(if (compact) 8.dp else 13.dp))
                Row(Modifier.fillMaxWidth().height(if (compact) 48.dp else 62.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    ExhibitionControl("Playback", preferences.order.label,
                        Modifier.weight(1f).fillMaxHeight().then(target("playback")), compact,
                        openOrder, { focused("playback") })
                    ExhibitionControl("Duration", preferences.interval.label,
                        Modifier.weight(1f).fillMaxHeight().then(target("duration")), compact,
                        openInterval, { focused("duration") })
                    ExhibitionControl("Framing", preferences.framing.label,
                        Modifier.weight(1.15f).fillMaxHeight().then(target("framing")), compact,
                        openFraming, { focused("framing") })
                    ExhibitionControl("Caption", preferences.caption.label,
                        Modifier.weight(1f).fillMaxHeight().then(target("caption")), compact,
                        openCaption, { focused("caption") })
                    ExhibitionControl("Back", null,
                        Modifier.weight(.6f).fillMaxHeight().then(target("back")), compact,
                        close, { focused("back") })
                }
            }
        }
    }
}

@Composable
private fun ExhibitionCard(
    card: CollectionCard,
    preview: ImageBitmap?,
    current: AmbientCategory,
    modifier: Modifier,
    featured: Boolean,
    compact: Boolean,
    open: () -> Unit,
    focused: () -> Unit,
) {
    val isSelected = current == card.category
    val title = if (featured) "All collections" else card.category.label
    FocusTile(card.category.label, modifier.semantics { selected = isSelected },
        onClick = open, onFocus = focused, radius = if (compact) 8.dp else 10.dp,
        accent = ExhibitionGold, containerColor = ExhibitionTile,
        idleBorderAlpha = if (isSelected) .35f else .10f) {
        Column(Modifier.fillMaxSize()) {
            if (card.photos.isNotEmpty()) {
                // The index crops small previews only. The exhibit itself
                // defaults to the ungraded original fitted aspect.
                Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF161612)),
                    contentAlignment = Alignment.Center) {
                    if (preview != null) {
                        Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize().testTag("ambient-preview:" + card.category.id),
                            contentScale = ContentScale.Crop)
                    } else {
                        Text("Local collection", color = ExhibitionPaper.copy(alpha = .55f),
                            fontFamily = FontFamily.Serif, fontSize = if (compact) 13.sp else 16.sp)
                    }
                }
            } else Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 10.dp else 15.dp,
                vertical = if (compact) 6.dp else 10.dp)) {
                Text(title, color = ExhibitionPaper, fontFamily = FontFamily.Serif,
                    fontSize = if (featured) { if (compact) 22.sp else 29.sp }
                        else { if (compact) 17.sp else 22.sp },
                    lineHeight = if (featured) { if (compact) 24.sp else 32.sp }
                        else { if (compact) 19.sp else 25.sp },
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(card.count, color = if (isSelected) ExhibitionGold else ExhibitionPaper.copy(alpha = .68f),
                    fontSize = if (compact) 11.sp else 14.sp, lineHeight = if (compact) 14.sp else 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (card.photos.isEmpty()) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ExhibitionControl(
    name: String,
    value: String?,
    modifier: Modifier,
    compact: Boolean,
    open: () -> Unit,
    focused: () -> Unit,
) {
    val label = if (value == null) name else "$name: $value"
    FocusTile(label, modifier, onClick = open, onFocus = focused,
        radius = 6.dp, accent = ExhibitionGold, containerColor = ExhibitionTile, idleBorderAlpha = .12f) {
        Column(Modifier.fillMaxSize().padding(horizontal = if (compact) 8.dp else 13.dp),
            verticalArrangement = Arrangement.Center) {
            if (value != null) {
                Text(name, color = ExhibitionPaper.copy(alpha = .64f),
                    fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 13.sp else 15.sp,
                    maxLines = 1)
                Spacer(Modifier.height(2.dp))
            }
            Text(value ?: name, color = ExhibitionPaper, fontWeight = FontWeight.Medium,
                fontSize = if (compact) 13.sp else 17.sp, lineHeight = if (compact) 16.sp else 21.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
