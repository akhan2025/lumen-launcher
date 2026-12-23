package app.lumen.tv.domain

data class AppTile(val id: String, val label: String, val component: String)

enum class WallpaperChoice(override val id: String, override val label: String, override val artist: String? = null) : AmbientEntry {
    Alpine("alpine", "Matterhorn at twilight"),
    Coast("coast", "Cape Blanco"),
    Forest("forest", "Misty old-growth forest"),
    Fox("fox", "Red fox"),
    Wolf("wolf", "Yellowstone wolves"),
    NewYork("new-york", "Manhattan twilight"),
    Tokyo("tokyo", "Tokyo golden hour"),
    Turner("turner", "The Fighting Temeraire", "J. M. W. Turner"),
    Monet("monet", "Water Lilies", "Claude Monet"),
    Cole("cole", "The Oxbow", "Thomas Cole"),
    Aurora("aurora", "Northern lights"),
    Desert("desert", "Desert dunes"),
    Dolomites("dolomites", "The Dolomites"),
    Waterfall("waterfall", "Icelandic waterfall"),
    Banff("banff", "Canadian Rockies"),
    Napali("napali", "Nā Pali Coast"),
    Kyoto("kyoto", "Kyoto"),
    Amsterdam("amsterdam", "Amsterdam canals"),
    Paris("paris", "Paris at dusk"),
    Elephant("elephant", "African elephant"),
    Owl("owl", "Snowy owl"),
    Hokusai("hokusai", "The Great Wave", "Katsushika Hokusai"),
    VanGogh("van-gogh", "Starry Night over the Rhône", "Vincent van Gogh"),
    Bierstadt("bierstadt", "Sierra Nevada", "Albert Bierstadt"),
    Gradient("gradient", "Original gradient");

    // Only these fixed, curated IDs can resolve app-specific wallpaper files.
    val filePath: String?
        get() = if (this == Gradient) null else "wallpapers/$id.jpg"
    val thumbnailPath: String?
        get() = filePath?.let { "wallpapers/thumbs/$id.jpg" }

    companion object {
        fun fromId(id: String?): WallpaperChoice = values().firstOrNull { it.id == id } ?: Gradient
    }
}

enum class WallpaperRotation(val id: String, val label: String, val intervalMillis: Long) {
    Off("off", "Off", 0L),
    FifteenMinutes("15-min", "Every 15 minutes", 15 * 60 * 1000L),
    Hourly("hourly", "Hourly", 60 * 60 * 1000L),
    Daily("daily", "Daily", 24 * 60 * 60 * 1000L);

    companion object {
        fun fromId(id: String?): WallpaperRotation = values().firstOrNull { it.id == id } ?: Hourly
    }
}

/** Stable stored layout IDs; a missing or newer preference keeps the default Gallery. */
enum class HomePreset(val id: String, val label: String) {
    Gallery("gallery", "Gallery"),
    Cinema("cinema", "Cinema"),
    Essential("essential", "Essential");

    companion object {
        fun fromId(id: String?): HomePreset = values().firstOrNull { it.id == id } ?: Gallery
    }
}

data class LaunchPreferences(
    val pinned: List<String>,
    val hidden: Set<String>,
    val wallpaper: WallpaperChoice = WallpaperChoice.Gradient,
    val onlineArtwork: Boolean = false,
    // null means automatic suggestions; an explicit empty list is intentional.
    val favorites: List<String>? = null,
    val wallpaperRotation: WallpaperRotation = WallpaperRotation.Hourly,
    // An explicit selection of the same saved photo still resets its rotation.
    val wallpaperSelectionRevision: Long = 0L,
    val homePreset: HomePreset = HomePreset.Gallery,
    val collections: List<AppCollection> = emptyList(),
    val ambient: AmbientPreferences = AmbientPreferences(),
)

data class WatchNextItem(
    val id: Long,
    val packageName: String,
    val title: String,
    val subtitle: String?,
    val posterUri: String?,
    val durationMs: Long,
    val positionMs: Long,
    val intentUri: String,
    val lastEngagementMs: Long,
    val thumbnailUri: String? = null,
)

/** Playback position and titles can change without invalidating a decoded image. */
data class ProgramArtworkKey(val id: Long, val posterUri: String?, val thumbnailUri: String?)

fun WatchNextItem.artworkKey() = ProgramArtworkKey(id, posterUri, thumbnailUri)

data class HdmiInput(val id: String, val label: String)
