@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.lumen.tv.ui

import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animate
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import app.lumen.tv.BuildConfig
import app.lumen.tv.HomeActions
import app.lumen.tv.HomeEvent
import app.lumen.tv.LaunchKind
import app.lumen.tv.domain.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lumen.tv.data.WallpaperFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

private sealed class Panel {
    data class App(val tile: AppTile, val fromGrid: Boolean = false, val collectionId: String? = null) : Panel()
    data class AllApps(val initialAppId: String? = null, val focusCollections: Boolean = false) : Panel()
    data class Collections(val fromGrid: Boolean = false, val initialCollectionId: String? = null) : Panel()
    data class ProgramDetails(val id: Long) : Panel()
    data class Ambient(val start: WallpaperChoice? = null) : Panel()
    data class Idle(val ready: IdleAmbientReady, val preferences: AmbientPreferences) : Panel()
    object IdleSettings : Panel()
    object Preset : Panel()
    object EmptyWatchNext : Panel()
    object Settings : Panel()
    object Wallpaper : Panel()
    object Rotation : Panel()
    object HiddenApps : Panel()
    object Inputs : Panel()
    object DeviceControls : Panel()
    object DeviceInfo : Panel()
}

/**
 * By default Compose on Android TV pans the whole scroll container towards
 * each newly focused card. That policy competes with remote navigation below.
 * A zero distance marks the automatic request fulfilled; only our explicit
 * minimum-distance scroll policy moves home rows.
 */
private val HomeViewportPolicy = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

private data class SectionBounds(val start: Int, val end: Int)

/** All rail cards have fixed width. Determine the full target interval even
 * when only neighboring cards are attached, so a partially-visible card is
 * revealed by the smallest distance instead of repeatedly centering the row. */
private fun railRevealDistance(state: LazyListState, index: Int): Float? {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    val item = visible.firstOrNull { it.index == index }
    val neighbor = item ?: visible.firstOrNull() ?: return null
    val targetStart = neighbor.offset + (index - neighbor.index) * (neighbor.size + info.mainAxisItemSpacing)
    val targetEnd = targetStart + neighbor.size
    val viewportStart = info.viewportStartOffset + info.beforeContentPadding
    val viewportEnd = info.viewportEndOffset - info.afterContentPadding
    if (viewportEnd <= viewportStart) return null
    return when {
        neighbor.size >= viewportEnd - viewportStart -> (targetStart - viewportStart).toFloat()
        targetStart < viewportStart -> (targetStart - viewportStart).toFloat()
        targetEnd > viewportEnd -> (targetEnd - viewportEnd).toFloat()
        else -> 0f
    }
}

@Composable
fun HomeScreen(state: HomeUiState, actions: HomeActions, homeResetToken: Int) {
    // The selected preset owns a coherent layout/focus lifetime. A switch
    // rebuilds only this Home surface, not its ViewModel or other preferences.
    key(state.prefs.homePreset) {
        PresetHomeScreen(state, actions, homeResetToken)
    }
}

