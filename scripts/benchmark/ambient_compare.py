"""Compare two revisions using four complete, alternately ordered native runs.

No device access. Raw reports must be from the same harness/fixture and
viewport. Differences are descriptive emulator evidence, not a speed gate.
"""
import argparse
import json
import math
import re
import statistics
from pathlib import Path

from ambient_report import summarize, require

RUN_ORDER = ("baseline-1", "candidate-1", "candidate-2", "baseline-2")
VIEWPORT = {"widthPx": 1920, "heightPx": 1080, "densityDpi": 320}


def distribution(values):
    ordered = sorted(values)
    return {
        "n": len(values),
        "median_ms": round(statistics.median(values), 3),
        "p95_nearest_rank_ms": round(ordered[math.ceil(.95 * len(values)) - 1], 3),
        "min_ms": round(ordered[0], 3),
        "max_ms": round(ordered[-1], 3),
    }


def compare(raw, baseline_sha, candidate_sha):
    require(all(re.fullmatch(r"[a-f0-9]{40}", sha or "") for sha in (baseline_sha, candidate_sha))
            and baseline_sha != candidate_sha, "Expected distinct full Git revisions")
    require(set(raw) == set(RUN_ORDER), "Expected exactly four paired runs")
    reports = {run: summarize(raw[run]) for run in RUN_ORDER}
    first = reports[RUN_ORDER[0]]
    for run, report in reports.items():
        require(report["build"] == first["build"] and report["fixture"] == first["fixture"]
                and report["viewport"] == VIEWPORT, f"Unmatched fixture, build or viewport: {run}")
    metric_names = first["metrics"]
    metrics = {}
    for metric in metric_names:
        stats = {}
        for version in ("baseline", "candidate"):
            run_ids = [name for name in RUN_ORDER if name.startswith(version)]
            values = [sample["ms"] for run in run_ids for sample in raw[run]["samples"] if sample["metric"] == metric]
            stats[version] = {
                **distribution(values),
                "run_medians_ms": [reports[run]["metrics"][metric]["median_ms"] for run in run_ids],
            }
        base, candidate = (stats[v]["median_ms"] for v in ("baseline", "candidate"))
        stats["candidate_minus_baseline_ms"] = round(candidate - base, 3)
        stats["median_change_pct"] = round(100 * (candidate - base) / base, 2) if base > 0 else None
        metrics[metric] = stats
    return {
        "version": 1, "baseline_sha": baseline_sha, "candidate_sha": candidate_sha,
        "run_order": RUN_ORDER, "build": first["build"], "viewport": VIEWPORT,
        "fixture": first["fixture"], "measured_events_per_revision": 150,
        "measurement": first["measurement"],
        "comparability": "Two fresh app installations per revision on one disposable TV emulator, AB/BA. Same instrumentation harness. Warmups excluded; pooled descriptive latency distributions, plus individual run medians. Process-wide frames and memory retained per run, not pooled or attributed to a specific interaction. Not physical TV timings.",
        "metrics": metrics, "runs": reports,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--candidate-sha", required=True)
    args = parser.parse_args()
    try:
        raw = {}
        for run in RUN_ORDER:
            path = args.directory / f"{run}.json"
            require(path.stat().st_size <= 256 * 1024, f"Report too large: {run}")
            raw[run] = json.loads(path.read_text(encoding="utf-8"))
        print(json.dumps(compare(raw, args.baseline_sha, args.candidate_sha), indent=2))
    except (ValueError, OSError, UnicodeError) as exc:
        parser.exit(1, f"Invalid ambient comparison: {exc}\n")


if __name__ == "__main__":
    main()
