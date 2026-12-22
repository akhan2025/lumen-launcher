package app.lumen.tv.data.thumbnail

import app.lumen.tv.data.WallpaperThumbnailKey
import app.lumen.tv.data.WallpaperThumbnailLoader
import kotlinx.coroutines.ExperimentalCoroutinesApi

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class WallpaperThumbnailLoaderTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun concurrentRequestsReuseOneDecodedThumbnail() = runTest {
        val file = files.newFile("fixture.jpg").apply { writeText("fixture") }
        val cache = mutableMapOf<WallpaperThumbnailKey, String>()
        var decodeCalls = 0
        val loader = WallpaperThumbnailLoader(
            cached = cache::get,
            store = { key, value -> cache[key] = value },
            decode = { source ->
                decodeCalls++
                yield() // second request is now queued behind the in-progress decode
                source.readText()
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val first = async { loader.load { file } }
        val second = async { loader.load { file } }
        assertEquals("fixture", first.await())
        assertEquals("fixture", second.await())
        assertEquals(1, decodeCalls)
    }

    @Test fun replacementDuringDecodeIsNotPublishedAndNewFileIsLoaded() = runTest {
        val file = files.newFile("fixture.jpg").apply { writeText("old") }
        val cache = mutableMapOf<WallpaperThumbnailKey, String>()
        var replacement = true
        val loader = WallpaperThumbnailLoader(
            cached = cache::get,
            store = { key, value -> cache[key] = value },
            decode = { source ->
                val contents = source.readText()
                if (replacement) {
                    replacement = false
                    source.writeText("new contents")
                }
                contents
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        assertNull(loader.load { file })
        assertTrue(cache.isEmpty())
        assertEquals("new contents", loader.load { file })
        assertEquals(1, cache.size)
        assertTrue(file.delete())
        assertNull(loader.load { file.takeIf { it.exists() } })
    }

    @Test fun cancelledDecodeDoesNotRetainResultOrBlockNextRequest() = runTest {
        val file = files.newFile("fixture.jpg").apply { writeText("fixture") }
        val cache = mutableMapOf<WallpaperThumbnailKey, String>()
        val entered = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        var calls = 0
        val loader = WallpaperThumbnailLoader(
            cached = cache::get,
            store = { key, value -> cache[key] = value },
            decode = { source ->
                if (++calls == 1) {
                    entered.complete(Unit)
                    hold.await()
                }
                source.readText()
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val first = async { loader.load { file } }
        entered.await()
        first.cancelAndJoin()
        assertTrue(cache.isEmpty())
        assertEquals("fixture", loader.load { file })
        assertEquals(2, calls)
    }
}
