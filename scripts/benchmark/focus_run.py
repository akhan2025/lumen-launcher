"""Measure settled synthetic D-pad transitions on an explicitly named emulator.

Run only with two fresh identical-key disposable archives prepared using
prepare.py --focus-timing. Never combine these draws with regular HWUI p95.
"""
import argparse
import json
import re
import time
from pathlib import Path
from focus_timing import expected_route, parse_focus_timing, summarize_focus_timing
from run import Bench, FIXTURE, PKG, benchmark_schedule

REPS = 3

def timing_run(bench, preset):
    bench.favorites(preset, observe_focus=True, observe_focus_timing=True)
    if bench.fixture_focus() != ["Bench App 01"]:
        raise RuntimeError("Initial fixture focus did not match expected route")
    before = bench.shell("pidof", PKG).strip()
    if not re.fullmatch(r"\d+", before):
        raise RuntimeError("Expected exactly one synthetic fixture process")
    # prepare.py declares the fixture singleTop; verify the arm intent did
    # not recreate the process or move focus before collecting any keys.
    bench.shell("am", "start", "-n", FIXTURE, "--ez", "arm_focus_timing", "true")
    time.sleep(.5)
    if bench.shell("pidof", PKG).strip() != before or bench.fixture_focus() != ["Bench App 01"]:
        raise RuntimeError("Arm intent changed synthetic fixture process or focus")
    # Spaced events deliberately separate user-to-outline latency from held
    # key repeat/coalescing. No shell interaction between route events.
    bench.keys([key for key, _, _ in expected_route(preset)], .8)
    time.sleep(1)
    pid = bench.shell("pidof", PKG).strip()
    if pid != before:
        raise RuntimeError("Synthetic fixture process changed during timing route")
    log = bench.adb("logcat", "--pid", pid, "-d", "-v", "brief", "-s", "LumenFocusTiming:I", "*:S")
    result = parse_focus_timing(log, preset)
    if bench.fixture_focus() != ["Bench App 01"]:
        result["status"] = "incomplete"
        result["issues"].append("Route did not restore initial focus")
    return result

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial", required=True)
    p.add_argument("--avd", required=True)
    p.add_argument("--baseline", required=True, type=Path)
    p.add_argument("--candidate", required=True, type=Path)
    p.add_argument("--baseline-sha", required=True)
    p.add_argument("--candidate-sha", required=True)
    p.add_argument("--output", required=True, type=Path)
    p.add_argument("--reverse", action="store_true")
    a = p.parse_args()
    for sha in (a.baseline_sha, a.candidate_sha):
        if not re.fullmatch(r"[a-f0-9]{40}", sha):
            raise ValueError("Require exact source SHAs")
    b = Bench(a.serial, a.avd)
    schedule = benchmark_schedule(True)
    if a.reverse:
        schedule = [item for index in range(0, len(schedule), 2)
                    for item in reversed(schedule[index:index+2])]
    report = {"baseline_sha": a.baseline_sha, "candidate_sha": a.candidate_sha,
              "status": "partial", "measurement": "Activity dispatch to FocusTile focus gain and first subsequent focused outline Compose draw; not physical presentation",
              "device": {"avd": a.avd, "sdk": b.shell("getprop", "ro.build.version.sdk").strip(),
                         "abi": b.shell("getprop", "ro.product.cpu.abi").strip(),
                         "size": b.shell("wm", "size").strip(),
                         "density": b.shell("wm", "density").strip()},
              "repetitions": REPS, "key_pause_seconds": .8,
              "layout_run_order": schedule, "versions": {"baseline": {}, "candidate": {}}}
    a.output.parent.mkdir(parents=True, exist_ok=True)
    def save():
        a.output.write_text(json.dumps(report, indent=2) + "\n")
    save()
    for version, preset in schedule:
        print(f"Timing {version}/{preset}", flush=True)
        b.install(getattr(a, version))
        # Same fixture warmup before collecting each group; new process for
        # each measured run, never reuse timing events across runs.
        b.favorites(preset)
        runs = []
        for _ in range(REPS):
            runs.append(timing_run(b, preset))
            report["versions"][version][preset] = summarize_focus_timing(runs)
            save()
    complete = all(v["status"] == "complete" for group in report["versions"].values()
                   for v in group.values())
    report["status"] = "complete" if complete else "incomplete"
    save()
    print(json.dumps(report, indent=2), flush=True)
    if not complete:
        raise SystemExit("Incomplete/mismatched focus transitions; review JSON, no latency claim")

if __name__ == "__main__":
    main()
