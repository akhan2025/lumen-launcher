"""Review one matched Home emulator results.json without device access.

Thresholds are advisory. Partial/malformed summaries are never promoted
to completed measurements. These timings are not screen-presentation times.
"""
import argparse
import json
import math
import re
import statistics
from pathlib import Path

PRESETS = ("gallery", "cinema", "essential")
VERSIONS = ("baseline", "candidate")
KINDS = ("horizontal", "vertical", "wallpaper", "wallpaper_timing")
REPS, COLD_REPS, CHANGES = 3, 5, 4
WORKLOAD = {"horizontal_keys": 32, "vertical_keys": 20, "wallpaper_changes": CHANGES,
            "repetitions": REPS, "cold_launch_repetitions": COLD_REPS,
            "wallpaper_frame_runs_use_draw_observer": False,
            "wallpaper_timing_runs_separate": True}
P95_THRESHOLD, PSS_THRESHOLD = 10, 5


def require(condition, message):
    if not condition:
        raise ValueError(message)


def positive(value):
    return type(value) in (int, float) and math.isfinite(value) and value > 0


def same_number(value, expected):
    return positive(value) and math.isclose(value, expected, abs_tol=1e-7, rel_tol=1e-9)


def startup(record):
    samples = record["samples_ms"]
    require(isinstance(samples, list) and len(samples) == COLD_REPS and all(map(positive, samples)),
            "missing/invalid startup samples")
    median = statistics.median(samples)
    require(all(same_number(record[key], val) for key, val in
                (("median_ms", median), ("min_ms", min(samples)), ("max_ms", max(samples)))),
            "startup summary inconsistent with samples")
    return median


def preflight(record, preset):
    require(record["horizontal_focus_verified"] is True, "horizontal focus not verified")
    source = record["horizontal_focus_source"]
    require(source in ("fixture_focus_probe", "accessibility"), "unsupported focus evidence")
    labels = ("Bench App 01", "Bench App 02",
              "Bench App 11" if preset == "cinema" else "Scene: Matterhorn at twilight")
    observed = []
    for step, expected in zip(("initial", "right", "two_down"), labels):
        item = record[step]
        require(item["app_visible"] is True, f"{step}: fixture not visible")
        require(type(item["program_visible"]) is bool, f"{step}: missing visibility evidence")
        focus = item["fixture_focus"] if source == "fixture_focus_probe" else item["focus"]
        require(focus == [expected], f"{step}: expected exactly {expected!r}, found {focus!r}")
        observed.append(focus[0])
    require(observed[0] != observed[1], "Right did not move focus")
    return {"source": source, "labels": dict(zip(("initial", "right", "two_down"), observed))}


def workload(record, kind):
    require(record["status"] == "complete", "workload not complete")
    samples = record["samples"]
    require(isinstance(samples, list) and len(samples) == REPS, "missing/partial workload samples")
    p95, pss, draws = [], [], []
    for run in samples:
        value, memory = run["p95_ms"], run["pss_kib_after"]
        require(positive(value) and positive(memory), "invalid p95/PSS sample")
        p95.append(value)
        pss.append(memory)
        if kind == "wallpaper_timing":
            seen = run["wallpaper_draws"]
            require(isinstance(seen, list) and len(seen) == CHANGES,
                    "missing/duplicate wallpaper draw observations")
            for index, draw in enumerate(seen):
                require(type(draw["revision"]) is int and draw["revision"] == index + 1 and
                        draw["choice"] == ("coast", "alpine")[index % 2] and
                        positive(draw["request_to_first_draw_ms"]),
                        "invalid wallpaper choice, revision or draw duration")
                draws.append(draw["request_to_first_draw_ms"])
        else:
            require("wallpaper_draws" not in run, "draw observer mixed into primary frame samples")
    median = statistics.median(p95)
    require(all(same_number(record[key], val) for key, val in
                (("median_run_p95_ms", median), ("min_run_p95_ms", min(p95)), ("max_run_p95_ms", max(p95)))),
            "p95 summary inconsistent with samples")
    result = {"p95_ms": median, "pss_kib": statistics.median(pss), "pss_samples": pss}
    if kind == "wallpaper_timing":
        require(type(record["wallpaper_draws_expected"]) is int and
                type(record["wallpaper_draws_observed"]) is int and
                record["wallpaper_draws_expected"] == record["wallpaper_draws_observed"] == len(draws) == REPS * CHANGES,
                "wallpaper draw counts not complete")
        draw_median = statistics.median(draws)
        require(same_number(record["median_request_to_first_draw_ms"], draw_median) and
                same_number(record["max_request_to_first_draw_ms"], max(draws)),
                "wallpaper draw summary inconsistent")
        result.update(draw_count=len(draws), request_to_first_draw_ms=draw_median)
    return result


