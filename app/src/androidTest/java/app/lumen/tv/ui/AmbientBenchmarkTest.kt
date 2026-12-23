package app.lumen.tv.ui

import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.AmbientPreferences
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Opt-in, in-process native debug benchmark of the exhibition UI. A normal
 * regression suite skips it. No personal data, provider art, or Home changes.
 */
@OptIn(ExperimentalTestApi::class)
class AmbientBenchmarkTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val repetitions = 5
    private val fixtureCount = 49
    private val sourceWidth = 2560
    private val sourceHeight = 1440
    private val thumbnailWidth = 320
    private val thumbnailHeight = 180
    private val titlePrefix = "Synthetic benchmark artwork "
    private val categories = listOf("landscapes", "wildlife", "cities", "fine-art")
    private val counts = listOf(10, 11, 12, 16)
    private val fixtureGroups = categories.zip(counts).flatMap { (category, count) -> List(count) { category } }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val previewTags = listOf("all") + categories

    private data class Fixture(val jpeg: ByteArray, val thumb: ByteArray) {
        val sha = MessageDigest.getInstance("SHA-256").digest(jpeg)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val thumbSha = MessageDigest.getInstance("SHA-256").digest(thumb)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun Bitmap.jpeg(): ByteArray = ByteArrayOutputStream().use {
        check(compress(Bitmap.CompressFormat.JPEG, 85, it))
        it.toByteArray()
    }

    // Fixed synthetic textures that exercise more than a solid-color JPEG,
    // while remaining independent of any device's real files or external
    // assets. Six source variants are reused across distinct catalog IDs.
    private fun fixture(index: Int): Fixture {
        var seed = 123456789 + 1021 * index
        val pixels = IntArray(sourceWidth * sourceHeight) { pos ->
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val x = pos % sourceWidth
            val y = pos / sourceWidth
            val noise = (seed ushr 27) - 16
            val r = (45 + (x * 130 / sourceWidth) + (index * 9) + noise).coerceIn(0, 255)
            val g = (55 + (y * 120 / sourceHeight) + noise).coerceIn(0, 255)
            val b = (45 + ((x xor y) % 100) + (5 - index) * 10 + noise).coerceIn(0, 255)
            (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bitmap = Bitmap.createBitmap(pixels, sourceWidth, sourceHeight, Bitmap.Config.ARGB_8888)
        try {
            val thumb = Bitmap.createScaledBitmap(bitmap, thumbnailWidth, thumbnailHeight, true)
            try {
                return Fixture(bitmap.jpeg(), thumb.jpeg())
            } finally {
                thumb.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun title(index: Int) = titlePrefix + (index + 1)

    private fun seedCatalog(root: File, created: MutableList<File>): JSONObject {
        val variants = List(6) { fixture(it) }
        check(variants.all { it.jpeg.size in 4 until 3 * 1024 * 1024 &&
            it.thumb.size in 4 until 256 * 1024 })
        val records = JSONArray()
        val ambient = File(root, "ambient")
        val thumbs = File(ambient, "thumbs")
        check(thumbs.mkdirs())
        fixtureGroups.forEachIndexed { index, category ->
            val id = "lumen-benchmark-${index + 1}"
            val variant = variants[index % variants.size]
            val photo = File(ambient, "$id.jpg")
            val thumb = File(thumbs, "$id.jpg")
            for ((file, bytes) in listOf(photo to variant.jpeg, thumb to variant.thumb)) {
                check(file.createNewFile()) // never overwrite an existing file
                created += file
                file.writeBytes(bytes)
            }
            records.put(JSONObject().put("id", id).put("title", title(index))
                .put("category", category).put("creator", "Synthetic emulator benchmark")
                .put("credit", "Generated test fixture, not a photograph")
                .put("bytes", variant.jpeg.size).put("sha256", variant.sha)
                .put("thumbnailBytes", variant.thumb.size).put("thumbnailSha256", variant.thumbSha))
        }
        val manifest = File(ambient, "catalog.json")
        check(manifest.createNewFile())
        created += manifest
        manifest.writeText(JSONObject().put("version", 1).put("entries", records).toString())
        return JSONObject().put("photos", fixtureCount)
            .put("distinctEncodedVariants", variants.size)
            .put("sourceWidth", sourceWidth).put("sourceHeight", sourceHeight)
            .put("thumbnailWidth", thumbnailWidth).put("thumbnailHeight", thumbnailHeight)
            .put("categoryCounts", JSONObject(categories.zip(counts).toMap()))
            .put("fullJpegBytes", fixtureGroups.indices.sumOf { variants[it % variants.size].jpeg.size.toLong() })
            .put("thumbnailJpegBytes", fixtureGroups.indices.sumOf { variants[it % variants.size].thumb.size.toLong() })
            .put("variantSha256", JSONArray(variants.map { it.sha }))
    }

    private fun key(code: Int) = instrumentation.sendKeyDownUpSync(code)

    private fun focusReady(label: String): Boolean =
        ui.onAllNodes(hasContentDescription(label) and isFocused() and hasAnyAncestor(isDialog()))
            .fetchSemanticsNodes().size == 1

    private fun libraryReady(label: String): Boolean {
        if (!focusReady(label)) return false
        val matcher = previewTags.map { hasTestTag("ambient-preview:$it") }.reduce { a, b -> a or b }
        return ui.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size == previewTags.size
    }

    private fun artworkReady(index: Int): Boolean =
        ui.onAllNodes(hasTestTag("ambient-artwork") and hasContentDescription(title(index)))
            .fetchSemanticsNodes().size == 1 &&
            ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().size == 1

    // Gfxinfo can count the activity and dialog windows together, rather than
    // attributing metrics to one Compose surface. It is optional aggregate
    // evidence, not the individual photo's actual presentation timestamp.
    private fun gfxInfo(reset: Boolean = false): String {
        val command = "dumpsys gfxinfo app.lumen.tv" + if (reset) " reset" else ""
        return ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
    }

    private fun frameSummary(output: String): JSONObject {
        fun number(pattern: String): Int? = Regex(pattern, RegexOption.MULTILINE)
            .find(output)?.groupValues?.get(1)?.toIntOrNull()
        val frames = number("^Total frames rendered:\\s*(\\d+)")
        val jank = number("^Janky frames:\\s*(\\d+)")
        if (frames == null || frames <= 0 || jank == null || jank !in 0..frames)
            return JSONObject().put("available", false)
        val result = JSONObject().put("available", true).put("frames", frames).put("jankyFrames", jank)
        listOf(50, 90, 95, 99).forEach { p ->
            number("^${p}th percentile:\\s*(\\d+)ms")?.let { result.put("p${p}Ms", it) }
        }
        return result
    }

    /**
     * Stage-one wall-clock soak: deliberately manual 15s D-pad steps with
     * the exhibit paused, using the same 49-entry synthetic catalog. This
     * measures sustained decode/display pressure, not automatic timer or
     * full Home lifecycle correctness. Normal native suites skip it.
     */
    @Test fun soakSyntheticCatalogManualPlayback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("lumenAmbientSoak") == "true")
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Soak requires a disposable Android emulator" }
        val durationSeconds = requireNotNull(InstrumentationRegistry.getArguments()
            .getString("lumenSoakSeconds")?.toIntOrNull())
        check(durationSeconds in setOf(60, 1800, 3600))
        val root = checkNotNull(ui.activity.getExternalFilesDir(null)).canonicalFile
        val ambient = File(root, "ambient")
        val wallpapers = File(root, "wallpapers")
        val output = File(root, "lumen-ambient-soak")
        check(ambient.canonicalFile == ambient.absoluteFile &&
            (!ambient.exists() || (ambient.isDirectory && ambient.listFiles()?.isEmpty() == true)))
        check(wallpapers.canonicalFile == wallpapers.absoluteFile &&
            (!wallpapers.exists() || (wallpapers.isDirectory &&
                wallpapers.listFiles()?.all {
                    it.name == "thumbs" && it.canonicalFile == it.absoluteFile &&
                        it.isDirectory && it.listFiles()?.isEmpty() == true
                } == true)))
        check(output.canonicalFile == output.absoluteFile && !output.exists())
        val existingAmbient = ambient.exists()
        val created = mutableListOf<File>()
        val open = mutableStateOf(false)
        val steps = JSONArray()
        val checkpoints = JSONArray()
        try {
            val fixtureInfo = seedCatalog(root, created)
            ui.setContent {
                LumenTheme {
                    if (open.value) AmbientExperience(scene = null, preferences = AmbientPreferences(),
                        onEdit = { error("Manual soak must not edit preferences") },
                        onClose = { open.value = false })
                }
            }
            ui.runOnIdle { open.value = true }
            ui.waitUntil(10_000) { libraryReady("All") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ui.waitUntil(10_000) { artworkReady(0) }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            ui.waitUntil(10_000) { artworkReady(1) }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            ui.waitUntil(10_000) { artworkReady(0) }
            ui.waitForIdle()
            SystemClock.sleep(500)
            val bounds = ui.activity.windowManager.maximumWindowMetrics.bounds
            val reset = runCatching { gfxInfo(reset = true) }.isSuccess
            val started = SystemClock.elapsedRealtime()
            val report = JSONObject().put("version", 1).put("status", "partial")
                .put("build", "debug-instrumented-emulator").put("fixture", fixtureInfo)
                .put("workload", "manual-directional-playback").put("durationSeconds", durationSeconds)
                .put("stepIntervalSeconds", 15).put("stepsExpected", durationSeconds / 15)
                .put("viewport", JSONObject().put("widthPx", bounds.width()).put("heightPx", bounds.height())
                    .put("densityDpi", ui.activity.resources.displayMetrics.densityDpi))
                .put("steps", steps).put("checkpoints", checkpoints)
            check(output.mkdirs())
            val summary = File(output, "summary.json")
            check(summary.createNewFile())
            fun save() { summary.writeText(report.toString(2)) }
            fun record(phase: String, step: Int) {
                ui.waitForIdle()
                SystemClock.sleep(250)
                val mem = android.os.Debug.MemoryInfo()
                android.os.Debug.getMemoryInfo(mem)
                val runtime = Runtime.getRuntime()
                checkpoints.put(JSONObject().put("phase", phase).put("step", step)
                    .put("elapsedMs", SystemClock.elapsedRealtime() - started)
                    .put("totalPssKib", mem.totalPss)
                    .put("nativePssKib", mem.nativePss).put("dalvikPssKib", mem.dalvikPss)
                    .put("javaHeapUsedBytes", runtime.totalMemory() - runtime.freeMemory())
                    .put("nativeHeapAllocatedBytes", android.os.Debug.getNativeHeapAllocatedSize())
                    .put("processCpuMs", android.os.Process.getElapsedCpuTime()))
                save()
            }
            record("warmup", 0)
            var index = 0
            val totalSteps = durationSeconds / 15
            (1..totalSteps).forEach { step ->
                val due = started + step * 15_000L
                val remaining = due - SystemClock.elapsedRealtime()
                if (remaining > 0) SystemClock.sleep(remaining)
                val backwards = step % 5 == 0
                index = (index + (if (backwards) fixtureCount - 1 else 1)) % fixtureCount
                val requested = SystemClock.elapsedRealtimeNanos()
                key(if (backwards) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                ui.waitUntil(10_000) { artworkReady(index) }
                steps.put(JSONObject().put("step", step).put("index", index)
                    .put("direction", if (backwards) "previous" else "next")
                    .put("elapsedMs", SystemClock.elapsedRealtime() - started)
                    .put("requestToReadyMs", (SystemClock.elapsedRealtimeNanos() - requested) / 1_000_000.0))
                if (step % 4 == 0) record("playback", step) else save()
            }
            check(SystemClock.elapsedRealtime() - started >= durationSeconds * 1000L)
            key(KeyEvent.KEYCODE_BACK)
            ui.waitUntil(10_000) { libraryReady("All") }
            record("library", totalSteps)
            key(KeyEvent.KEYCODE_BACK)
            ui.waitUntil(10_000) { !open.value }
            record("gallery_closed", totalSteps)
            val frames = if (reset) runCatching { frameSummary(gfxInfo()) }
                .getOrElse { JSONObject().put("available", false) }
                else JSONObject().put("available", false)
            report.put("gfxinfoProcessWide", frames).put("status", "complete")
            save()
        } finally {
            created.asReversed().forEach { it.delete() }
            File(ambient, "thumbs").delete()
            if (!existingAmbient) ambient.delete()
        }
    }

    @Test fun measureSyntheticCatalogNavigationAndTransitions() {
        // This must never run implicitly during the normal test suite, even
        // on an emulator. A deliberate benchmark invocation is required.
        assumeTrue(InstrumentationRegistry.getArguments().getString("lumenAmbientBenchmark") == "true")
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Benchmark requires a disposable Android emulator" }
        val root = checkNotNull(ui.activity.getExternalFilesDir(null)).canonicalFile
        val ambient = File(root, "ambient")
        val wallpapers = File(root, "wallpapers")
        val output = File(root, "lumen-ambient-benchmark")
        // An existing empty ambient directory is fine (fixture tests leave
        // this behind); any files, unknown entries, or symbolic aliases are
        // not. Never clear user files, even with an opted-in test.
        check(ambient.canonicalFile == ambient.absoluteFile &&
            (!ambient.exists() || (ambient.isDirectory && ambient.listFiles()?.isEmpty() == true)))
        check(wallpapers.canonicalFile == wallpapers.absoluteFile &&
            (!wallpapers.exists() || (wallpapers.isDirectory &&
                wallpapers.listFiles()?.all {
                    it.name == "thumbs" && it.canonicalFile == it.absoluteFile &&
                        it.isDirectory && it.listFiles()?.isEmpty() == true
                } == true)))
        check(output.canonicalFile == output.absoluteFile && !File(output, "summary.json").exists())
        val existingAmbient = ambient.exists()
        val created = mutableListOf<File>()
        val open = mutableStateOf(false)
        val samples = JSONArray()
        val warmup = JSONArray()
        try {
            val fixtureInfo = seedCatalog(root, created)
            ui.setContent {
                LumenTheme {
                    if (open.value) AmbientExperience(scene = null, preferences = AmbientPreferences(),
                        onEdit = {}, onClose = { open.value = false })
                }
            }
            fun cycle(rep: Int, result: JSONArray) {
                fun measure(metric: String, target: String, input: () -> Unit, ready: () -> Boolean) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    input()
                    ui.waitUntil(10_000) { ready() }
                    val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                    check(elapsed > 0.0)
                    result.put(JSONObject().put("rep", rep).put("metric", metric)
                        .put("target", target).put("ms", elapsed))
                }
                // Open directly at the AmbientExperience seam; this metric
                // deliberately excludes navigating Home to Quick access.
                measure("library_open", "All previews", { ui.runOnIdle { open.value = true } }) {
                    libraryReady("All")
                }

                // Actual D-pad on the native dialog with expected focus
                // destinations. No blind sleeps or inferred movement.
                val path = listOf(KeyEvent.KEYCODE_DPAD_RIGHT to "Landscapes",
                    KeyEvent.KEYCODE_DPAD_RIGHT to "Wildlife", KeyEvent.KEYCODE_DPAD_DOWN to "Fine Art",
                    KeyEvent.KEYCODE_DPAD_LEFT to "Cities", KeyEvent.KEYCODE_DPAD_UP to "Landscapes",
                    KeyEvent.KEYCODE_DPAD_LEFT to "All")
                path.forEach { (code, label) ->
                    measure("focus_move", label, { key(code) }) { focusReady(label) }
                }
                measure("first_artwork", title(0), { key(KeyEvent.KEYCODE_DPAD_CENTER) }) { artworkReady(0) }
                (1..3).forEach { i ->
                    measure("next_artwork", title(i), { key(KeyEvent.KEYCODE_DPAD_RIGHT) }) { artworkReady(i) }
                }
                (2 downTo 0).forEach { i ->
                    measure("previous_artwork", title(i), { key(KeyEvent.KEYCODE_DPAD_LEFT) }) { artworkReady(i) }
                }
                measure("return_library", "All previews", { key(KeyEvent.KEYCODE_BACK) }) { libraryReady("All") }
                key(KeyEvent.KEYCODE_BACK)
                ui.waitUntil(10_000) { !open.value }
                ui.waitForIdle()
            }
            cycle(0, warmup)
            val reset = runCatching { gfxInfo(reset = true) }.isSuccess
            (1..repetitions).forEach { cycle(it, samples) }
            val frames = if (reset) runCatching { frameSummary(gfxInfo()) }
                .getOrElse { JSONObject().put("available", false) }
                else JSONObject().put("available", false)
            val bounds = ui.activity.windowManager.maximumWindowMetrics.bounds
            val report = JSONObject().put("version", 1).put("fixture", fixtureInfo)
                .put("build", "debug-instrumented-emulator")
                .put("viewport", JSONObject().put("widthPx", bounds.width()).put("heightPx", bounds.height())
                    .put("densityDpi", ui.activity.resources.displayMetrics.densityDpi))
                .put("repetitions", repetitions).put("warmup", warmup).put("samples", samples)
                .put("gfxinfoProcessWide", frames)
            output.mkdirs()
            val summary = File(output, "summary.json")
            check(summary.createNewFile())
            summary.writeText(report.toString(2))
            println("Ambient benchmark emitted ${samples.length()} measured samples; warm-up excluded.")
        } finally {
            // Remove only files whose creation this particular invocation
            // successfully recorded; never recursively erase a pack.
            created.asReversed().forEach { it.delete() }
            File(ambient, "thumbs").delete()
            if (!existingAmbient) ambient.delete()
        }
    }
}