@Composable
private fun PresetHomeScreen(state: HomeUiState, delegate: HomeActions, homeResetToken: Int) {
    val preset = state.prefs.homePreset
    var focused by remember { mutableStateOf<FocusTarget>(initialHomeFocus(state)) }
    var actualFocus by remember { mutableStateOf<FocusTarget?>(null) }
    var navigationEpoch by remember { mutableIntStateOf(0) }
    var followFirstApp by remember(homeResetToken) { mutableStateOf(true) }
    val rowHistory = remember { mutableMapOf<HomeSection, FocusTarget>() }
    val lastInteractionAtMillis = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val idleSignal = remember { mutableLongStateOf(0L) }
    val heldHomeKeys = remember { mutableSetOf<Int>() }
    var launchPending by remember { mutableStateOf(false) }
    val idleEnabled by rememberUpdatedState(state.prefs.ambient.idle != AmbientIdleDelay.Off)
    // All Home launch sites (including shelf cards and settings) use the
    // same action delegate. A pending launch suspends the inactivity epoch
    // even if the launching activity has not taken window focus yet.
    val actions = remember(delegate) {
        object : HomeActions by delegate {
            private fun starting() { if (idleEnabled) { launchPending = true; idleSignal.longValue++ } }
            override fun launchApp(tile: AppTile) { starting(); delegate.launchApp(tile) }
            override fun launchProgram(item: WatchNextItem) { starting(); delegate.launchProgram(item) }
            override fun launchHdmi(input: HdmiInput) { starting(); delegate.launchHdmi(input) }
            override fun openDeviceSettings(control: DeviceControl) { starting(); delegate.openDeviceSettings(control) }
        }
    }
    var suppressSelect by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var settingsFocus by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<FocusTarget?>(null) }
    // Focus transitions during a pending layout are not recovery failures and
    // must never cancel/restart its scroll animation.
    val focusMismatch by remember { derivedStateOf { restore == null && actualFocus != focused } }
    val appList = rememberLazyListState()
    var pageOffset by remember { mutableIntStateOf(0) }
    var pageMaxOffset by remember { mutableIntStateOf(-1) }
    val programList = rememberLazyListState()
    val sceneList = rememberLazyListState()
    val exploreList = rememberLazyListState()
    val quickList = rememberLazyListState()
    var bodyHeight by remember { mutableIntStateOf(0) }
    val sectionHeights = remember { mutableStateMapOf<HomeSection, Int>() }
    val favorites = remember(state.apps, state.prefs) { favoriteApps(state) }
    val favoriteIds = remember(favorites) { favorites.mapTo(mutableSetOf()) { it.id } }
    val moreApps = remember(state.apps, favoriteIds) { state.apps.filterNot { it.id in favoriteIds } }
    val collectionShelves = remember(state.apps, state.prefs.collections, state.prefs.hidden) {
        homeCollectionShelves(state.apps, state.prefs)
    }
    val shelvesById = remember(collectionShelves) { collectionShelves.associateBy { it.id } }
    val collectionLists = collectionShelves.map { shelf -> key(shelf.id) { rememberLazyListState() } }
    val collectionListsById = remember(collectionShelves, collectionLists) {
        collectionShelves.map { it.id }.zip(collectionLists).toMap()
    }
    val galleryContext = LocalContext.current.applicationContext
    var scenes by remember(galleryContext) { mutableStateOf<List<WallpaperChoice>>(emptyList()) }
    // The user may seed an optional photo pack while Home is off-screen.
    // Refresh on the next Home entry, never on a directional key or focus change.
    LaunchedEffect(galleryContext, state.loaded, homeResetToken) {
        if (state.loaded) scenes = withContext(Dispatchers.IO) {
            WallpaperFiles.available(galleryContext).filterNot { it == WallpaperChoice.Gradient }
        }
    }
    val featured = remember(state.programs) { featuredProgram(state) }
    val rows = remember(preset, favorites, state.programs, scenes, moreApps, state.inputs, collectionShelves) {
        homeRows(preset, favorites, state.programs, scenes, moreApps, state.inputs, collectionShelves)
    }
    val targetList = remember(rows) { rows.flatMap { it.targets } }
    val targetRequesters = targetList.map { key(it) { remember { FocusRequester() } } }
    val requesters = remember(targetList, targetRequesters) { targetList.zip(targetRequesters).toMap() }
    val rowsByTarget = remember(rows) { rows.flatMap { row -> row.targets.map { it to row } }.toMap() }
    fun rowFor(target: FocusTarget): HomeNavRow? = rowsByTarget[target]
    fun listFor(section: HomeSection): LazyListState? = when (section) {
        HomeSection.Favorites -> appList
        HomeSection.Programs -> programList
        HomeSection.Scenes -> sceneList
        HomeSection.Explore -> exploreList
        HomeSection.Quick -> quickList
        is HomeSection.Collection -> collectionListsById[section.id]
        else -> null
    }
    // The measured section heights include their preceding spacing. They
    // change with actual content/layout dimensions, never with focus motion.
    // Summing them avoids global coordinate updates every scrolling frame.
    fun sectionBounds(section: HomeSection): SectionBounds? {
        var offset = 0
        for (row in rows) {
            if (row.section == HomeSection.Header || row.section == HomeSection.Sidebar) continue
            val height = sectionHeights[row.section]?.takeIf { it > 0 } ?: return null
            if (row.section == section) return SectionBounds(offset, offset + height)
            offset += height
        }
        return null
    }
    fun targetVerticalOffset(target: FocusTarget): Int? {
        val section = rowFor(target)?.section ?: return null
        if (section == HomeSection.Header || section == HomeSection.Sidebar) return pageOffset
        val bounds = sectionBounds(section) ?: return null
        if (bodyHeight == 0 || pageMaxOffset < 0) return null
        return revealScrollOffset(pageOffset, bounds.start, bounds.end, bodyHeight, pageMaxOffset)
    }
    fun rowModifier(section: HomeSection): Modifier =
        Modifier.onSizeChanged { size -> sectionHeights[section] = size.height }
    val recordFocused: (FocusTarget) -> Unit = remember(rowsByTarget) {
        { target ->
            // The focused child reports observation, not navigation intent.
            // Keep the callback stable across navigation state changes.
            actualFocus = target
            if (target == focused || target == restore) {
                rowsByTarget[target]?.let { rowHistory[it.section] = target }
            }
            if (BuildConfig.DEBUG) Log.d("LumenNavigation", "focus=$target logical=$focused pending=$restore page=$pageOffset")
        }
    }
    val first = initialHomeFocus(state)
    val context = LocalContext.current
    val hostView = LocalView.current
    val recoveryRequester = remember { FocusRequester() }
    val windowInfo = LocalWindowInfo.current
    val windowFocused = windowInfo.isWindowFocused

    fun recoverFocus(target: FocusTarget): FocusTarget {
        if (target in requesters) return target
        val collectionId = when (target) {
            is FocusTarget.CollectionApp -> target.collectionId
            is FocusTarget.CollectionOpen -> target.collectionId
            else -> null
        }
        return collectionId?.let { id ->
            rows.firstOrNull { it.section == HomeSection.Collection(id) }?.targets?.firstOrNull()
        } ?: first
    }

    fun openPanel(next: Panel) {
        followFirstApp = false
        if (next == Panel.Settings) settingsFocus = null
        panel = next
    }

    fun dismiss() {
        // Gallery can remain open for minutes without Home key events.
        // Give Home wallpaper rotation a fresh idle window on return.
        if (panel is Panel.Ambient || panel is Panel.Idle)
            lastInteractionAtMillis.longValue = SystemClock.elapsedRealtime()
        if (idleEnabled) idleSignal.longValue++
        panel = null
        restore = recoverFocus(focused)
    }
    fun closePanel() {
        when (val current = panel) {
            Panel.Wallpaper -> if (focused == FocusTarget.QuickWallpaper || focused == FocusTarget.ScenePicker) dismiss() else panel = Panel.Settings
            Panel.HiddenApps, Panel.Rotation, Panel.Preset, Panel.DeviceControls -> panel = Panel.Settings
            Panel.IdleSettings -> { settingsFocus = "idle-gallery"; panel = Panel.Settings }
            Panel.DeviceInfo -> panel = Panel.DeviceControls
            is Panel.Collections -> when {
                current.initialCollectionId != null -> dismiss()
                current.fromGrid -> panel = Panel.AllApps(focusCollections = true)
                else -> panel = Panel.Settings
            }
            is Panel.App -> if (current.fromGrid) panel = Panel.AllApps(current.tile.id) else dismiss()
            else -> dismiss()
        }
    }
    // Removing the tile currently under focus must not leave the remote
    // stranded; choose another stable rail target before the preference write.
    fun closeAfterRemoval(app: Panel.App) {
        if (app.fromGrid) {
            panel = Panel.AllApps(app.tile.id)
        } else {
            panel = null
            val survivingCollectionApp = app.collectionId?.let { id ->
                shelvesById[id]?.apps?.firstOrNull { it.id != app.tile.id }
                    ?.let { FocusTarget.CollectionApp(id, it.id) }
            }
            restore = survivingCollectionApp ?: favorites.firstOrNull { it.id != app.tile.id }
                ?.let { FocusTarget.App(it.id) } ?: FocusTarget.AllApps
        }
    }
    BackHandler {
        if (idleEnabled) idleSignal.longValue++
        if (panel != null) closePanel()
    }
    LaunchedEffect(actions) {
        actions.events.collect { event ->
            if (event is HomeEvent.LaunchResult && launchPending) {
                launchPending = false
                idleSignal.longValue++
            }
            val message = when (event) {
                is HomeEvent.LaunchResult -> if (event.successful) null else if (event.kind == LaunchKind.DeviceSettings)
                    "This settings page is unavailable. Try System settings." else "Unable to open this item"
                HomeEvent.PreferenceWriteFailed -> "Couldn’t save this change"
            }
            if (message != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(homeResetToken) {
        panel = null
        restore = null
        rowHistory.clear()
        rowFor(first)?.let { rowHistory[it.section] = first }
        lastInteractionAtMillis.longValue = SystemClock.elapsedRealtime()
        suppressSelect = false
        launchPending = false
        heldHomeKeys.clear()
        if (idleEnabled) idleSignal.longValue++
    }
    LaunchedEffect(targetList) {
        if (panel == null) {
            if (focused !in requesters) restore = recoverFocus(focused)
            else if (!followFirstApp && restore == null &&
                rowFor(focused)?.section?.let { it != HomeSection.Header && it != HomeSection.Sidebar } == true) {
                // Inserting, moving or removing a collection can shift any
                // lower scrollable row while the focused tile survives.
                // Re-reveal through the same minimum-distance path; a wholly
                // visible tile still needs no page movement.
                restore = focused
            }
        }
    }
    val homeTarget = first.takeIf { followFirstApp && state.loaded }
    LaunchedEffect(homeResetToken, homeTarget, restore, targetList, panel, windowFocused, state.loaded, focusMismatch) {
        if (!windowFocused || panel != null || !state.loaded) return@LaunchedEffect
        if (actualFocus == null) {
            if (!hostView.hasFocus()) hostView.requestFocus()
            try {
                recoveryRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The initial layout has not attached the recovery node.
            }
        }
        val wanted = restore ?: homeTarget ?: focused.takeIf { actualFocus != focused } ?: return@LaunchedEffect
        val target = recoverFocus(wanted)
        focused = target
        rowFor(target)?.let { rowHistory[it.section] = target }
        val navigationAtRequest = navigationEpoch
        fun stillCurrent(): Boolean =
            windowInfo.isWindowFocused && panel == null && navigationEpoch == navigationAtRequest &&
                !(wanted == homeTarget && restore == null && !followFirstApp)

        // The HOME token always returns to the top of the original screen.
        // Ordinary arrow navigation never moves a fully visible row.
        val destination = snapshotFlow { targetVerticalOffset(target) }.filterNotNull().first()
        if (!stillCurrent()) return@LaunchedEffect
        val initialHome = wanted == homeTarget && followFirstApp
        val pageDestination = if (initialHome) 0 else destination
        if (BuildConfig.DEBUG) Log.d("LumenNavigation", "target=$target page=$pageOffset destination=$pageDestination viewport=$bodyHeight max=$pageMaxOffset")
        if (pageOffset != pageDestination) {
            if (initialHome) pageOffset = pageDestination
            else animate(
                initialValue = pageOffset.toFloat(),
                targetValue = pageDestination.toFloat(),
                // Focus follows the fully visible destination; keep short
                // partial reveals responsive without snapping the layout.
                animationSpec = tween(
                    pageRevealDurationMs(pageOffset, pageDestination, bodyHeight),
                    easing = FastOutSlowInEasing,
                ),
            ) { value, _ -> pageOffset = value.roundToInt() }
            withFrameNanos { }
        }
        if (!stillCurrent()) return@LaunchedEffect

        val row = rowFor(target)
        val index = row?.targets?.indexOf(target) ?: -1
        val list = row?.let { listFor(it.section) }
        if (list != null && index >= 0) {
            val distance = snapshotFlow { railRevealDistance(list, index) }.filterNotNull().first()
            if (!stillCurrent()) return@LaunchedEffect
            // LazyListState scroll calls can synchronously remeasure Compose
            // nodes. Confine that work to the UI thread even when a snapshot
            // notification originated from an asynchronous artwork/scene load.
            withContext(Dispatchers.Main.immediate) {
                if (!stillCurrent()) return@withContext
                if (initialHome) {
                    if (index == 0) list.scrollToItem(0)
                    else if (distance != 0f) list.scrollToItem(index)
                } else if (kotlin.math.abs(distance) > 1f) {
                    list.animateScrollBy(distance, tween(150, easing = FastOutSlowInEasing))
                }
            }
        }

        repeat(5) {
            withFrameNanos { }
            if (!stillCurrent()) return@LaunchedEffect
            if (actualFocus != target) {
                try {
                    requesters.getValue(target).requestFocus()
                } catch (_: IllegalStateException) {
                    // A newly visible lazy card will attach next frame.
                }
            }
            if (actualFocus == target) {
                // Hold pending directional intent until a frame confirms the
                // child focus, so rapid key presses use the logical target.
                withFrameNanos { }
                if (!stillCurrent()) return@LaunchedEffect
                if (actualFocus == target) {
                    if (restore == target) restore = null
                    return@LaunchedEffect
                }
            }
        }
    }

    val idleMode = state.prefs.ambient.idle
    if (panel is Panel.Idle) {
        LaunchedEffect(state.prefs, panel) {
            val idle = panel as? Panel.Idle
            if (idle != null && idle.preferences != state.prefs.ambient) dismiss()
        }
    }
    // Disabled Home incurs no extra focus/lifecycle observation, timers,
    // or image scans. Observe input tokens in the coroutine, never layout.
    if (idleMode != AmbientIdleDelay.Off) {
        val idleTiming = LocalAmbientIdleTiming.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val idleEligibility = AmbientIdleEligibility(
            loaded = state.loaded, resumed = resumed, windowFocused = windowFocused,
            homeVisible = panel == null, focusSettled = restore == null && actualFocus == focused,
            launchPending = launchPending,
        )
        val latestState by rememberUpdatedState(state)
        val latestHomeReset by rememberUpdatedState(homeResetToken)
        LaunchedEffect(resumed, windowFocused) {
            if (!resumed || !windowFocused) {
                heldHomeKeys.clear()
                idleSignal.longValue++
                launchPending = false
                if (!resumed && panel is Panel.Idle) dismiss()
            }
        }
        LaunchedEffect(idleEligibility, state.prefs, homeResetToken, idleTiming) {
            if (!idleEligibility.permits) return@LaunchedEffect
            val epoch = AmbientIdleEpoch(idleTiming.nowMillis)
            epoch.configure(idleMode, idleEligibility)
            snapshotFlow { idleSignal.longValue }.collectLatest { token ->
                epoch.reset()
                fun stillCurrent(): Boolean = idleSignal.longValue == token &&
                    latestHomeReset == homeResetToken && latestState.loaded && latestState.prefs == state.prefs &&
                    windowInfo.isWindowFocused && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    panel == null && restore == null && actualFocus == focused && !launchPending && heldHomeKeys.isEmpty()
                while (true) {
                    val remaining = epoch.remainingMillis() ?: return@collectLatest
                    if (remaining == 0L) break
                    idleTiming.awaitMillis(remaining)
                }
                if (!stillCurrent() || !epoch.claimAttempt()) return@collectLatest
                val ready = prepareIdleAmbient(galleryContext, state.prefs.ambient)
                if (ready != null && stillCurrent()) {
                    openPanel(Panel.Idle(ready, state.prefs.ambient))
                }
                // No retry while this idle epoch is unchanged, including an
                // empty or unreadable catalog. Input starts a new one.
            }
        }
    }

    val allowOnlineArtwork = state.loaded && state.prefs.onlineArtwork
    val wallpaperState = rememberWallpaper(
        state.prefs.wallpaper.takeIf { state.loaded },
        if (state.loaded) state.prefs.wallpaperRotation else WallpaperRotation.Off,
        lastInteractionAtMillis,
        rotationPaused = panel != null,
        selectionRevision = state.prefs.wallpaperSelectionRevision,
        dimForEssential = preset == HomePreset.Essential,
    )
    val wallpaper = wallpaperState.image
    // Keep the same modifier (including its focus callback) for each target
    // until that target graph changes. Fixed rails need not receive newly
    // allocated focus nodes when an unrelated row's logical focus changes.
    val anchors = remember(requesters) {
        requesters.mapValues { (target, requester) ->
            Modifier.focusRequester(requester).onFocusChanged { focus ->
                if (focus.isFocused) actualFocus = target
                else if (actualFocus == target) actualFocus = null
            }
        }
    }
    val anchor: (FocusTarget) -> Modifier = remember(anchors) {
        { target -> anchors.getValue(target) }
    }

    // Immediate retargeting within an already wholly visible row/card is
    // the common path: just move the focus ring, no page/list animation.
    fun requestAttached(target: FocusTarget) {
        if (targetVerticalOffset(target) != pageOffset) return
        val row = rowFor(target) ?: return
        val list = listFor(row.section)
        if (list != null) {
            val index = row.targets.indexOf(target)
            if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) return
            val distance = railRevealDistance(list, index) ?: return
            if (kotlin.math.abs(distance) > 1f) return
        }
        try {
            requesters[target]?.requestFocus()
        } catch (_: IllegalStateException) {
            // Pending navigation owns layout and retries after placement.
        }
    }

    fun jumpTo(target: FocusTarget, startOfPage: Boolean = false) {
        if (target !in requesters) return
        followFirstApp = false
        navigationEpoch++
        focused = target
        restore = target
        if (startOfPage) pageOffset = 0
        rowFor(target)?.let { rowHistory[it.section] = target }
        requestAttached(target)
    }

    fun jumpToWatchNext() {
        val row = rows.firstOrNull { it.section == HomeSection.Programs }
        val target = row?.targets?.let { targets ->
            rowHistory[HomeSection.Programs]?.takeIf { it in targets } ?: targets.firstOrNull()
        }
        if (target == null) openPanel(Panel.EmptyWatchNext)
        else jumpTo(target)
    }

    val navigation = Modifier.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) lastInteractionAtMillis.longValue = SystemClock.elapsedRealtime()
        if (panel != null || !state.loaded) return@onPreviewKeyEvent false
        if (idleMode != AmbientIdleDelay.Off) {
            val keyCode = event.nativeKeyEvent.keyCode
            when (event.type) {
                KeyEventType.KeyDown -> heldHomeKeys.add(keyCode)
                KeyEventType.KeyUp -> heldHomeKeys.remove(keyCode)
                else -> Unit
            }
            idleSignal.longValue++
        }

        val direction = when (event.key) {
            Key.DirectionLeft -> HomeDirection.Left
            Key.DirectionRight -> HomeDirection.Right
            Key.DirectionUp -> HomeDirection.Up
            Key.DirectionDown -> HomeDirection.Down
            else -> null
        }
        if (direction != null) {
            if (event.type == KeyEventType.KeyDown) {
                // Repeat events advance from the latest logical target
                // even if two keydowns arrive before the next composition.
                val origin = (restore ?: homeTarget.takeIf { followFirstApp } ?: focused)
                    .takeIf { it in requesters } ?: first
                followFirstApp = false
                val target = homeNavigationTarget(
                    origin, direction, rows, rowHistory,
                )
                if (BuildConfig.DEBUG) Log.d("LumenNavigation", "key=$direction origin=$origin target=$target actual=$actualFocus pending=$restore")
                if (target != null) {
                    // A settled, same-row move to an attached/fully visible
                    // tile can finish synchronously. Pending/offscreen and
                    // cross-row moves still use the existing recovery effect.
                    val settledSameRow = restore == null && actualFocus == origin &&
                        rowFor(origin)?.section == rowFor(target)?.section
                    navigationEpoch++
                    rowFor(origin)?.let { rowHistory[it.section] = origin }
                    focused = target
                    restore = target
                    rowFor(target)?.let { rowHistory[it.section] = target }
                    requestAttached(target)
                    if (settledSameRow && actualFocus == target) restore = null
                } else if (actualFocus != origin && restore == null) {
                    focused = origin
                    restore = origin
                }
            }
            // At the ends of a row, remain there rather than hopping to an
            // adjacent section. Horizontal key-up also stays consumed.
            return@onPreviewKeyEvent true
        }

        if (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) {
            if (event.type == KeyEventType.KeyDown) {
                val intended = (restore ?: homeTarget.takeIf { followFirstApp } ?: focused)
                    .takeIf { it in requesters } ?: first
                followFirstApp = false
                if (actualFocus != intended) {
                    suppressSelect = true
                    // A transient detached or stale child cannot activate
                    // the previous tile while logical navigation recovers.
                    return@onPreviewKeyEvent true
                }
                if (suppressSelect) return@onPreviewKeyEvent true
                navigationEpoch++
                restore = null
            } else if (suppressSelect) {
                suppressSelect = false
                return@onPreviewKeyEvent true
            }
        }
        false
    }
    // A static backdrop keeps focus changes local to the focused tile.
    val essential = preset == HomePreset.Essential
    val backgroundModifier = if (wallpaper != null) Modifier else Modifier.drawWithCache {
        val background = Brush.verticalGradient(
            if (essential) listOf(EssentialBackground, EssentialBackground)
            else listOf(LumenBackground, LumenBackgroundEnd),
        )
        onDrawBehind { drawRect(background) }
    }
    BoxWithConstraints(
        navigation.fillMaxSize().then(backgroundModifier)
            .focusRequester(recoveryRequester).focusable(),
    ) {
        if (wallpaper != null) {
            WallpaperBackdrop(wallpaperState, Modifier.matchParentSize())
            // Essential retains a hint of the chosen scene without letting a
            // loud photograph compete with its compact app-first surface.
            if (essential && !wallpaperState.dimForEssential)
                Box(Modifier.matchParentSize().background(EssentialBackground.copy(alpha = .82f)))
        }
        val hasPrograms = state.programs.isNotEmpty()
        val dimensions = remember(maxWidth, maxHeight, hasPrograms, preset) {
            homeLayout(maxWidth.value, maxHeight.value, hasPrograms, preset)
        }
        val margin = dimensions.margin.dp
        val gap = dimensions.gap.dp
        val appWidth = dimensions.appWidth.dp
        val videoWidth = dimensions.videoWidth.dp
        val sectionGap = dimensions.sectionGap.dp
        val top = dimensions.top.dp
        val sceneHeight = dimensions.sceneHeight.dp
        Column(Modifier.fillMaxSize().padding(top = top)) {
            HomeHeader(
                margin, dimensions.headerHeight.dp, anchor, recordFocused,
                onHdmi = { openPanel(Panel.Inputs) },
                onSettings = { openPanel(Panel.Settings) },
            )
            CompositionLocalProvider(LocalBringIntoViewSpec provides HomeViewportPolicy) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (essential) {
                        EssentialRail(
                            modifier = Modifier.width(dimensions.sidebarWidth.dp).fillMaxHeight(),
                            anchor = anchor, onFocus = recordFocused,
                            onHome = { jumpTo(first, startOfPage = true) },
                            onApps = { openPanel(Panel.AllApps()) },
                            onWatchNext = ::jumpToWatchNext,
                            onPersonalize = { openPanel(Panel.Settings) },
                        )
                    }
                    // The page remains a bounded placement viewport, not a
                    // pivot-scrolling container. The graph defines exactly the
                    // same body order that is rendered below.
                    Layout(
                        modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds(),
                        content = {
                            Column(Modifier.fillMaxWidth().padding(bottom = top)) {
                                for (row in rows) key(row.section) {
                                    when (row.section) {
                                        HomeSection.Header, HomeSection.Sidebar -> Unit
                                        HomeSection.Gallery -> Column(rowModifier(row.section)) {
                                            GalleryMasthead(
                                                choice = wallpaperState.choice,
                                                modifier = Modifier.fillMaxWidth().height(sceneHeight).padding(horizontal = margin),
                                                height = sceneHeight,
                                                pickerModifier = anchor(FocusTarget.ScenePicker),
                                                onPickerFocus = { recordFocused(FocusTarget.ScenePicker) },
                                                onPicker = { openPanel(Panel.Wallpaper) },
                                            )
                                        }
                                        HomeSection.Featured -> featured?.let { item ->
                                            Column(rowModifier(row.section)) {
                                                CinemaHero(
                                                    program = item, actions = actions,
                                                    allowOnlineArtwork = allowOnlineArtwork,
                                                    modifier = Modifier.fillMaxWidth().height(sceneHeight).padding(horizontal = margin),
                                                    height = sceneHeight,
                                                    resumeModifier = anchor(FocusTarget.Featured),
                                                    detailsModifier = anchor(FocusTarget.FeaturedDetails),
                                                    onResumeFocus = { recordFocused(FocusTarget.Featured) },
                                                    onDetailsFocus = { recordFocused(FocusTarget.FeaturedDetails) },
                                                    onResume = { actions.launchProgram(item) },
                                                    onDetails = { openPanel(Panel.ProgramDetails(item.id)) },
                                                )
                                            }
                                        }
                                        HomeSection.Favorites -> Column(rowModifier(row.section).padding(top = sectionGap / 2)) {
                                            AppRail(favorites, actions, appList, appWidth, margin, gap, anchor,
                                                recordFocused, { openPanel(Panel.App(it)) },
                                                { openPanel(Panel.AllApps()) })
                                        }
                                        HomeSection.Programs -> Column(rowModifier(row.section).padding(top = sectionGap)) {
                                            WatchNextRail(state.programs, actions, programList, videoWidth, margin, gap, anchor,
                                                allowOnlineArtwork, recordFocused,
                                                onDetails = { openPanel(Panel.ProgramDetails(it.id)) })
                                        }
                                        is HomeSection.Collection -> {
                                            val shelf = shelvesById[row.section.id]
                                            val list = collectionListsById[row.section.id]
                                            if (shelf != null && list != null) {
                                                Column(rowModifier(row.section).padding(top = sectionGap)) {
                                                    AppRail(shelf.apps, actions, list, appWidth, margin, gap, anchor,
                                                        recordFocused, { openPanel(Panel.App(it, collectionId = shelf.id)) },
                                                        { openPanel(Panel.Collections(initialCollectionId = shelf.id)) },
                                                        collection = shelf)
                                                }
                                            }
                                        }
                                        HomeSection.Scenes -> Column(rowModifier(row.section).padding(top = sectionGap)) {
                                            GalleryScenesRail(scenes, wallpaperState.choice, sceneList, videoWidth, margin, gap,
                                                anchor, recordFocused, actions::setWallpaper,
                                                { openPanel(Panel.Ambient(it)) })
                                        }
                                        HomeSection.Explore -> Column(rowModifier(row.section).padding(top = sectionGap)) {
                                            ExploreRail(moreApps, actions, exploreList, appWidth, margin, gap, anchor,
                                                recordFocused, { openPanel(Panel.App(it)) })
                                        }
                                        HomeSection.Quick -> Column(rowModifier(row.section).padding(top = sectionGap)) {
                                            QuickActionsRail(state.inputs, actions, quickList, appWidth, margin, gap, anchor,
                                                recordFocused, { openPanel(Panel.Wallpaper) },
                                                { openPanel(Panel.Ambient()) })
                                        }
                                    }
                                }
                            }
                        },
                    ) { measurables, constraints ->
                        val child = measurables.single().measure(
                            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                        )
                        val viewport = constraints.maxHeight
                        bodyHeight = viewport
                        val maxOffset = (child.height - viewport).coerceAtLeast(0)
                        pageMaxOffset = maxOffset
                        layout(constraints.maxWidth, viewport) {
                            child.placeRelative(0, -pageOffset.coerceIn(0, maxOffset))
                        }
                    }
                }
            }
        }
    }
    when (val open = panel) {
        is Panel.App -> {
            val tile = open.tile
            val isFavorite = tile.id in favoriteIds
            ModalPanel(tile.label, null, listOf(
                PanelOption("favorite", if (isFavorite) "Remove from Favorites" else "Add to Favorites") {
                    actions.setFavorite(tile.id, !isFavorite)
                    if (isFavorite && open.collectionId == null) closeAfterRemoval(open) else closePanel()
                },
                PanelOption("hide", "Hide") { actions.hide(tile.id); closeAfterRemoval(open) },
            ) + (open.collectionId?.let { id -> listOf(
                PanelOption("remove-collection", "Remove from collection") {
                    actions.editCollection(CollectionEdit.Membership(id, tile.id, false))
                    closeAfterRemoval(open)
                }
            ) } ?: emptyList()) + PanelOption("cancel", "Cancel", ::closePanel), ::closePanel)
        }
        is Panel.AllApps -> AllAppsPanel(state.apps, actions, favoriteIds,
            onAppMenu = { openPanel(Panel.App(it, fromGrid = true)) },
            onLaunch = { dismiss(); actions.launchApp(it) },
            onClose = ::dismiss,
            initialAppId = open.initialAppId,
            headerActionLabel = "Collections",
            onHeaderAction = { openPanel(Panel.Collections(fromGrid = true)) },
            initialHeaderFocus = open.focusCollections)
        is Panel.Collections -> CollectionsPanel(state, actions,
            onLaunch = { dismiss(); actions.launchApp(it) }, onClose = ::closePanel,
            initialCollectionId = open.initialCollectionId)
        is Panel.Ambient -> AmbientExperience(open.start, state.prefs.ambient, actions::editAmbient,
            onClose = ::dismiss, onExhibitionEdit = actions::editAmbientExhibition)
        is Panel.Idle -> IdleAmbientExperience(open.ready, open.preferences, ::dismiss)
        Panel.IdleSettings -> ModalPanel(
            "Idle gallery",
            "Optional art playback only while Lumen Home is inactive. Your TV’s sleep and screensaver settings stay unchanged.",
            AmbientIdleDelay.values().map { delay ->
                PanelOption(delay.id, delay.label, selected = state.prefs.ambient.idle == delay) {
                    actions.editAmbient(AmbientPreferenceEdit.Idle(delay))
                    settingsFocus = "idle-gallery"
                    panel = Panel.Settings
                }
            } + PanelOption("back", "Back", ::closePanel), ::closePanel,
        )
        is Panel.ProgramDetails -> {
            val item = state.programs.firstOrNull { it.id == open.id }
            if (item == null) {
                ModalPanel("Program unavailable", "This item is no longer published by the provider.",
                    listOf(PanelOption("close", "Close", ::dismiss)), ::dismiss)
            } else {
                ProgramDetailsPanel(item, actions, allowOnlineArtwork,
                    onResume = { dismiss(); actions.launchProgram(item) }, onClose = ::dismiss)
            }
        }
        Panel.EmptyWatchNext -> ModalPanel("Up Next", "Your apps have not published any continue-watching items.",
            listOf(PanelOption("close", "Close", ::dismiss)), ::dismiss)
        Panel.Preset -> ModalPanel(
            "Home layout", null,
            HomePreset.values().map { choice ->
                val description = when (choice) {
                    HomePreset.Gallery -> "An immersive wallpaper and curated scenes."
                    HomePreset.Cinema -> "A cinematic feature for your latest program."
                    HomePreset.Essential -> "A compact app-first home with fixed shortcuts."
                }
                PanelOption(choice.id, choice.label, selected = choice == preset, secondaryLabel = description) {
                    // Closing first also handles reselecting the current
                    // preset (when the keyed Home lifetime stays the same).
                    dismiss()
                    actions.setHomePreset(choice)
                }
            } + PanelOption("back", "Back", ::closePanel),
            ::closePanel,
        )
        Panel.Inputs -> ModalPanel("HDMI inputs", if (state.inputs.isEmpty()) "No HDMI inputs available." else null,
            state.inputs.map { PanelOption(it.id, it.label) { dismiss(); actions.launchHdmi(it) } } + PanelOption("close", "Close", ::dismiss), ::dismiss)
        Panel.Settings -> {
            val detail = "Usage access is off. Apps are sorted alphabetically.".takeUnless { state.usageGranted }
            ModalPanel("Settings", detail,
                listOf(PanelOption("layout", "Home layout: ${preset.label}") { openPanel(Panel.Preset) },
                    PanelOption("wallpaper", "Wallpaper") { openPanel(Panel.Wallpaper) },
                    PanelOption("wallpaper-rotation", "Rotation: ${state.prefs.wallpaperRotation.label}") {
                        openPanel(Panel.Rotation)
                    },
                    PanelOption("online-artwork", "Online artwork: ${if (state.prefs.onlineArtwork) "On" else "Off"}") {
                        actions.setOnlineArtwork(!state.prefs.onlineArtwork)
                        dismiss()
                    },
                    PanelOption("hidden", "Hidden apps (${state.hiddenApps.size})") { openPanel(Panel.HiddenApps) },
                    PanelOption("reset-favorites", "Reset favorites", actions::resetFavorites)) +
                    (if (state.prefs.pinned.isNotEmpty()) listOf(PanelOption("reset-pins", "Reset pins", actions::resetPins)) else emptyList()) +
                    listOf(PanelOption("device-controls", "Device controls") { openPanel(Panel.DeviceControls) },
                        PanelOption("ambient-gallery", "Ambient gallery") { openPanel(Panel.Ambient()) },
                        PanelOption("collections", "App collections") { openPanel(Panel.Collections()) },
                        PanelOption("idle-gallery", "Idle gallery: ${state.prefs.ambient.idle.label}") { openPanel(Panel.IdleSettings) },
                        PanelOption("close", "Close", ::dismiss)), ::dismiss,
                initialFocusKey = settingsFocus)
        }
        Panel.DeviceControls -> ModalPanel(
            "Device controls", "Open your TV’s own settings. Some pages vary by manufacturer.",
            DeviceControl.values().map { control ->
                PanelOption(control.name, control.label, secondaryLabel = control.description) {
                    dismiss()
                    actions.openDeviceSettings(control)
                }
            } + listOf(PanelOption("device-info", "Device information") { openPanel(Panel.DeviceInfo) },
                PanelOption("back", "Back", ::closePanel)), ::closePanel,
        )
        Panel.DeviceInfo -> DeviceInformationPanel(::closePanel)
        Panel.HiddenApps -> ModalPanel("Hidden apps",
            if (state.hiddenApps.isEmpty()) "No hidden apps." else "Select an app to restore it to All Apps.",
            state.hiddenApps.map { PanelOption("app:" + it.id, it.label) { actions.unhide(it.id); panel = Panel.Settings } } +
                PanelOption("back", "Back", ::closePanel), ::closePanel)
        Panel.Wallpaper -> WallpaperPicker(
            current = state.prefs.wallpaper,
            onSelect = { choice -> actions.setWallpaper(choice); dismiss() },
            onClose = ::closePanel,
            active = wallpaperState.choice,
        )
        Panel.Rotation -> ModalPanel(
            "Wallpaper rotation",
            if (state.prefs.wallpaper == WallpaperChoice.Gradient) "Choose a photo to use rotation."
            else "Changes only while Home is idle.",
            WallpaperRotation.values().map { mode ->
                PanelOption(mode.id, mode.label, selected = mode == state.prefs.wallpaperRotation) {
                    actions.setWallpaperRotation(mode)
                    panel = Panel.Settings
                }
            } + PanelOption("back", "Back", ::closePanel),
            ::closePanel,
        )
        null -> Unit
    }
}
