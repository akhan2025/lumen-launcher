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
REVERSE_RUN_ORDER = ("candidate-1", "baseline-1", "baseline-2", "candidate-2")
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


def compare(raw, baseline_sha, candidate_sha, run_order=RUN_ORDER):
    require(all(re.fullmatch(r"[a-f0-9]{40}", sha or "") for sha in (baseline_sha, candidate_sha))
            and baseline_sha != candidate_sha, "Expected distinct full Git revisions")
    require(run_order in (RUN_ORDER, REVERSE_RUN_ORDER), "Invalid paired order")
    require(set(raw) == set(run_order), "Expected exactly four paired runs")
    reports = {run: summarize(raw[run]) for run in run_order}
    first = reports[run_order[0]]
    for run, report in reports.items():
        require(report["build"] == first["build"] and report["fixture"] == first["fixture"]
                and report["viewport"] == VIEWPORT, f"Unmatched fixture, build or viewport: {run}")
        require("library_readiness" in report and "memory" in report,
                f"Missing component or memory measurements: {run}")
    metric_names = first["metrics"]
    metrics = {}
    for metric in metric_names:
        stats = {}
        for version in ("baseline", "candidate"):
            run_ids = [name for name in run_order if name.startswith(version)]
            values = [sample["ms"] for run in run_ids for sample in raw[run]["samples"] if sample["metric"] == metric]
            stats[version] = {
                **distribution(values),
                "run_medians_ms": [reports[run]["metrics"][metric]["median_ms"] for run in run_ids],
            }
        base, candidate = (stats[v]["median_ms"] for v in ("baseline", "candidate"))
        stats["candidate_minus_baseline_ms"] = round(candidate - base, 3)
        stats["median_change_pct"] = round(100 * (candidate - base) / base, 2) if base > 0 else None
        metrics[metric] = stats
    # These separately measured readiness milestones overlap. Aggregate
    # descriptively but retain each run's medians and never subtract one
    # milestone from another to invent exclusive scan or decode times.
    readiness = {}
    for operation in ("library_open", "return_library"):
        readiness[operation] = {}
        for component in ("indexMs", "focusMs", "previewsMs"):
            readiness[operation][component] = {
                v: distribution([row[component] for run in run_order if run.startswith(v)
                                 for row in raw[run]["libraryReadiness"] if row["operation"] == operation])
                for v in ("baseline", "candidate")
            }
    memory = {}
    for field in first["memory"]:
        memory[field] = {}
        for v in ("baseline", "candidate"):
            values = [row[field] for run in run_order if run.startswith(v) for row in raw[run]["memory"]]
            memory[field][v] = {"n": len(values), "median": statistics.median(values),
                                "min": min(values), "max": max(values)}
    return {
        "version": 1, "baseline_sha": baseline_sha, "candidate_sha": candidate_sha,
        "run_order": run_order, "build": first["build"], "viewport": VIEWPORT,
        "fixture": first["fixture"], "measured_events_per_revision": 150,
        "measurement": first["measurement"],
        "comparability": "Two fresh app installations per revision on one disposable TV emulator, AB/BA. Same instrumentation harness. Warmups excluded; pooled descriptive latency distributions, plus individual run medians. Frames retained per run, not pooled or attributed to a specific interaction; settled memory distributions and readiness milestones are separately descriptive. Not physical TV timings.",
        "metrics": metrics, "library_readiness": readiness, "memory": memory, "runs": reports,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--candidate-sha", required=True)
    parser.add_argument("--order", choices=("baseline-first", "candidate-first"), default="baseline-first")
    args = parser.parse_args()
    run_order = REVERSE_RUN_ORDER if args.order == "candidate-first" else RUN_ORDER
    try:
        raw = {}
        for run in run_order:
            path = args.directory / f"{run}.json"
            require(path.stat().st_size <= 256 * 1024, f"Report too large: {run}")
            raw[run] = json.loads(path.read_text(encoding="utf-8"))
        print(json.dumps(compare(raw, args.baseline_sha, args.candidate_sha, run_order), indent=2))
    except (ValueError, OSError, UnicodeError) as exc:
        parser.exit(1, f"Invalid ambient comparison: {exc}\n")


if __name__ == "__main__":
    main()
