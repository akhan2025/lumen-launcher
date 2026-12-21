package app.lumen.tv.data

import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.palette.graphics.Palette
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.WatchNextItem
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.nio.ByteBuffer
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class Artwork(
    val bitmap: Bitmap,
    val isIcon: Boolean,
    val tintArgb: Int?,
    val focusAccentArgb: Int? = null,
)

class ArtworkLoader(context: Context) {
    private val application = context.applicationContext
    private val cache = object : LruCache<String, Artwork>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Artwork): Int = value.bitmap.allocationByteCount
    }
    private val loadLocks = List(8) { Mutex() }
    private val concurrentLoads = Semaphore(2)
    private val failedUntil = LruCache<String, Long>(128)

    suspend fun app(tile: AppTile): Artwork? =
        load("app:${tile.component}") { appBitmap(tile) }

    suspend fun program(item: WatchNextItem, allowRemoteArtwork: Boolean): Artwork? {
        for (published in publishedArtworkUris(item.posterUri, item.thumbnailUri, allowRemoteArtwork)) {
            val uri = Uri.parse(published).normalizeScheme()
            val image = load("program:$published") {
                val decoded = when (uri.scheme) {
                    ContentResolver.SCHEME_CONTENT,
                    ContentResolver.SCHEME_ANDROID_RESOURCE -> decode(ImageDecoder.createSource(application.contentResolver, uri))
                    "https" -> remoteBitmap(uri)
                    else -> null
                }
                decoded?.let { artwork(it, isIcon = false) }
            }
            if (image != null) return image
        }
        return null
    }

    private suspend fun load(key: String, read: suspend () -> Artwork?): Artwork? = withContext(Dispatchers.IO) {
        cache.get(key)?.let { return@withContext it }
        val lock = loadLocks[(key.hashCode() and Int.MAX_VALUE) % loadLocks.size]
        lock.withLock {
            cache.get(key)?.let { return@withLock it }
            val now = SystemClock.elapsedRealtime()
            if (failedUntil.get(key)?.let { failureStillCached(now, it) } == true) return@withLock null
            val result = concurrentLoads.withPermit { optionalImage { read() } }
            currentCoroutineContext().ensureActive()
            if (result != null) {
                failedUntil.remove(key)
                cache.put(key, result)
            } else {
                failedUntil.put(key, SystemClock.elapsedRealtime() + FailureRetryMs)
            }
            result
        }
    }

    @Suppress("DEPRECATION") // API 31 uses int package-manager flags.
    private fun appBitmap(tile: AppTile): Artwork? {
        val component = ComponentName.unflattenFromString(tile.component)
            ?.takeIf { it.packageName == tile.id } ?: return null
        val packages = application.packageManager
        val activity = packages.getActivityInfo(component, 0)
        val resources = packages.getResourcesForApplication(activity.applicationInfo)
        val banner = listOf(activity.banner, activity.applicationInfo.banner)
            .filter { it != 0 }
            .distinct()
            .firstNotNullOfOrNull { id ->
                optionalImage { decode(ImageDecoder.createSource(resources, id)) }
                    ?: optionalImage { packages.getDrawable(tile.id, id, activity.applicationInfo)?.render() }
            }
        if (banner != null) return artwork(banner, isIcon = false, app = true)
        val icon = listOf(activity.icon, activity.applicationInfo.icon)
            .filter { it != 0 }
            .distinct()
            .firstNotNullOfOrNull { id ->
                optionalImage { decode(ImageDecoder.createSource(resources, id)) }
                    ?: optionalImage { packages.getDrawable(tile.id, id, activity.applicationInfo)?.render() }
            } ?: activity.loadIcon(packages).render()
        return artwork(icon, isIcon = true, app = true)
    }

    private fun decode(source: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val (width, height) = targetSize(info.size.width, info.size.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(width, height)
        }

    private fun Drawable.render(): Bitmap {
        val (width, height) = targetSize(intrinsicWidth.takeIf { it > 0 } ?: 144, intrinsicHeight.takeIf { it > 0 } ?: 144)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            setBounds(0, 0, width, height)
            draw(Canvas(bitmap))
        }
    }

    private fun targetSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1f, 640f / width, 360f / height)
        return (width * scale).roundToInt().coerceAtLeast(1) to
            (height * scale).roundToInt().coerceAtLeast(1)
    }

    private fun artwork(bitmap: Bitmap, isIcon: Boolean, app: Boolean = false): Artwork {
        val palette = Palette.from(bitmap).resizeBitmapArea(64 * 36).maximumColorCount(8).generate()
        val color = (palette.darkMutedSwatch ?: palette.dominantSwatch)?.rgb
        val tint = color?.let { (it and 0x00FFFFFF) or 0x26000000 }
        // Sample a brand-derived accent from the original art. The app card
        // uses it exclusively for its focus edge, not to recolor the artwork.
        val accent = if (app) (palette.vibrantSwatch ?: palette.lightVibrantSwatch ?:
            palette.darkVibrantSwatch ?: palette.dominantSwatch)?.rgb else null
        return Artwork(bitmap, isIcon, tint, accent)
    }

    private suspend fun remoteBitmap(uri: Uri): Bitmap? {
        val connection = URL(uri.toString()).openConnection() as? HttpsURLConnection ?: return null
        try {
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "image/*")
            val stopAt = SystemClock.elapsedRealtime() + MaxFetchMs
            if (connection.responseCode != 200 || connection.contentLengthLong > MaxRemoteBytes) return null
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (SystemClock.elapsedRealtime() >= stopAt) return null
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MaxRemoteBytes) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
        } finally {
            connection.disconnect()
        }
    }

    private inline fun <T> optionalImage(read: () -> T): T? = try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: android.content.res.Resources.NotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val MaxRemoteBytes = 4 * 1024 * 1024
        const val MaxFetchMs = 6_000L
        const val FailureRetryMs = 60_000L
    }
}
