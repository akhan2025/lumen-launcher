"""Measure only an explicitly named disposable emulator. No physical TV commands."""
import argparse
import json
import re
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "app.lumen.tv"
MAIN = PKG + "/.MainActivity"
FIXTURE = PKG + "/.BenchmarkActivity"
REPS = 3
COLD_REPS = 5

def parse_start(output):
    if not re.search(r"^Status: ok\s*$", output, re.M):
        raise ValueError("Activity did not launch: " + output)
    match = re.search(r"^TotalTime:\s*(\d+)", output, re.M)
    if not match or int(match[1]) <= 0:
        raise ValueError("Missing positive TotalTime: " + output)
    return int(match[1])

def parse_gfx(output):
    def number(pattern):
        match = re.search(pattern, output, re.M)
        if not match:
            raise ValueError("Missing gfxinfo statistic: " + pattern)
        return int(match[1])
    total = number(r"^Total frames rendered:\s*(\d+)")
    janky = number(r"^Janky frames:\s*(\d+)")
    if total <= 0 or janky > total:
        raise ValueError("No valid rendered frames")
    return {"frames": total, "janky": janky,
            **{f"p{p}_ms": number(rf"^{p}th percentile:\s*(\d+)ms") for p in (50, 90, 95, 99)}}

def parse_pss(output):
    match = re.search(r"TOTAL PSS:\s*(\d+)", output) or re.search(r"^\s*TOTAL\s+(\d+)", output, re.M)
    if not match:
        raise ValueError("Missing process PSS")
    return int(match[1])

def parse_wallpaper_draws(log):
    """Only expected fixture revisions are accepted; no physical-present claim."""
    matches = re.findall(r"wallpaper choice=(alpine|coast) revision=(\d+) request_to_draw_ns=(\d+)", log)
    expected = {1: "coast", 2: "alpine", 3: "coast", 4: "alpine"}
    result = {}
    for choice, revision, ns in matches:
        revision, ns = int(revision), int(ns)
        if expected.get(revision) != choice or ns <= 0:
            continue
        if revision in result:  # ambiguous duplicates are not valid latency samples
            raise ValueError("Duplicate fixture wallpaper draw revision")
        result[revision] = {"revision": revision, "choice": choice,
                            "request_to_first_draw_ms": round(ns / 1e6, 3)}
    return [result[i] for i in sorted(result)]

def summarize(samples):
    frames = sum(s["frames"] for s in samples)
    janky = sum(s["janky"] for s in samples)
    summary = {"frames": frames, "janky": janky, "jank_pct": round(100*janky/frames, 2),
            **{f"median_run_p{p}_ms": statistics.median(s[f"p{p}_ms"] for s in samples) for p in (50, 90, 95, 99)},
            "samples": samples}
    if any("wallpaper_draws" in s for s in samples):
        draws = [d["request_to_first_draw_ms"] for s in samples for d in s.get("wallpaper_draws", [])]
        summary["wallpaper_draws_expected"] = 4 * len(samples)
        summary["wallpaper_draws_observed"] = len(draws)
        if draws:
            summary["median_request_to_first_draw_ms"] = statistics.median(draws)
            summary["max_request_to_first_draw_ms"] = max(draws)
    return summary

