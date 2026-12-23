"""Archive-only phase timing for the synthetic AmbientBenchmarkTest journey."""
import argparse
import json
import math
from pathlib import Path
import re
import statistics

TAG = "LumenAmbientStages"
PHASES = ("library_open", "return_library")
STAGES = ("legacy_headers", "catalog_manifest", "catalog_headers", "original_verify",
          "original_header", "preview_verify", "preview_decode")
HEADER = re.compile(r"^I/LumenAmbientStages\s*\(\s*(\d+)\): (.+)$")
WINDOW = re.compile(r"rep=(\d+) phase=(library_open|return_library) start_ns=(\d+) focus_ns=(\d+) end_ns=(\d+)$")
EVENT = re.compile(r"stage=([a-z_]+) start_ns=(\d+) end_ns=(\d+)$")


def replace(source, old, new):
    if source.count(old) != 1:
        raise ValueError("Expected exactly one archive patch anchor: " + old)
    return source.replace(old, new)


def patch_sources(catalog, gallery, benchmark):
    # Instrument synthetic archive only; no persistent app telemetry.
    catalog = replace(catalog, """        val file = source(root, "ambient/catalog.json") ?: return emptyList()
        val bytes = readBounded(file, AmbientCatalogMaxBytes) ?: return emptyList()
        return decode(bytes).filter { entry ->
            val photo = source(root, entry.filePath) ?: return@filter false
            photo.length() == entry.byteSize.toLong() && jpegHeader(photo, entry.byteSize, false)
        }""", """        val entries = ambientStage("catalog_manifest") {
            val file = source(root, "ambient/catalog.json") ?: return emptyList()
            val bytes = readBounded(file, AmbientCatalogMaxBytes) ?: return emptyList()
            decode(bytes)
        }
        return ambientStage("catalog_headers") {
            entries.filter { entry ->
                val photo = source(root, entry.filePath) ?: return@filter false
                photo.length() == entry.byteSize.toLong() && jpegHeader(photo, entry.byteSize, false)
            }
        }""")
    gallery = replace(gallery, "internal data class AmbientPhoto(", """internal inline fun <T> ambientStage(stage: String, work: () -> T): T {
    val started = android.os.SystemClock.elapsedRealtimeNanos()
    try {
        return work()
    } finally {
        android.util.Log.i("LumenAmbientStages",
            "stage=$stage start_ns=$started end_ns=" + android.os.SystemClock.elapsedRealtimeNanos())
    }
}

internal data class AmbientPhoto(""")
    gallery = replace(gallery,
        "val legacy = WallpaperFiles.available(context).filterNot { it == WallpaperChoice.Gradient }",
        'val legacy = ambientStage("legacy_headers") { WallpaperFiles.available(context).filterNot { it == WallpaperChoice.Gradient } }')
    gallery = replace(gallery,
        "val original = photoBytes(context, entry) ?: return@withContext null",
        'val original = ambientStage("original_verify") { photoBytes(context, entry) } ?: return@withContext null')
    gallery = replace(gallery,
        "try { BitmapFactory.decodeByteArray(original, 0, original.size, bounds) }",
        'try { ambientStage("original_header") { BitmapFactory.decodeByteArray(original, 0, original.size, bounds) } }')
    gallery = replace(gallery, "val preview = when (entry) {", 'val preview = ambientStage("preview_verify") { when (entry) {')
    gallery = replace(gallery, """                }
                val bitmap = preview?.let { decode(it, preview = true, sourceIsPreview = true) }
                    ?: decode(original, preview = true, sourceIsPreview = false) ?: return@withContext null""",
        """                } }
                val bitmap = ambientStage("preview_decode") {
                    preview?.let { decode(it, preview = true, sourceIsPreview = true) }
                        ?: decode(original, preview = true, sourceIsPreview = false)
                } ?: return@withContext null""")
    benchmark = replace(benchmark, """                    val start = SystemClock.elapsedRealtimeNanos()
                    input()
                    ui.waitUntil(10_000) { ready() }
                    val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0""",
        """                    val start = SystemClock.elapsedRealtimeNanos()
                    val libraryPhase = metric == "library_open" || metric == "return_library"
                    var firstFocus: Long? = null
                    input()
                    ui.waitUntil(10_000) {
                        if (libraryPhase && firstFocus == null && focusReady("All")) {
                            firstFocus = SystemClock.elapsedRealtimeNanos()
                        }
                        ready()
                    }
                    val end = SystemClock.elapsedRealtimeNanos()
                    if (libraryPhase) android.util.Log.i("LumenAmbientStages",
                        "rep=$rep phase=$metric start_ns=$start focus_ns=" +
                            checkNotNull(firstFocus) + " end_ns=$end")
                    val elapsed = (end - start) / 1_000_000.0""")
    return catalog, gallery, benchmark