def compare(data, baseline_sha, candidate_sha):
    require(isinstance(data, dict), "expected JSON object")
    require(all(re.fullmatch(r"[a-f0-9]{40}", sha or "") for sha in (baseline_sha, candidate_sha)) and
            baseline_sha != candidate_sha, "expected two distinct full lowercase Git SHAs")
    require(data.get("baseline_sha") == baseline_sha and data.get("candidate_sha") == candidate_sha,
            "report revision identity does not match expected SHAs")
    issues, advisory, deltas, focus, draws = [], [], {}, {}, {}
    values = {version: {} for version in VERSIONS}

    def check(path, action):
        try:
            return action()
        except (ValueError, KeyError, TypeError, IndexError, AttributeError) as exc:
            issues.append(f"{path}: {exc}")
            return None

    device = data.get("device")
    if not isinstance(device, dict) or not all(isinstance(device.get(k), str) and device[k].strip()
                                               for k in ("avd", "sdk", "abi", "size", "density")):
        issues.append("device: missing emulator metadata")
    metadata = data.get("workload", {})
    if not isinstance(metadata, dict) or any(type(metadata.get(k)) is not type(v) or metadata[k] != v
                                              for k, v in WORKLOAD.items()):
        issues.append("workload: expected matched key/fixture counts and separate observer-free frame runs")
    expected_order = [{"version": version, "preset": preset} for preset, order in
                      zip(PRESETS, (VERSIONS, VERSIONS[::-1], VERSIONS)) for version in order]
    if data.get("layout_run_order") != expected_order:
        issues.append("layout_run_order: expected all three adjacent baseline/candidate layout pairs")

    def compile_success(record):
        require(record["art_compile"] == "Success", "ART compile not confirmed")
        return True

    for version in VERSIONS:
        def current():
            return data["versions"][version]
        compiled = check(version + ".art_compile", lambda: compile_success(current()))
        main = check(version + ".main_cold_start", lambda: startup(current()["main_cold_start"]))
        if compiled and main is not None:
            values[version]["main_cold_start_ms"] = main
        for preset in PRESETS:
            path = f"{version}.{preset}"

            def layout():
                return current()["presets"][preset]

            compiled = check(path + ".art_compile", lambda: compile_success(layout()))
            validated_focus = check(path + ".preflight", lambda: preflight(layout()["preflight"], preset))
            if validated_focus is not None:
                focus[path] = validated_focus
            initial = check(path + ".fixture_cold_start", lambda: startup(layout()["fixture_cold_start"]))
            if compiled and validated_focus and initial is not None:
                values[version][f"{preset}.fixture_cold_start_ms"] = initial
            completed = {}
            for kind in KINDS:
                item = check(path + "." + kind, lambda: workload(layout()[kind], kind))
                if item is None:
                    continue
                if kind == "wallpaper_timing":
                    draws[path] = {"expected": REPS * CHANGES, "observed": item["draw_count"]}
                completed[kind] = item
                if not (compiled and validated_focus):
                    continue
                for key in ("p95_ms", "pss_kib", "request_to_first_draw_ms"):
                    if key in item:
                        values[version][f"{preset}.{kind}.{key}"] = item[key]
            for field, kinds in (("median_navigation_pss_mib", ("horizontal", "vertical")),
                                  ("median_workload_pss_mib", ("horizontal", "vertical", "wallpaper"))):
                if all(kind in completed for kind in kinds):
                    median = round(statistics.median(
                        mem for kind in kinds for mem in completed[kind]["pss_samples"]) / 1024, 2)
                    checked = check(path + "." + field, lambda: require(
                        same_number(layout()[field], median), "PSS summary inconsistent with samples") or median)
                    if checked is not None and compiled and validated_focus:
                        values[version][f"{preset}.{field}"] = checked

    for key in sorted(values["baseline"].keys() & values["candidate"].keys()):
        base, candidate = (values[version][key] for version in VERSIONS)
        delta = 100 * (candidate - base) / base
        deltas[key] = {"baseline": base, "candidate": candidate, "change_pct": round(delta, 2)}
        threshold = P95_THRESHOLD if key.endswith(".p95_ms") else PSS_THRESHOLD if (
            key.endswith(".pss_kib") or key.endswith("_pss_mib")) else None
        if threshold is not None and delta > threshold + 1e-9:
            advisory.append({"metric": key, "change_pct": round(delta, 2), "threshold_pct": threshold})

    return {"baseline_sha": baseline_sha, "candidate_sha": candidate_sha,
            "status": "incomplete" if issues else "complete",
            "interpretation": "Descriptive optimized emulator timings; relative regressions are advisory, not merge gates. "
                              "Request-to-first-draw observes app drawing, not physical screen presentation.",
            "thresholds_pct": {"p95": P95_THRESHOLD, "pss": PSS_THRESHOLD},
            "evidence_issues": issues, "focus": focus, "wallpaper_draws": draws,
            "comparisons": deltas, "advisories": advisory}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--candidate-sha", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(compare(json.loads(args.results.read_text()), args.baseline_sha, args.candidate_sha),
                         indent=2, allow_nan=False))
    except (ValueError, OSError) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
