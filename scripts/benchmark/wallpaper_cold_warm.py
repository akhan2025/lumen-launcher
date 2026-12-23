"""Review synthetic first-selection vs subsequent wallpaper draw latency.

Read existing Home benchmark JSON only. No device access, no cache/IO
attribution, and no physical display presentation claim.
"""
import argparse
import json
import math
import re
import statistics
from pathlib import Path

PRESETS = ("gallery", "cinema", "essential")
VERSIONS = ("baseline", "candidate")
CHOICES = ("coast", "alpine", "coast", "alpine")
DEVICE_KEYS = ("avd", "sdk", "abi", "size", "density")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def positive(value):
    # The fixture exports milliseconds rounded to 0.001 and each observed
    # workload must finish within an adb command timeout. Reject numerically
    # absurd values rather than overflowing a ratio or pooling them.
    return type(value) in (int, float) and math.isfinite(value) and 0.001 <= value <= 120_000


def distribution(values):
    return {
        "n": len(values),
        "median_ms": statistics.median(values),
        "min_ms": min(values),
        "max_ms": max(values),
    }


def timing(record, repetitions):
    require(record["status"] == "complete", "wallpaper timing workload incomplete")
    samples = record["samples"]
    require(isinstance(samples, list) and len(samples) == repetitions,
            "missing or extra timing repetitions")
    first, subsequent, runs = [], [], []
    for index, sample in enumerate(samples, 1):
        draws = sample["wallpaper_draws"]
        require(isinstance(draws, list) and len(draws) == len(CHOICES),
                f"sample {index}: missing or extra draw observations")
        values = []
        for revision, (draw, choice) in enumerate(zip(draws, CHOICES), 1):
            require(type(draw["revision"]) is int and draw["revision"] == revision
                    and draw["choice"] == choice and positive(draw["request_to_first_draw_ms"]),
                    f"sample {index}: invalid choice, revision, order or duration")
            values.append(draw["request_to_first_draw_ms"])
        first.append(values[0])
        subsequent.extend(values[1:])
        runs.append({
            "sample": index,
            "first_selection_ms": values[0],
            "subsequent_selections_ms": values[1:],
            "subsequent": distribution(values[1:]),
        })
    all_draws = first + subsequent
    expected = len(CHOICES) * repetitions
    require(type(record["wallpaper_draws_expected"]) is int
            and type(record["wallpaper_draws_observed"]) is int
            and record["wallpaper_draws_expected"] == record["wallpaper_draws_observed"] == expected,
            "inconsistent expected/observed draw counts")
    for field, expected_value in (
        ("median_request_to_first_draw_ms", statistics.median(all_draws)),
        ("max_request_to_first_draw_ms", max(all_draws)),
    ):
        value = record[field]
        require(positive(value) and math.isclose(value, expected_value, rel_tol=1e-9, abs_tol=1e-7),
                "reported timing summary disagrees with raw observations")
    return {"samples": runs, "first_selection": distribution(first),
            "subsequent_selections": distribution(subsequent),
            "first_to_subsequent_median_ratio": statistics.median(first) / statistics.median(subsequent)}


def validate_identity(data, baseline_sha, candidate_sha):
    require(isinstance(data, dict), "expected JSON object")
    require(data.get("baseline_sha") == baseline_sha and data.get("candidate_sha") == candidate_sha,
            "source SHA pair differs from requested exact revisions")
    workload = data["workload"]
    repetitions = workload["repetitions"]
    require(type(repetitions) is int and 1 <= repetitions <= 1000,
            "invalid repetition count")
    require(type(workload["wallpaper_changes"]) is int and workload["wallpaper_changes"] == len(CHOICES)
            and workload["wallpaper_frame_runs_use_draw_observer"] is False
            and workload["wallpaper_timing_runs_separate"] is True,
            "expected separate observed wallpaper workload with four selections")
    device = data["device"]
    require(all(isinstance(device[key], str) and device[key].strip() for key in DEVICE_KEYS),
            "missing device configuration")
    require(device["avd"] == "lumen-benchmark", "unexpected benchmark fixture AVD")
    return repetitions, {key: device[key] for key in DEVICE_KEYS}


def median_delta(baseline, candidate):
    return 100 * (candidate / baseline - 1)


