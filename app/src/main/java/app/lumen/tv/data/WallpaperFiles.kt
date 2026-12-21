package app.lumen.tv.data

import android.content.Context
import android.graphics.BitmapFactory
import app.lumen.tv.domain.WallpaperChoice
import java.io.File
import java.io.IOException

/** The optional, locally installed photo/art pack uses only app-scoped storage. */
internal object WallpaperFiles {
    // ADB seeds <externalFilesDir>/wallpapers without granting broad storage
    // access. Fixed enum paths plus canonical containment protect this reader
    // from traversal, and APK assets are deliberately never consulted.
    fun source(context: Context, choice: WallpaperChoice, thumbnail: Boolean = false): File? {
        val path = if (thumbnail) choice.thumbnailPath else choice.filePath
        if (path == null) return null
        return try {
            val root = context.getExternalFilesDir(null)?.canonicalFile ?: return null
            val file = File(root, path).canonicalFile
            file.takeIf {
                it.path.startsWith(root.path + File.separator) && it.isFile && it.length() > 0
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    // Fast header-only checks prevent showing empty/missing pack entries. Full
    // decode still handles a file that is damaged after its header or removed.
    fun available(context: Context): List<WallpaperChoice> = WallpaperChoice.values().filter { choice ->
        if (choice == WallpaperChoice.Gradient) true
        else {
            val file = source(context, choice)
            file != null && try {
                val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, info)
                info.outWidth > 0 && info.outHeight > 0 && info.outMimeType == "image/jpeg"
            } catch (_: RuntimeException) {
                false
            }
        }
    }.sortedBy { it != WallpaperChoice.Gradient }
}
