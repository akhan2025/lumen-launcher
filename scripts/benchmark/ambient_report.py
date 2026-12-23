"""Validate and summarize an opt-in synthetic emulator gallery benchmark.

Missing/skipped/incomplete runs are errors, not zero-cost samples. This script
is offline and never invokes ADB. Output is suitable for native CI artifacts.
"""
import argparse
import json
import math
import re
import statistics
from collections import defaultdict
from pathlib import Path

REPS = 5
ROUTE = (
    ("library_open", "All previews"),
    ("focus_move", "Landscapes"), ("focus_move", "Wildlife"),
    ("focus_move", "Fine Art"), ("focus_move", "Cities"),
    ("focus_move", "Landscapes"), ("focus_move", "All"),
    ("first_artwork", "Synthetic benchmark artwork 1"),
    *(("next_artwork", f"Synthetic benchmark artwork {i}") for i in (2, 3, 4)),
    *(("previous_artwork", f"Synthetic benchmark artwork {i}") for i in (3, 2, 1)),
    ("return_library", "All previews"),
)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def integer(value, low, high):
    return type(value) is int and low <= value <= high


def rows(data, reps):
    require(isinstance(data, list) and len(data) == len(ROUTE) * len(reps),
            "Missing, skipped or duplicate benchmark events")
    metrics = defaultdict(list)
    expected = ((rep, metric, target) for rep in reps for metric, target in ROUTE)
    for index, (row, (rep, metric, target)) in enumerate(zip(data, expected)):
        require(isinstance(row, dict) and set(row) == {"rep", "metric", "target", "ms"},
                f"Invalid sample fields at {index}")
        require(type(row["rep"]) is int and (row["rep"], row["metric"], row["target"]) == (rep, metric, target),
                f"Unexpected sample order or target at {index}")
        ms = row["ms"]
        require(type(ms) in (float, int) and math.isfinite(ms) and ms > 0,
                f"Invalid sample duration at {index}")
        metrics[metric].append(ms)
    return metrics