class Bench:
    def __init__(self, serial, avd):
        if not re.fullmatch(r"emulator-\d+", serial):
            raise ValueError("Refusing non-emulator serial")
        self.serial = serial
        self.avd = avd
        self.untimed_launch_retries = 0
        if avd not in self.adb("emu", "avd", "name").splitlines():
            raise RuntimeError("Unexpected emulator name")
        if not any(self.shell("getprop", prop).strip() == "1" for prop in ("ro.kernel.qemu", "ro.boot.qemu")):
            raise RuntimeError("Not a verified virtual device")

    def adb(self, *args, timeout=120):
        return subprocess.run(["adb", "-s", self.serial, *args], check=True,
                              capture_output=True, text=True, timeout=timeout).stdout.replace("\r", "")

    def shell(self, *args, timeout=120):
        return self.adb("shell", *args, timeout=timeout)

    def install(self, apk):
        self.adb("install", "-r", str(apk))
        if "Success" not in self.shell("pm", "clear", PKG):
            raise RuntimeError("Unable to clear disposable app data")
        compilation = self.shell("cmd", "package", "compile", "-m", "speed", "-f", PKG)
        if "Success" not in compilation:
            raise RuntimeError("ART speed compilation failed: " + compilation)
        return compilation.strip()

    def launch(self, component, preset=None):
        args = ["am", "start", "-W", "-n", component]
        if preset:
            args += ["--es", "preset", preset]
        for attempt in range(3):
            self.shell("am", "force-stop", PKG)
            time.sleep(.6)
            output = self.shell(*args)
            try:
                return parse_start(output)
            except ValueError:
                # Android may acknowledge an Activity launch without reporting
                # launch timing. Never count it as zero or a successful sample.
                if (attempt == 2 or "Status: ok" not in output
                        or "LaunchState: UNKNOWN" not in output or "TotalTime:" in output):
                    raise
                self.untimed_launch_retries += 1
                print(f"  untimed Activity launch; retrying ({attempt + 1}/2)", flush=True)
                time.sleep(1)
        raise AssertionError("Unreachable")

    def cold(self, component, preset=None):
        self.launch(component, preset)  # warm filesystem / seed fixture before samples
        time.sleep(2)
        samples = []
        for _ in range(COLD_REPS):
            samples.append(self.launch(component, preset))
            time.sleep(1.5)
        return {"samples_ms": samples, "median_ms": statistics.median(samples),
                "min_ms": min(samples), "max_ms": max(samples)}

    def keys(self, keys, pause=.18):
        self.shell("; ".join(f"input keyevent {k}; sleep {pause}" for k in keys), timeout=90)

    def ui(self):
        path = "/data/local/tmp/lumen-benchmark.xml"
        self.shell("uiautomator", "dump", path, timeout=30)
        root = ET.fromstring(self.shell("cat", path))
        labels = [n.get("content-desc") or n.get("text") or "" for n in root.iter("node")]
        parents = {child: parent for parent in root.iter() for child in parent}
        focus = []
        for node in root.iter("node"):
            if node.get("focused") != "true":
                continue
            current = node
            label = ""
            while current is not None:
                label = current.get("content-desc") or current.get("text") or ""
                if label:
                    break
                current = parents.get(current)
            focus.append(label)
        return {"app_visible": any("Bench App" in l for l in labels),
                "program_visible": any("Bench Program" in l for l in labels), "focus": focus}

    def favorites(self, preset):
        self.launch(FIXTURE, preset)
        time.sleep(2)
        if preset == "cinema":
            self.keys([20, 20], .65)  # feature -> Watch Next -> Favorites
            time.sleep(.9)

    def preflight(self, preset):
        self.favorites(preset)
        first = self.ui()
        self.keys([22], .4)
        time.sleep(.7)
        second = self.ui()
        if not first["app_visible"] or not second["app_visible"]:
            raise RuntimeError("Fixture favorites not visible: " + repr((first, second)))
        # Android accessibility focus reporting may differ from keyboard focus.
        # Verify a change when both snapshots expose their focused tile.
        a = [x for x in first["focus"] if "Bench App" in x]
        b = [x for x in second["focus"] if "Bench App" in x]
        if a and b and a == b:
            raise RuntimeError("D-pad failed to move between favorite tiles")
        self.keys([20, 20], .45)
        time.sleep(.8)
        below = self.ui()
        return {"initial": first, "right": second, "two_down": below,
                "horizontal_focus_verified": bool(a and b and a != b)}

    def workload(self, preset, kind, on_partial=lambda _: None, has_draw_observer=False):
        samples = []
        for _ in range(REPS):
            self.favorites(preset)
            self.shell("dumpsys", "gfxinfo", PKG, "reset")
            if kind == "horizontal":
                self.keys(([22]*8 + [21]*8)*2)
            elif kind == "vertical":
                self.keys([20, 20, 21, 21]*5, .24)
            else:
                for choice in ("coast", "alpine")*2:
                    self.shell("am", "start", "-n", FIXTURE, "--es", "wallpaper", choice)
                    time.sleep(1.15)
            time.sleep(1)
            sample = parse_gfx(self.shell("dumpsys", "gfxinfo", PKG))
            sample["pss_kib_after"] = parse_pss(self.shell("dumpsys", "meminfo", PKG))
            if kind == "wallpaper" and has_draw_observer:
                # Only the current synthetic fixture process; do not clear or
                # upload global device logs. No measurements on physical TV.
                pid = self.shell("pidof", PKG).strip()
                if not re.fullmatch(r"\d+", pid):
                    raise RuntimeError("Expected one fixture process")
                logs = self.adb("logcat", "--pid", pid, "-d", "-s", "LumenBenchmark:I", "*:S")
                sample["wallpaper_draws"] = parse_wallpaper_draws(logs)
            samples.append(sample)
            on_partial(summarize(samples))
        final = summarize(samples)
        final["status"] = "complete"
        return final

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial", required=True)
    p.add_argument("--avd", required=True)
    p.add_argument("--baseline", required=True, type=Path)
    p.add_argument("--candidate", required=True, type=Path)
    p.add_argument("--baseline-sha", required=True)
    p.add_argument("--baseline-layouts", action="store_true")
    p.add_argument("--candidate-wallpaper-observer", action="store_true")
    p.add_argument("--candidate-sha", required=True)
    p.add_argument("--output", required=True, type=Path)
    a = p.parse_args()
    b = Bench(a.serial, a.avd)
    b.shell("settings", "put", "system", "screen_off_timeout", "1800000")
    report = {"baseline_sha": a.baseline_sha, "candidate_sha": a.candidate_sha,
              "device": {"avd": a.avd, "sdk": b.shell("getprop", "ro.build.version.sdk").strip(),
                         "abi": b.shell("getprop", "ro.product.cpu.abi").strip(),
                         "size": b.shell("wm", "size").strip(), "density": b.shell("wm", "density").strip()},
              "workload": {"horizontal_keys": 32, "vertical_keys": 20, "wallpaper_changes": 4,
                           "repetitions": REPS, "cold_launch_repetitions": COLD_REPS},
              "versions": {}}
    a.output.parent.mkdir(parents=True, exist_ok=True)
    def save():
        report["untimed_launch_retries"] = b.untimed_launch_retries
        a.output.write_text(json.dumps(report, indent=2) + "\n")
    layouts = ["gallery", "cinema", "essential"]
    for name, apk, presets in (("baseline", a.baseline, layouts if a.baseline_layouts else ["legacy"]),
                               ("candidate", a.candidate, layouts)):
        print(f"Installing {name}", flush=True)
        entry = {"art_compile": b.install(apk), "main_cold_start": b.cold(MAIN), "presets": {}}
        report["versions"][name] = entry
        save()
        for preset in presets:
            print(f"Benchmarking {name}/{preset}", flush=True)
            metrics = {"fixture_cold_start": b.cold(FIXTURE, preset), "preflight": b.preflight(preset)}
            entry["presets"][preset] = metrics
            save()
            for kind in ("horizontal", "vertical", "wallpaper"):
                print(f"  {kind}", flush=True)
                def partial(summary):
                    metrics[kind] = {**summary, "status": "partial"}
                    save()
                metrics[kind] = b.workload(preset, kind, on_partial=partial,
                    has_draw_observer=(name == "candidate" and a.candidate_wallpaper_observer))
                save()
            metrics["median_navigation_pss_mib"] = round(statistics.median(
                s["pss_kib_after"] for kind in ("horizontal", "vertical")
                for s in metrics[kind]["samples"])/1024, 2)
            metrics["median_workload_pss_mib"] = round(statistics.median(
                s["pss_kib_after"] for kind in ("horizontal", "vertical", "wallpaper")
                for s in metrics[kind]["samples"])/1024, 2)
            save()
    print(json.dumps(report, indent=2), flush=True)

if __name__ == "__main__":
    main()
