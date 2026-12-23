"""Add an exported synthetic fixture to a disposable build directory only."""
import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("scratch", type=Path)
parser.add_argument("--candidate", action="store_true")
parser.add_argument("--focus-timing", action="store_true")
args = parser.parse_args()
root = args.scratch.resolve()
# CI uses git archive into a fresh directory, never a working checkout.
if (root / ".git").exists() or not (root / "app/src/main/AndroidManifest.xml").is_file():
    raise SystemExit("Expected an archived source tree, not a Git working checkout")
source = Path(__file__).with_name("BenchmarkActivity.kt.template").read_text()
source = source.replace("// PRESET_ACTION",
    "override fun setHomePreset(preset: HomePreset) { state.value = state.value.let { it.copy(prefs = it.prefs.copy(homePreset = preset)) } }" if args.candidate else "")
source = source.replace("// PRESET_ARG",
    'homePreset = HomePreset.fromId(intent.getStringExtra("preset")),' if args.candidate else "")
# Keep old source archives buildable even after the HomeActions interface evolves.
home_actions = root / "app/src/main/java/app/lumen/tv/HomeActions.kt"
source = source.replace("// DEVICE_SETTINGS_ACTION",
    "override fun openDeviceSettings(control: DeviceControl) = Unit"
    if "fun openDeviceSettings(" in home_actions.read_text() else "")
source = source.replace("// COLLECTION_ACTIONS",
    "override fun moveFavorite(id: String, direction: ReorderDirection) = Unit\n        override fun editCollection(change: CollectionEdit) = Unit"
    if "fun editCollection(" in home_actions.read_text() else "")
ambient_actions = []
if "fun editAmbient(" in home_actions.read_text():
    ambient_actions.append("override fun editAmbient(change: AmbientPreferenceEdit) = Unit")
if "fun editAmbientExhibition(" in home_actions.read_text():
    ambient_actions.append("override fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>) = Unit")
source = source.replace("// AMBIENT_ACTIONS", "\n        ".join(ambient_actions))
# The first-draw hook belongs only to revisions which actually expose it.
# Keep the fixture compatible with the original legacy and approved baseline.
wallpaper = root / "app/src/main/java/app/lumen/tv/ui/WallpaperBackground.kt"
timing = wallpaper.is_file() and "LocalWallpaperDrawObserver" in wallpaper.read_text()
source = source.replace("// TIMING_IMPORTS",
    "import android.os.SystemClock\nimport android.util.Log\nimport androidx.compose.runtime.CompositionLocalProvider\nimport app.lumen.tv.ui.LocalWallpaperDrawObserver" if timing else "")
source = source.replace("// TIMING_FIELDS", """private val wallpaperTimingEnabled get() = intent.getBooleanExtra("wallpaper_timing", false)
    private data class PendingWallpaper(val choice: WallpaperChoice, val revision: Long, val requestedNs: Long)
    private var pendingWallpaper: PendingWallpaper? = null
    private val wallpaperObserver: (WallpaperChoice, Long) -> Unit = { choice, revision ->
        val request = pendingWallpaper
        if (request != null && request.choice == choice && request.revision == revision) {
            pendingWallpaper = null
            val elapsed = SystemClock.elapsedRealtimeNanos() - request.requestedNs
            Log.i("LumenBenchmark", "wallpaper choice=${choice.id} revision=$revision request_to_draw_ns=$elapsed")
        }
    }""" if timing else "")
source = source.replace("// TIMING_REQUEST",
    "if (wallpaperTimingEnabled) pendingWallpaper = PendingWallpaper(choice, state.value.prefs.wallpaperSelectionRevision + 1L, SystemClock.elapsedRealtimeNanos())" if timing else "")
source = source.replace("/* TIMING_CONTENT */",
    "CompositionLocalProvider(LocalWallpaperDrawObserver provides (if (wallpaperTimingEnabled) wallpaperObserver else null)) {" if timing else "")
source = source.replace("/* TIMING_END */", "}" if timing else "")
# A synthetic preflight probe records actual focus transitions even when
# UIAutomator's accessibility tree omits a keyboard-focused tile label.
# Apply the same checked patch to each archive, never to the production tree.
focus_tile = root / "app/src/main/java/app/lumen/tv/ui/FocusTile.kt"
focus_source = focus_tile.read_text()
focus_assignment = "                    focused = it.isFocused\n                    if (it.isFocused) onFocus()"
assert focus_source.count(focus_assignment) == 1, "FocusTile focus path changed; review the benchmark probe"
focus_tile.write_text(focus_source.replace(focus_assignment,
    "                    focused = it.isFocused\n"
    "                    app.lumen.tv.benchmarkFocusProbe?.invoke(label, it.isFocused)\n"
    "                    if (it.isFocused) onFocus()"))
create = "        super.onCreate(savedInstanceState)"
assert source.count(create) == 1
source = source.replace(create, create + """
        benchmarkFocusProbe = if (intent.getBooleanExtra("focus_preflight", false)) {
            { label: String, focused: Boolean ->
                android.util.Log.i("LumenBenchmarkFocus", "focused=$focused label=$label")
                Unit
            }
        } else null""")
source += "\ninternal var benchmarkFocusProbe: ((String, Boolean) -> Unit)? = null\n"
if args.focus_timing:
    from focus_timing import patch_focus_timing
    patched_focus, source = patch_focus_timing(focus_tile.read_text(), source)
    focus_tile.write_text(patched_focus)
(root / "app/src/main/java/app/lumen/tv/BenchmarkActivity.kt").write_text(source)
manifest = root / "app/src/main/AndroidManifest.xml"
original = manifest.read_text()
assert original.count("</application>") == 1 and ".BenchmarkActivity" not in original
manifest.write_text(original.replace("</application>", '<activity android:name=".BenchmarkActivity" android:exported="true" android:launchMode="singleTop" />\n    </application>'))