def patch_archive(root):
    files = [
        root / "app/src/main/java/app/lumen/tv/data/AmbientCatalogFiles.kt",
        root / "app/src/main/java/app/lumen/tv/data/AmbientGalleryFiles.kt",
        root / "app/src/androidTest/java/app/lumen/tv/ui/AmbientBenchmarkTest.kt",
    ]
    if (root / ".git").exists():
        raise ValueError("Refusing to modify a checkout; supply a clean git archive")
    if any(p.is_symlink() or not p.is_file() or not p.resolve().is_relative_to(root.resolve()) for p in files):
        raise ValueError("Require ordinary source files inside the prepared archive")
    patched = patch_sources(*(p.read_text() for p in files))
    for p, source in zip(files, patched):
        p.write_text(source)


def stat(values):
    values = sorted(values)
    if not values:
        raise ValueError("Missing sample")
    return {"median": round(statistics.median(values), 3),
            "p95": round(values[math.ceil(len(values) * .95) - 1], 3),
            "min": round(values[0], 3), "max": round(values[-1], 3)}


def parse_trace(log):
    windows, events, pids = {}, [], set()
    for line in log.splitlines():
        if TAG not in line:
            continue
        header = HEADER.fullmatch(line)
        if not header:
            raise ValueError("Malformed diagnostic trace header")
        pids.add(header[1])
        body = header[2]
        window, event = WINDOW.fullmatch(body), EVENT.fullmatch(body)
        if window:
            rep, phase = int(window[1]), window[2]
            start, focus, end = map(int, window.groups()[2:])
            key = (rep, phase)
            if key in windows or not 0 < start <= focus <= end or end == start:
                raise ValueError("Duplicate or invalid readiness window")
            windows[key] = start, focus, end
        elif event:
            name = event[1]
            start, end = map(int, event.groups()[1:])
            if name not in STAGES or not 0 < start <= end:
                raise ValueError("Invalid stage timing")
            events.append((name, start, end))
        else:
            raise ValueError("Unexpected diagnostic trace event")
    expected = [(rep, phase) for rep in range(6) for phase in PHASES]
    if len(pids) != 1 or set(windows) != set(expected) or len(events) != len(set(events)):
        raise ValueError("Incomplete/duplicate or multiple-process diagnostic trace")
    result = []
    previous_end = 0
    for rep, phase in expected:
        start, focus, end = windows[(rep, phase)]
        if previous_end > start:
            raise ValueError("Overlapping readiness windows")
        previous_end = end
        # Attribute any stage intersecting this window; do not pretend sums
        # are wall time when the scan and thumbnail work overlap on IO.
        relevant = [(name, a, b) for name, a, b in events if a < end and b >= start]
        by_stage = {}
        for stage in STAGES:
            spans = [(a, b) for name, a, b in relevant if name == stage]
            if not spans:
                raise ValueError(f"Missing {stage} during {phase} repetition {rep}")
            if stage in STAGES[3:] and len(spans) < 5:
                raise ValueError(f"Incomplete five representative preview stages: {stage}")
            durations = [(b-a)/1e6 for a,b in spans]
            by_stage[stage] = {"count": len(spans), "crosses_ready": sum(b > end for a,b in spans),
                               "started_before_request": sum(a < start for a,b in spans),
                               "total_ms": round(sum(durations),3), "durations_ms": stat(durations)}
        result.append({"rep": rep, "phase": phase, "readiness_ms": (end-start)/1e6,
                       "first_observed_focus_ms": (focus-start)/1e6, "stages": by_stage})
    warmup, samples = result[:2], result[2:]
    summary = {}
    for phase in PHASES:
        batch = [sample for sample in samples if sample["phase"] == phase]
        summary[phase] = {
            "readiness_ms": stat([s["readiness_ms"] for s in batch]),
            "first_observed_focus_ms": stat([s["first_observed_focus_ms"] for s in batch]),
            "stage_totals_ms": {stage: stat([s["stages"][stage]["total_ms"] for s in batch]) for stage in STAGES},
            "stage_count_ranges": {stage: [min(s["stages"][stage]["count"] for s in batch),
                                           max(s["stages"][stage]["count"] for s in batch)] for stage in STAGES},
        }
    return {"status": "complete", "warmup": warmup, "samples": samples, "summary": summary,
            "interpretation": "debug synthetic; semantic focus/preview polling, not actual display; IO stages may overlap"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    patch = sub.add_parser("patch")
    patch.add_argument("archive", type=Path)
    report = sub.add_parser("report")
    report.add_argument("log", type=Path)
    report.add_argument("sha")
    report.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.action == "patch":
        patch_archive(args.archive)
    else:
        if not re.fullmatch(r"[0-9a-f]{40}", args.sha):
            raise ValueError("Require exact source SHA")
        data = parse_trace(args.log.read_text())
        data.update({"sourceSha": args.sha, "viewport": "1920x1080@320dpi", "device": "API34 x86 TV emulator",
                     "renderer": "swiftshader_indirect", "fixture": "49 synthetic entries, 6 variants at 2560x1440"})
        args.output.write_text(json.dumps(data, indent=2) + "\n")
        print(json.dumps(data["summary"], indent=2))


if __name__ == "__main__":
    main()
