"""Run archive-only stage timing on a verified, sole disposable TV emulator."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "benchmark"))
from run import Bench, FIXTURE, PKG
from wallpaper_stages import CHOICES, TAG, parse_stages

AVD = "lumen-wallpaper-stages"
SERIAL = "emulator-5560"
REPEATS = 3


def sole_emulator_devices():
    listed = subprocess.run(["adb", "devices"], capture_output=True, text=True,
                            check=True, timeout=15).stdout.splitlines()
    devices = [ln.split() for ln in listed[1:] if ln.strip()]
    if devices != [[SERIAL, "device"]]:
        raise RuntimeError("Require exactly one dedicated disposable emulator")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9a-f]{40}", args.sha):
        raise ValueError("Require exact Git commit SHA")
    sole_emulator_devices()
    b = Bench(SERIAL, AVD)
    report = {
        "sha": args.sha,
        "device": {"avd": AVD, "sdk": b.shell("getprop", "ro.build.version.sdk").strip(),
                   "abi": b.shell("getprop", "ro.product.cpu.abi").strip(),
                   "size": b.shell("wm", "size").strip(), "density": b.shell("wm", "density").strip()},
        "instrumentation": "synthetic archive only; CPU-side timing, not GPU presentation",
        "wallpaper_choices": list(CHOICES), "repetitions": REPEATS, "samples": [], "status": "partial",
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    def save():
        args.output.write_text(json.dumps(report, indent=2) + "\n")
    save()
    for preset in ("cinema", "essential", "gallery"):
        sole_emulator_devices()
        report["art_compile"] = b.install(args.apk)
        for repeat in range(1, REPEATS + 1):
            b.favorites(preset, observe_wallpaper_draw=True)
            pid = b.shell("pidof", PKG).strip()
            if not re.fullmatch(r"\d+", pid):
                raise RuntimeError("Expected one fixture process")
            # No global logs, no real wallpaper imports. Same selection order
            # and cadence as the separate existing request-to-draw workload.
            for choice in CHOICES:
                b.shell("am", "start", "-n", FIXTURE, "--es", "wallpaper", choice)
                time.sleep(1.15)
            time.sleep(1)
            if b.shell("pidof", PKG).strip() != pid:
                raise RuntimeError("Fixture process restarted")
            log = b.adb("logcat", "--pid", pid, "-d", "-v", "brief", "-s", TAG + ":I", "*:S")
            report["samples"].append({"preset": preset, "repeat": repeat, "draws": parse_stages(log)})
            save()
            print(f"Validated {preset} run {repeat}", flush=True)
    report["status"] = "complete"
    report["untimed_launch_retries"] = b.untimed_launch_retries
    save()


if __name__ == "__main__":
    main()
