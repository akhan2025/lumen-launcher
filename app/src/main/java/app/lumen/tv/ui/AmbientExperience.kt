package app.lumen.tv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.lumen.tv.data.AmbientGalleryFiles
import app.lumen.tv.domain.*

private sealed interface AmbientScreen {
    object Library : AmbientScreen
    object Order : AmbientScreen
    object Interval : AmbientScreen
    object Framing : AmbientScreen
    object Caption : AmbientScreen
    object Schedule : AmbientScreen
    data class ScheduledExhibit(val selected: ResolvedAmbientTarget) : AmbientScreen
    data class Personal(val initialId: String? = null) : AmbientScreen
    data class PersonalExhibit(val id: String, val name: String, val photos: List<AmbientEntry>) : AmbientScreen
    data class Exhibit(val category: AmbientCategory, val start: AmbientEntry = WallpaperChoice.Gradient) : AmbientScreen
}

/** One local library scan on entry and after an exhibit returns; never scan
 * the pack during ordinary remote navigation. Scene entry is session-only. */
@Composable
internal fun AmbientExperience(
    scene: WallpaperChoice?,
    preferences: AmbientPreferences,
    onEdit: (AmbientPreferenceEdit) -> Unit,
    onClose: () -> Unit,
    onExhibitionEdit: ((AmbientExhibitionEdit, List<AmbientEntry>) -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    var screen by remember(scene) { mutableStateOf<AmbientScreen>(
        if (scene != null) AmbientScreen.Exhibit(scene.ambientCategory() ?: AmbientCategory.All, scene)
        else AmbientScreen.Library)
    }
    var scanRevision by remember { mutableIntStateOf(0) }
    var installed by remember(context) { mutableStateOf<List<AmbientEntry>?>(null) }
    LaunchedEffect(context, scanRevision) {
        installed = AmbientGalleryFiles.installed(context)
    }
    var viewedCategory by remember(scene) { mutableStateOf<AmbientCategory?>(null) }
    var libraryFocus by remember(scene) { mutableStateOf<String?>(null) }
    val pack = installed
    if (pack == null) {
        ModalPanel("Ambient gallery", "Opening local library…", listOf(PanelOption("back", "Back", onClose)), onClose)
        return
    }

    // The index and its settings share at most five bounded previews. A
    // preference dialog does not trigger duplicate decodes. Direct Scene
    // entry and exhibit browsing never queue this thumbnail work.
    var previews by remember(pack, scanRevision) { mutableStateOf<Map<AmbientEntry, ImageBitmap>>(emptyMap()) }
    val representatives = remember(pack) {
        val categoryFirst = AmbientCategory.values().filterNot { it == AmbientCategory.All }
            .associateWith { ambientPhotos(pack, it).firstOrNull() }
        val used = categoryFirst.values.filterNotNull().toSet()
        val all = ambientPhotos(pack, AmbientCategory.All)
        // When the library is large enough, feature a different photo in
        // All rather than showing the same thumbnail twice.
        categoryFirst + (AmbientCategory.All to (all.firstOrNull { it !in used } ?: all.firstOrNull()))
    }
    val exhibitOpen = screen is AmbientScreen.Exhibit || screen is AmbientScreen.PersonalExhibit ||
        screen is AmbientScreen.ScheduledExhibit
    LaunchedEffect(context, representatives, scanRevision, exhibitOpen) {
        if (scene != null || exhibitOpen) return@LaunchedEffect
        for (entry in representatives.values.filterNotNull().distinct()) {
            AmbientGalleryFiles.thumbnail(context, entry)?.let { image ->
                previews = previews + (entry to image)
            }
        }
    }

    fun library() { screen = AmbientScreen.Library }
    when (val page = screen) {
        AmbientScreen.Library -> {
            val current = viewedCategory ?: preferences.category
            AmbientLibraryPanel(pack, representatives, previews, current, preferences, libraryFocus,
                onFocusChanged = { libraryFocus = it },
                openCollection = { category ->
                    viewedCategory = category
                    if (preferences.category != category) onEdit(AmbientPreferenceEdit.Category(category))
                    screen = AmbientScreen.Exhibit(category)
                },
                openOrder = { screen = AmbientScreen.Order },
                openInterval = { screen = AmbientScreen.Interval },
                openFraming = { screen = AmbientScreen.Framing },
                openCaption = { screen = AmbientScreen.Caption },
                close = onClose,
                openSchedule = { libraryFocus = "schedule"; screen = AmbientScreen.Schedule },
                openExhibitions = onExhibitionEdit?.let {
                    { libraryFocus = "personal-exhibitions"; screen = AmbientScreen.Personal() }
                })
        }
        AmbientScreen.Order -> ModalPanel("Ambient playback", "Shuffle visits every available photo before repeating.",
            AmbientOrder.values().map { order ->
                PanelOption(order.id, order.label, selected = order == preferences.order) {
                    if (order != preferences.order) onEdit(AmbientPreferenceEdit.Order(order))
                    library()
                }
            } + PanelOption("back", "Back", ::library), ::library)
        AmbientScreen.Interval -> ModalPanel("Photo duration", "Applies to ambient playback, not the Home wallpaper.",
            AmbientInterval.values().map { interval ->
                PanelOption(interval.id, interval.label, selected = interval == preferences.interval) {
                    if (interval != preferences.interval) onEdit(AmbientPreferenceEdit.Interval(interval))
                    library()
                }
            } + PanelOption("back", "Back", ::library), ::library)
        AmbientScreen.Framing -> ModalPanel("Artwork framing",
            "Original aspect preserves the whole image. Fill crops its edges to fit your TV.",
            AmbientFraming.values().map { framing ->
                PanelOption(framing.id, framing.label, selected = framing == preferences.framing) {
                    if (framing != preferences.framing) onEdit(AmbientPreferenceEdit.Framing(framing))
                    library()
                }
            } + PanelOption("back", "Back", ::library), ::library)
        AmbientScreen.Caption -> ModalPanel("Artwork caption",
            "Discreet briefly shows the title and credit. Hidden leaves only brief remote controls.",
            AmbientCaption.values().map { caption ->
                PanelOption(caption.id, caption.label, selected = caption == preferences.caption) {
                    if (caption != preferences.caption) onEdit(AmbientPreferenceEdit.Caption(caption))
                    library()
                }
            } + PanelOption("back", "Back", ::library), ::library)
        AmbientScreen.Schedule -> AmbientSchedulePanel(
            preferences = preferences,
            installed = pack,
            onEdit = { onEdit(AmbientPreferenceEdit.Schedule(it)) },
            onPlay = { target -> screen = AmbientScreen.ScheduledExhibit(target) },
            onClose = ::library,
        )
        is AmbientScreen.ScheduledExhibit -> AmbientGalleryPanel(
            WallpaperChoice.Gradient, page.selected.photos, page.selected.category,
            preferences.order, preferences.interval, preferences.framing, preferences.caption,
            exitLabel = "Back to schedule",
            exhibitionTitle = page.selected.exhibitionTitle,
            onClose = { screen = AmbientScreen.Schedule; scanRevision++ },
        )
        is AmbientScreen.Personal -> PersonalExhibitionsPanel(
            exhibitions = preferences.exhibitions,
            installed = pack,
            onEdit = { change -> onExhibitionEdit?.invoke(change, pack) },
            onPlay = { id ->
                preferences.exhibitions.firstOrNull { it.id == id }?.let { exhibition ->
                    val photos = resolveAmbientExhibition(exhibition, pack)
                    if (photos.isNotEmpty()) {
                        screen = AmbientScreen.PersonalExhibit(id, exhibition.name, photos)
                    }
                }
            },
            onClose = ::library,
            initialExhibitionId = page.initialId,
            recoveryMessage = when (preferences.exhibitionStorageStatus) {
                AmbientExhibitionStorageStatus.Ready -> null
                AmbientExhibitionStorageStatus.Malformed -> "Saved exhibition data cannot be read. Your original data has been preserved."
                AmbientExhibitionStorageStatus.Oversized -> "Saved exhibition data exceeds the supported size. Your original data has been preserved."
                AmbientExhibitionStorageStatus.UnsupportedVersion -> "Saved exhibitions require a newer version of Lumen. Your original data has been preserved."
            },
        )
        is AmbientScreen.PersonalExhibit -> AmbientGalleryPanel(
            WallpaperChoice.Gradient, page.photos, AmbientCategory.All, preferences.order, preferences.interval,
            preferences.framing, preferences.caption,
            exitLabel = "Back to exhibition",
            exhibitionTitle = page.name,
            onClose = {
                screen = AmbientScreen.Personal(page.id)
                scanRevision++
            },
        )
        is AmbientScreen.Exhibit -> {
            val category = if (scene != null && scene !in pack) AmbientCategory.All else page.category
            val photos = remember(pack, category) { ambientPhotos(pack, category) }
            AmbientGalleryPanel(page.start, photos, category, preferences.order, preferences.interval,
                preferences.framing, preferences.caption,
                exitLabel = if (scene == null) "Back to library" else "Back to Home",
                onClose = {
                    if (scene != null) onClose()
                    else {
                        library()
                        scanRevision++
                    }
                })
        }
    }
}
