"""Instrument only an already prepared, synthetic wallpaper benchmark archive."""
import argparse
from pathlib import Path
import re

CHOICES = ("coast", "alpine", "coast", "alpine")
TAG = "LumenWallpaperStages"
EVENT = re.compile(
    r"I/LumenWallpaperStages\s*\(\s*\d+\): revision=(\d+) choice=(coast|alpine)"
    r" stage=([a-z_]+) start_ns=(\d+) end_ns=(\d+)"
)
PREFIX = ("request", "source_check")
SUFFIX = ("publish", "draw")
MISS = ("cache_miss", "lock_wait", "bitmap_decode", "grade", "source_recheck")
PATHS = (("cache_visible",), ("cache_previous",), MISS)


def checked_replace(source, old, new):
    if source.count(old) != 1:
        raise ValueError("Wallpaper benchmark anchor changed; review archive patch: " + old)
    return source.replace(old, new)


def patch_sources(wallpaper, fixture):
    """Return patched text, without modifying real application sources."""
    helper = '''
internal class WallpaperStageProbe(val choice: WallpaperChoice, val revision: Long) {
    fun mark(name: String) {
        val now = SystemClock.elapsedRealtimeNanos()
        record(name, now, now)
    }

    fun record(name: String, start: Long, end: Long) {
        android.util.Log.i("LumenWallpaperStages",
            "revision=$revision choice=${choice.id} stage=$name start_ns=$start end_ns=$end")
    }
}

private fun wallpaperStageProbe(choice: WallpaperChoice, revision: Long): WallpaperStageProbe? =
    if (app.lumen.tv.benchmarkWallpaperStagesEnabled && revision in 1L..4L &&
        (choice == WallpaperChoice.Alpine || choice == WallpaperChoice.Coast))
        WallpaperStageProbe(choice, revision) else null

private inline fun <T> wallpaperStage(probe: WallpaperStageProbe?, name: String, block: () -> T): T {
    if (probe == null) return block()
    val start = SystemClock.elapsedRealtimeNanos()
    try { return block() } finally { probe.record(name, start, SystemClock.elapsedRealtimeNanos()) }
}

'''
    edits = (
        ("private val wallpaperDecodeLock = Mutex()", "private val wallpaperDecodeLock = Mutex()\n" + helper),
        ("suspend fun load(candidate: WallpaperChoice): WallpaperBackdropState? {",
         "suspend fun load(candidate: WallpaperChoice): WallpaperBackdropState? {\n"
         "            val probe = wallpaperStageProbe(candidate, selectionRevision)"),
        ("                wallpaperSource(context, candidate, dimForEssential)\n            } ?: return null",
         '                wallpaperStage(probe, "source_check") { wallpaperSource(context, candidate, dimForEssential) }\n            } ?: return null'),
        ("                visible.image\n            } else {",
         '                probe?.mark("cache_visible")\n                visible.image\n            } else {'),
        ("                previous.take(source.key) ?: withContext(Dispatchers.IO) {\n                    wallpaperDecodeLock.withLock {",
         '                previous.take(source.key)?.also { probe?.mark("cache_previous") } ?: withContext(Dispatchers.IO) {\n'
         '                    probe?.mark("cache_miss")\n'
         '                    val lockStart = SystemClock.elapsedRealtimeNanos()\n'
         '                    wallpaperDecodeLock.withLock {\n'
         '                        probe?.record("lock_wait", lockStart, SystemClock.elapsedRealtimeNanos())'),
        ("val decoded = decodeWallpaper(source.file, dimForEssential)", "val decoded = decodeWallpaper(source.file, dimForEssential, probe)"),
        ("                            wallpaperSource(context, candidate, dimForEssential)?.key == source.key",
         '                            wallpaperStage(probe, "source_recheck") { wallpaperSource(context, candidate, dimForEssential)?.key == source.key }'),
        ("            backdrop = next\n        }", '            backdrop = next\n            wallpaperStageProbe(next.choice, next.selectionRevision)?.mark("publish")\n        }'),
        ("internal fun decodeWallpaper(file: File, dimForEssential: Boolean): ImageBitmap?",
         "internal fun decodeWallpaper(file: File, dimForEssential: Boolean, probe: WallpaperStageProbe? = null): ImageBitmap?"),
        ("        val bitmap = ImageDecoder.decodeBitmap", '        val bitmap = wallpaperStage(probe, "bitmap_decode") { ImageDecoder.decodeBitmap'),
        ("            decoder.isMutableRequired = true\n        }", '            decoder.isMutableRequired = true\n        } }\n        wallpaperStage(probe, "grade") {'),
        ("        bitmap.asImageBitmap()\n    } catch", "        bitmap.asImageBitmap()\n        }\n    } catch"),
    )
    for old, new in edits:
        wallpaper = checked_replace(wallpaper, old, new)
    fixture = checked_replace(
        fixture, "        super.onCreate(savedInstanceState)",
        "        super.onCreate(savedInstanceState)\n        benchmarkWallpaperStagesEnabled = wallpaperTimingEnabled"
    )
    fixture = checked_replace(
        fixture,
        '            val elapsed = SystemClock.elapsedRealtimeNanos() - request.requestedNs',
        '''            val drawnNs = SystemClock.elapsedRealtimeNanos()
            val elapsed = drawnNs - request.requestedNs
            if (revision in 1L..4L && (choice == WallpaperChoice.Alpine || choice == WallpaperChoice.Coast)) {
                Log.i("LumenWallpaperStages", "revision=$revision choice=${choice.id} stage=draw start_ns=$drawnNs end_ns=$drawnNs")
            }'''
    )
    fixture = checked_replace(
        fixture,
        "if (wallpaperTimingEnabled) pendingWallpaper = PendingWallpaper(choice, state.value.prefs.wallpaperSelectionRevision + 1L, SystemClock.elapsedRealtimeNanos())",
        '''if (wallpaperTimingEnabled) {
                val request = PendingWallpaper(choice, state.value.prefs.wallpaperSelectionRevision + 1L, SystemClock.elapsedRealtimeNanos())
                pendingWallpaper = request
                if (request.revision in 1L..4L && (choice == WallpaperChoice.Alpine || choice == WallpaperChoice.Coast)) {
                    Log.i("LumenWallpaperStages", "revision=${request.revision} choice=${choice.id} stage=request start_ns=${request.requestedNs} end_ns=${request.requestedNs}")
                }
            }'''
    )
    return wallpaper, fixture + "\n@Volatile internal var benchmarkWallpaperStagesEnabled = false\n"


