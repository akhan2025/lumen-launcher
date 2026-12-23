"""Review a synthetic wall-clock ambient manual-playback soak.

This is descriptive process-wide memory/CPU and UI-semantics readiness evidence,
not a heap attribution, decode timer, hardware thermals or real presentation.
"""
import argparse
import json
import math
import statistics
from pathlib import Path


def require(condition, message):
    if not condition:
        raise ValueError(message)


def integer(value, minimum=0):
    return type(value) is int and value >= minimum


def review(data):
    require(isinstance(data, dict) and data.get("version") == 1, "unsupported report")
    require(data.get("status") == "complete", "incomplete test report")
    require(data.get("build") == "debug-instrumented-emulator"
            and data.get("workload") == "manual-directional-playback",
            "unexpected workload or build")
    duration = data["durationSeconds"]
    require(type(duration) is int and duration in (60, 1800, 3600)
            and data["stepIntervalSeconds"] == 15
            and data["stepsExpected"] == duration // 15, "invalid duration or cadence")
    expected = duration // 15
    fixture = data["fixture"]
    require(fixture["photos"] == 49 and fixture["distinctEncodedVariants"] == 6
            and fixture["sourceWidth"] == 2560 and fixture["sourceHeight"] == 1440,
            "unexpected synthetic fixture")
    require(len(data["steps"]) == expected, "missing or extra directional steps")
    elapsed, index, times = -1, 0, []
    for i, step in enumerate(data["steps"], 1):
        backwards = i % 5 == 0
        index = (index + (-1 if backwards else 1)) % 49
        require(step["step"] == i and step["index"] == index
                and step["direction"] == ("previous" if backwards else "next"),
                "wrong directional target or ordinal")
        t = step["elapsedMs"]
        require(integer(t, i * 15_000) and t > elapsed, "wall-clock cadence not established")
        elapsed = t
        delay = step["requestToReadyMs"]
        require(type(delay) in (float, int) and math.isfinite(delay) and 0 < delay <= 30_000,
                "invalid request-to-ready value")
        times.append(delay)
    wanted = [("warmup", 0)] + [("playback", s) for s in range(4, expected + 1, 4)] + [
        ("library", expected), ("gallery_closed", expected)]
    checkpoints = data["checkpoints"]
    require([(x["phase"], x["step"]) for x in checkpoints] == wanted,
            "invalid or missing memory checkpoints")
    elapsed, cpu = -1, -1
    for cp in checkpoints:
        require(integer(cp["elapsedMs"]) and cp["elapsedMs"] > elapsed,
                "nonmonotonic checkpoint time")
        require(integer(cp["processCpuMs"]) and cp["processCpuMs"] >= cpu,
                "nonmonotonic CPU counter")
        require(integer(cp["totalPssKib"], 1), "invalid total PSS")
        for key in ("nativePssKib", "dalvikPssKib", "javaHeapUsedBytes", "nativeHeapAllocatedBytes"):
            require(integer(cp[key]), f"invalid {key}")
        if cp["step"]:
            require(cp["elapsedMs"] >= data["steps"][cp["step"] - 1]["elapsedMs"],
                    "checkpoint predates completed step")
        elapsed, cpu = cp["elapsedMs"], cp["processCpuMs"]
    active = checkpoints[:-2]
    first, last = active[0], active[-1]
    pss = [x["totalPssKib"] for x in active]
    ms = last["elapsedMs"] - first["elapsedMs"]
    require(ms > 0 and last["elapsedMs"] >= duration * 1000, "duration not completed")
    return {
        "status": "complete", "durationSeconds": duration, "steps": expected,
        "interpretation": "manual paused-exhibit directional soak, synthetic debug emulator; descriptive, not actual TV performance or automatic timer proof",
        "requestToReadyMs": {"median": statistics.median(times), "min": min(times), "max": max(times)},
        "activePssKib": {"warmup": pss[0], "last": pss[-1], "min": min(pss), "max": max(pss),
                         "lastMinusWarmup": pss[-1] - pss[0]},
        "returnPssKib": {cp["phase"]: cp["totalPssKib"] for cp in checkpoints[-2:]},
        "activeMeanProcessCpuCoreEquivalentPct": 100 * (last["processCpuMs"] - first["processCpuMs"]) / ms,
        "checkpoints": checkpoints,
        "gfxinfoProcessWide": data.get("gfxinfoProcessWide", {"available": False}),
        "limits": ["PSS and CPU are process-wide including instrumentation; no hard budget from one run.",
                   "Ready means expected Compose semantics plus focused gallery surface, not pixel presentation or decode time.",
                   "Manual exercise only; foreground/background, automatic rotation, corrupt art, and release build comparisons are follow-ups."],
    }


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("report", type=Path)
    args = cli.parse_args()
    try:
        report = review(json.loads(args.report.read_text()))
    except (ValueError, TypeError, KeyError, AttributeError, OSError, IndexError, OverflowError) as exc:
        print(json.dumps({"status": "incomplete", "reason": str(exc)}))
        return 1
    print(json.dumps(report, indent=2, allow_nan=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
