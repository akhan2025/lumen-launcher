package app.lumen.tv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.lumen.tv.data.AmbientGalleryFiles
import app.lumen.tv.domain.*

private sealed interface AmbientScreen {
    object Library : AmbientScreen
    object Order : AmbientScreen
    object Interval : AmbientScreen
    data class Exhibit(val category: AmbientCategory, val start: WallpaperChoice = WallpaperChoice.Gradient) : AmbientScreen
}

/** One local library scan on entry and after an exhibit returns; never scan
 * the pack during ordinary remote navigation. Scene entry is session-only. */
@Composable
internal fun AmbientExperience(
    scene: WallpaperChoice?,
    preferences: AmbientPreferences,
    onEdit: (AmbientPreferenceEdit) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var screen by remember(scene) { mutableStateOf<AmbientScreen>(
        if (scene != null) AmbientScreen.Exhibit(scene.ambientCategory() ?: AmbientCategory.All, scene)
        else AmbientScreen.Library)
    }
    var scanRevision by remember { mutableIntStateOf(0) }
    var installed by remember(context) { mutableStateOf<List<WallpaperChoice>?>(null) }
    LaunchedEffect(context, scanRevision) {
        installed = AmbientGalleryFiles.installed(context)
    }
    var viewedCategory by remember { mutableStateOf<AmbientCategory?>(null) }
    val pack = installed
    if (pack == null) {
        ModalPanel("Ambient gallery", "Opening local library…", listOf(PanelOption("back", "Back", onClose)), onClose)
        return
    }

    fun library() { screen = AmbientScreen.Library }
    when (val page = screen) {
        AmbientScreen.Library -> {
            val current = viewedCategory ?: preferences.category
            val counts = remember(pack) { AmbientCategory.values().associateWith { ambientPhotos(pack, it).size } }
            ModalPanel("Ambient gallery",
                if (pack.isEmpty()) "No local photos installed. You can still configure playback."
                else "Choose a local collection. Each exhibit starts paused.",
                AmbientCategory.values().map { category ->
                    val count = counts.getValue(category)
                    PanelOption("category:" + category.id, category.label, selected = category == current,
                        secondaryLabel = when (count) {
                            0 -> "0 photos · No local images"
                            1 -> "1 installed photo"
                            else -> "$count installed photos"
                        }) {
                        viewedCategory = category
                        if (preferences.category != category) onEdit(AmbientPreferenceEdit.Category(category))
                        screen = AmbientScreen.Exhibit(category)
                    }
                } + listOf(
                    PanelOption("playback", "Playback: ${preferences.order.label}",
                        secondaryLabel = "Choose ordered or shuffled rotation") { screen = AmbientScreen.Order },
                    PanelOption("duration", "Duration: ${preferences.interval.label}",
                        secondaryLabel = "Time per displayed photo") { screen = AmbientScreen.Interval },
                    PanelOption("back", "Back", onClose),
                ), onClose)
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
        is AmbientScreen.Exhibit -> {
            val category = if (scene != null && scene !in pack) AmbientCategory.All else page.category
            val photos = remember(pack, category) { ambientPhotos(pack, category) }
            AmbientGalleryPanel(page.start, photos, category, preferences.order, preferences.interval,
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