def patch_archive(root):
    root = root.resolve()
    base = root / "app/src/main/java/app/lumen/tv"
    fixture = base / "BenchmarkActivity.kt"
    wallpaper = base / "ui/WallpaperBackground.kt"
    if (root / ".git").exists() or not fixture.is_file():
        raise ValueError("Expected disposable archive after benchmark prepare.py")
    patched = patch_sources(wallpaper.read_text(), fixture.read_text())
    wallpaper.write_text(patched[0])
    fixture.write_text(patched[1])


def parse_stages(log):
    """Validate complete per-revision traces; return durations, not raw logs."""
    records = {}
    for line in log.splitlines():
        if TAG not in line:
            continue
        match = EVENT.fullmatch(line.strip())
        if not match:
            raise ValueError("Malformed synthetic wallpaper event")
        revision, choice, stage, start, end = match.groups()
        revision, start, end = int(revision), int(start), int(end)
        if not 1 <= revision <= len(CHOICES) or CHOICES[revision - 1] != choice:
            raise ValueError("Unexpected wallpaper selection revision or choice")
        events = records.setdefault(revision, {})
        if stage in events or end < start:
            raise ValueError("Duplicate or reversed wallpaper stage")
        events[stage] = start, end
    if sorted(records) != list(range(1, len(CHOICES) + 1)):
        raise ValueError("Missing wallpaper selection revision")
    results = []
    previous_draw = 0
    for revision, choice in enumerate(CHOICES, 1):
        events = records[revision]
        paths = [path for path in PATHS if set(PREFIX + path + SUFFIX) == set(events)]
        if len(paths) != 1:
            raise ValueError("Incomplete or contradictory wallpaper stage path")
        path = paths[0]
        sequence = PREFIX + path + SUFFIX
        last = previous_draw
        for stage in sequence:
            start, end = events[stage]
            if start < last or (stage in ("request", "publish", "draw", path[0]) and start != end):
                raise ValueError("Invalid chronology or point event duration")
            last = end
        previous_draw = last
        req = events["request"][0]
        publish = events["publish"][0]
        draw = events["draw"][0]
        spans = {stage: events[stage][1] - events[stage][0] for stage in sequence[1:-2]}
        if draw - req > 15_000_000_000:
            raise ValueError("Wallpaper stage window exceeded 15 seconds")
        ms = lambda ns: ns / 1_000_000
        results.append({
            "revision": revision, "choice": choice, "path": path[0],
            "stage_ms": {name: ms(ns) for name, ns in spans.items() if not name.startswith("cache_")},
            "request_to_draw_ms": ms(draw - req),
            "publish_to_draw_ms": ms(draw - publish),
            "unattributed_before_publish_ms": ms(publish - req - sum(spans.values())),
        })
    return results


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    patch_archive(parser.parse_args().archive)