def review(reports, baseline_sha, candidate_sha, allow_aa=False):
    """Return complete or explicitly incomplete evidence; never pool partial reports."""
    require(all(isinstance(sha, str) and re.fullmatch(r"[a-f0-9]{40}", sha)
                for sha in (baseline_sha, candidate_sha)), "expected full lowercase Git SHAs")
    same_sha = baseline_sha == candidate_sha
    require(not same_sha or allow_aa, "same-SHA comparison requires explicit --allow-aa")
    require(isinstance(reports, list) and reports, "expected at least one report")
    result = {
        "baseline_sha": baseline_sha,
        "candidate_sha": candidate_sha,
        "comparison": "same-source A/A" if same_sha else "paired A/B",
        "measurement": "synthetic selection request to first Compose draw recording; not physical presentation",
        "notes": [
            "First selection is the first requested wallpaper change after fixture launch, not startup time.",
            "Subsequent selections are not proven cache hits. No decode, IO or GPU stage attribution.",
            "Pooled observations are descriptive, not independent trials or a statistical significance claim.",
            "Identical device configuration does not control host load or renderer variance.",
        ],
        "issues": [], "reports": [], "pooled": {},
    }
    device_identity = None
    seen = set()
    for index, data in enumerate(reports, 1):
        path = f"report {index}"
        entry = {"report": index, "versions": {}}
        result["reports"].append(entry)
        try:
            repetitions, device = validate_identity(data, baseline_sha, candidate_sha)
            canonical = json.dumps(data, sort_keys=True, allow_nan=False)
            require(canonical not in seen, "duplicate report, not an independent observation")
            seen.add(canonical)
            require(device_identity is None or device_identity == device,
                    "device configuration differs; cannot pool across configurations")
            device_identity = device
            entry["repetitions"] = repetitions
            entry["device"] = device
            order = data["layout_run_order"]
            expected_order = {(v, p) for v in VERSIONS for p in PRESETS}
            observed_order = [(x["version"], x["preset"]) for x in order]
            require(len(observed_order) == len(expected_order) and set(observed_order) == expected_order,
                    "missing, duplicate or invalid layout run order")
            entry["layout_run_order"] = observed_order
        except (ValueError, KeyError, TypeError, IndexError, AttributeError, OverflowError) as exc:
            result["issues"].append(f"{path}: {exc}")
            continue
        for version in VERSIONS:
            entry["versions"][version] = {}
            for preset in PRESETS:
                try:
                    record = data["versions"][version]["presets"][preset]["wallpaper_timing"]
                    entry["versions"][version][preset] = timing(record, repetitions)
                except (ValueError, KeyError, TypeError, IndexError, AttributeError, OverflowError) as exc:
                    result["issues"].append(f"{path}/{version}/{preset}: {exc}")
    result["status"] = "incomplete" if result["issues"] else "complete"
    if result["issues"]:
        return result
    for preset in PRESETS:
        cell = {}
        result["pooled"][preset] = cell
        for phase, key, sequence in (
            ("first_selection", "first_selection_ms", False),
            ("subsequent_selections", "subsequent_selections_ms", True),
        ):
            phase_result, deltas = {}, []
            for version in VERSIONS:
                values = []
                for entry in result["reports"]:
                    for sample in entry["versions"][version][preset]["samples"]:
                        values.extend(sample[key] if sequence else [sample[key]])
                phase_result[version] = distribution(values)
            for entry in result["reports"]:
                a = entry["versions"]["baseline"][preset][phase]["median_ms"]
                b = entry["versions"]["candidate"][preset][phase]["median_ms"]
                deltas.append(median_delta(a, b))
            phase_result["per_report_candidate_minus_baseline_pct"] = deltas
            phase_result["paired_median_delta_pct_range"] = [min(deltas), max(deltas)]
            phase_result["pooled_candidate_minus_baseline_pct"] = median_delta(
                phase_result["baseline"]["median_ms"], phase_result["candidate"]["median_ms"])
            cell[phase] = phase_result
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reports", nargs="+", type=Path)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--candidate-sha", required=True)
    parser.add_argument("--allow-aa", action="store_true",
                        help="explicitly allow same-source descriptive noise-floor comparisons")
    args = parser.parse_args()
    try:
        reports = [json.loads(path.read_text()) for path in args.reports]
        result = review(reports, args.baseline_sha, args.candidate_sha, args.allow_aa)
    except (ValueError, OSError) as exc:
        result = {"status": "incomplete", "issues": [str(exc)], "pooled": {}}
    print(json.dumps(result, indent=2, allow_nan=False))
    return 0 if result["status"] == "complete" else 2


if __name__ == "__main__":
    raise SystemExit(main())