def summarize(data):
    require(isinstance(data, dict) and data.get("version") == 1 and
            data.get("build") == "debug-instrumented-emulator" and data.get("repetitions") == REPS,
            "Wrong report version, build or repetition count")
    fixture = data.get("fixture")
    require(isinstance(fixture, dict), "No fixture metadata")
    wanted = {"photos": 49, "distinctEncodedVariants": 6,
              "sourceWidth": 2560, "sourceHeight": 1440, "thumbnailWidth": 320, "thumbnailHeight": 180,
              "categoryCounts": {"landscapes": 10, "wildlife": 11, "cities": 12, "fine-art": 16}}
    require(all(fixture.get(k) == v for k, v in wanted.items()), "Unexpected fixture shape")
    hashes = fixture.get("variantSha256")
    require(isinstance(hashes, list) and len(hashes) == 6 and
            all(isinstance(h, str) and re.fullmatch(r"[a-f0-9]{64}", h) for h in hashes) and len(set(hashes)) == 6,
            "Invalid variant hash evidence")
    require(integer(fixture.get("fullJpegBytes"), 49, 49 * 3 * 1024 * 1024 - 1) and
            integer(fixture.get("thumbnailJpegBytes"), 49, 49 * 256 * 1024 - 1),
            "Invalid fixture encoded byte counts")
    viewport = data.get("viewport")
    require(isinstance(viewport, dict) and
            all(integer(viewport.get(k), 1, 16384) for k in ("widthPx", "heightPx", "densityDpi")),
            "Invalid viewport")
    rows(data.get("warmup"), [0])
    measured = rows(data.get("samples"), range(1, REPS + 1))

    frames = data.get("gfxinfoProcessWide")
    require(isinstance(frames, dict) and type(frames.get("available")) is bool,
            "Missing frame availability")
    if frames["available"]:
        require(integer(frames.get("frames"), 1, 10_000_000) and
                integer(frames.get("jankyFrames"), 0, frames["frames"]),
                "Invalid frame counters")
        for k in ("p50Ms", "p90Ms", "p95Ms", "p99Ms"):
            require(k not in frames or integer(frames[k], 0, 100_000), "Invalid frame percentile")
        frames = {**frames, "janky_pct": round(100 * frames["jankyFrames"] / frames["frames"], 2)}
    else:
        require(set(frames) == {"available"}, "Unavailable frame evidence has measurements")

    def distribution(values):
        ordered = sorted(values)
        return {"n": len(values), "median_ms": round(statistics.median(values), 3),
                "p95_nearest_rank_ms": round(ordered[math.ceil(.95 * len(values)) - 1], 3),
                "min_ms": round(ordered[0], 3), "max_ms": round(ordered[-1], 3)}

    result = {
        "version": 1,
        "build": data["build"],
        "measurement": "Wall-clock invocation/key dispatch through observed expected idle Compose semantics; includes test observer overhead. Not physical pixel presentation.",
        "frames_measurement": "Optional process-wide Android gfxinfo over measured repetitions, including activity/dialog frames; not attributed to individual transitions.",
        "fixture": fixture, "viewport": viewport,
        "repetitions": REPS, "warmup_samples": len(data["warmup"]), "samples": len(data["samples"]),
        "metrics": {k: distribution(v) for k, v in measured.items()},
        "gfxinfo_process_wide": frames,
    }

    if "libraryReadiness" in data:
        observations = data["libraryReadiness"]
        operations = ("library_open", "return_library")
        components = ("indexMs", "focusMs", "previewsMs")
        expected = [(rep, op) for rep in range(1, REPS + 1) for op in operations]
        require(isinstance(observations, list) and len(observations) == len(expected),
                "Missing or extra component readiness samples")
        distributions = {op: {component: [] for component in components} for op in operations}
        for row, (rep, op) in zip(observations, expected):
            require(isinstance(row, dict) and set(row) == {"rep", "operation", *components} and
                    type(row["rep"]) is int and (row["rep"], row["operation"]) == (rep, op),
                    "Unexpected component sample fields or order")
            for component in components:
                ms = row[component]
                require(type(ms) in (float, int) and math.isfinite(ms) and ms > 0,
                        "Invalid component readiness duration")
                distributions[op][component].append(ms)
        result["library_readiness"] = {
            op: {component: distribution(values) for component, values in metrics.items()}
            for op, metrics in distributions.items()
        }
        result["library_readiness_measurement"] = (
            "Separate five-repetition open/return workload: wall-clock input through first observed "
            "index semantics, target focus and all preview semantics. Milestones overlap and include "
            "query/layout overhead; they are not exclusive I/O or presentation phases."
        )

    if "memory" in data:
        memory_rows = data["memory"]
        fields = ("totalPssKb", "nativePssKb", "dalvikPssKb", "otherPssKb",
                  "nativeHeapAllocatedBytes", "javaHeapUsedBytes")
        require(isinstance(memory_rows, list) and len(memory_rows) == REPS,
                "Missing or extra settled memory samples")
        observed = {field: [] for field in fields}
        for rep, row in enumerate(memory_rows, 1):
            require(isinstance(row, dict) and set(row) == {"rep", *fields} and
                    type(row["rep"]) is int and row["rep"] == rep,
                    "Unexpected memory sample fields or order")
            for field in fields:
                require(integer(row[field], 1 if field == "totalPssKb" else 0, 2**40),
                        "Invalid settled memory value")
                observed[field].append(row[field])
        def memory_distribution(values):
            ordered = sorted(values)
            return {"n": len(values), "median": statistics.median(ordered),
                    "min": ordered[0], "max": ordered[-1]}
        result["memory"] = {field: memory_distribution(values) for field, values in observed.items()}
        result["memory_measurement"] = (
            "Process-wide Debug.MemoryInfo PSS and allocated heap after closing the gallery "
            "and reaching Compose idle, once per measured repetition; no forced GC. Kb and bytes "
            "are named in the fields. Not peak gallery or physical-TV memory."
        )

    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    try:
        # Generated reports are tiny. Bound accidental wrong-file input.
        if args.report.stat().st_size > 256 * 1024:
            raise ValueError("Report exceeds 256 KiB")
        result = summarize(json.loads(args.report.read_text(encoding="utf-8")))
    except (ValueError, OSError, UnicodeError) as exc:
        parser.exit(1, f"Invalid ambient benchmark: {exc}\n")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
