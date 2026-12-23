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


def parse_focus_probe(log):
    """Current active focus labels from an archive-only gain/loss probe."""
    active = set()
    for focused, label in re.findall(
            r"^I/LumenBenchmarkFocus\s*\(\s*\d+\): focused=(true|false) label=(.+)$", log, re.M):
        if focused == "true":
            active.add(label)
        else:
            active.discard(label)
    return sorted(active)



def parse_ui(root):
    """Resolve only a uniquely identified focused tile; never infer from order.

    Some Compose focus nodes have no content description themselves. They can
    share an exact bounding box with a labeled accessibility node, or expose
    the label as a descendant. A whole-row/window focus node does not prove
    which app has focus.
    """
    def label(node):
        return node.get("content-desc") or node.get("text") or ""

    def app_label(node):
        value = label(node)
        return value if re.fullmatch(r"Bench App \d+", value) else None

    nodes = list(root.iter("node"))
    labels = [label(n) for n in nodes]
    parents = {child: parent for parent in nodes for child in parent}
    focus = []
    for node in nodes:
        if node.get("focused") != "true":
            continue
        current = node
        value = ""
        while current is not None:
            value = label(current)
            if value:
                break
            current = parents.get(current)
        if not value:
            descendants = {value for child in node.iter("node") if (value := app_label(child))}
            bounds = node.get("bounds")
            exact_bounds = {value for other in nodes
                            if bounds and other.get("bounds") == bounds and (value := app_label(other))}
            candidates = descendants | exact_bounds
            if len(candidates) == 1:
                value = next(iter(candidates))
            else:
                value = ""
        focus.append(value)
    return {"app_visible": any("Bench App" in l for l in labels),
            "program_visible": any("Bench Program" in l for l in labels), "focus": focus}


def benchmark_schedule(baseline_layouts, pair_order="forward"):
    """Adjacent within-layout pairs, alternating which APK goes first."""
    if pair_order not in ("forward", "reverse"):
        raise ValueError("Unknown pair order")
    if not baseline_layouts:
        if pair_order != "forward":
            raise ValueError("Legacy has no matched reverse schedule")
        return [("baseline", "legacy"), *[("candidate", p) for p in ("gallery", "cinema", "essential")]]
    pairs = [("baseline", "candidate"), ("candidate", "baseline"), ("baseline", "candidate")]
    if pair_order == "reverse":
        pairs = [order[::-1] for order in pairs]
    return [(version, preset) for preset, order in zip(("gallery", "cinema", "essential"), pairs)
            for version in order]

def summarize(samples):
    frames = sum(s["frames"] for s in samples)
    janky = sum(s["janky"] for s in samples)
    summary = {"frames": frames, "janky": janky, "jank_pct": round(100*janky/frames, 2),
            **{f"median_run_p{p}_ms": statistics.median(s[f"p{p}_ms"] for s in samples) for p in (50, 90, 95, 99)},
            "min_run_p95_ms": min(s["p95_ms"] for s in samples),
            "max_run_p95_ms": max(s["p95_ms"] for s in samples),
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

    def launch(self, component, preset=None, observe_wallpaper_draw=False, observe_focus=False, observe_focus_timing=False):
        args = ["am", "start", "-W", "-n", component]
        if preset:
            args += ["--es", "preset", preset]
        if observe_wallpaper_draw:
            args += ["--ez", "wallpaper_timing", "true"]
        if observe_focus:
            args += ["--ez", "focus_preflight", "true"]
        if observe_focus_timing:
            args += ["--ez", "focus_timing", "true"]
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
        return parse_ui(root)

    def favorites(self, preset, observe_wallpaper_draw=False, observe_focus=False, observe_focus_timing=False):
        self.launch(FIXTURE, preset, observe_wallpaper_draw=observe_wallpaper_draw, observe_focus=observe_focus,
                    observe_focus_timing=observe_focus_timing)
        time.sleep(2)
        if preset == "cinema":
            self.keys([20, 20], .65)  # feature -> Watch Next -> Favorites
            time.sleep(.9)

    def fixture_focus(self):
        pid = self.shell("pidof", PKG).strip()
        if not re.fullmatch(r"\d+", pid):
            raise RuntimeError("Expected one fixture process for focus preflight")
        # Filter to synthetic fixture callback events in the current process;
        # only resolved labels, never the raw log, are retained.
        log = self.adb("logcat", "--pid", pid, "-d", "-v", "brief", "-s", "LumenBenchmarkFocus:I", "*:S")
        return parse_focus_probe(log)

    def preflight(self, preset):
        self.favorites(preset, observe_focus=True)
        first = self.ui()
        first["fixture_focus"] = self.fixture_focus()
        self.keys([22], .4)
        time.sleep(.7)
        second = self.ui()
        second["fixture_focus"] = self.fixture_focus()
        if not first["app_visible"] or not second["app_visible"]:
            raise RuntimeError("Fixture favorites not visible: " + repr((first, second)))
        # Callback gain/loss evidence is stronger than UIAutomator labels.
        # Require a known Favorites tile before and another after Right.
        a, b = first["fixture_focus"], second["fixture_focus"]
        source = "fixture_focus_probe"
        if not a and not b:
            # Preserve visibility/focus diagnostics if an older platform
            # cannot read filtered logcat. Do not fabricate a valid sample.
            a = sorted({x for x in first["focus"] if re.fullmatch(r"Bench App \d+", x)})
            b = sorted({x for x in second["focus"] if re.fullmatch(r"Bench App \d+", x)})
            source = "accessibility"
        focus_observable = (
            len(a) == len(b) == 1 and re.fullmatch(r"Bench App \d+", a[0]) is not None
            and re.fullmatch(r"Bench App \d+", b[0]) is not None
        )
        if focus_observable and a == b:
            raise RuntimeError("D-pad failed to move between favorite tiles")
        if source == "fixture_focus_probe" and not focus_observable:
            raise RuntimeError("Fixture focus probe did not confirm favorites: " + repr((a, b)))
        self.keys([20, 20], .45)
        time.sleep(.8)
        below = self.ui()
        below["fixture_focus"] = self.fixture_focus()
        return {"initial": first, "right": second, "two_down": below,
                "horizontal_focus_verified": focus_observable and a != b,
                "horizontal_focus_source": source if focus_observable else "unverified"}

    def workload(self, preset, kind, on_partial=lambda _: None, has_draw_observer=False):
        samples = []
        for _ in range(REPS):
            self.favorites(preset, observe_wallpaper_draw=(kind == "wallpaper" and has_draw_observer))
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
    p.add_argument("--baseline-wallpaper-observer", action="store_true")
    p.add_argument("--candidate-sha", required=True)
    p.add_argument("--output", required=True, type=Path)
    p.add_argument("--pair-order", choices=("forward", "reverse"), default="forward")
    p.add_argument("--renderer", choices=("swiftshader_indirect",), help="Declared emulator launch renderer")
    p.add_argument("--run-id", help="CI run identifier (not a device identifier)")
    p.add_argument("--run-attempt", type=int, help="CI run attempt")
    a = p.parse_args()
    try:
        schedule = benchmark_schedule(a.baseline_layouts, a.pair_order)
    except ValueError as exc:
        p.error(str(exc))
    if (a.run_id is None) != (a.run_attempt is None) or (a.run_id is not None and
            (not re.fullmatch(r"[0-9]+", a.run_id) or a.run_attempt < 1)):
        p.error("CI run ID and positive attempt must be supplied together")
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
    apks = {"baseline": a.baseline, "candidate": a.candidate}
    observers = {"baseline": a.baseline_wallpaper_observer, "candidate": a.candidate_wallpaper_observer}
    report["pair_order"] = a.pair_order
    if a.renderer is not None:
        report["device"]["declared_renderer"] = a.renderer
    if a.run_id is not None:
        report["execution"] = {"run_id": a.run_id, "attempt": a.run_attempt}
    report["layout_run_order"] = [{"version": name, "preset": preset} for name, preset in schedule]
    report["workload"]["wallpaper_frame_runs_use_draw_observer"] = False
    report["workload"]["wallpaper_timing_runs_separate"] = True
    save()
    for name, preset in schedule:
        print(f"Installing {name} for {preset}", flush=True)
        # Clear and compile before each layout group, including when this
        # version immediately follows itself. Keep fixture and ART state
        # comparable rather than allowing one layout to inherit another.
        art_compile = b.install(apks[name])
        if name not in report["versions"]:
            entry = {"art_compile": art_compile, "main_cold_start": b.cold(MAIN), "presets": {}}
            report["versions"][name] = entry
        else:
            entry = report["versions"][name]
        save()
        print(f"Benchmarking {name}/{preset}", flush=True)
        metrics = {"fixture_cold_start": b.cold(FIXTURE, preset), "preflight": b.preflight(preset),
                   "art_compile": art_compile}
        entry["presets"][preset] = metrics
        save()

        def measure(metric, kind, observed=False):
            print(f"  {metric}", flush=True)

            def partial(summary):
                metrics[metric] = {**summary, "status": "partial"}
                save()

            metrics[metric] = b.workload(preset, kind, on_partial=partial, has_draw_observer=observed)
            save()

        for kind in ("horizontal", "vertical", "wallpaper"):
            measure(kind, kind)
        # Record request-to-first-draw in its own workload. The primary HWUI
        # observations above have no benchmark observer attached on any APK.
        # Keeping comparable frame statistics here also exposes possible
        # observer overhead rather than silently mixing it into the main run.
        if observers[name]:
            measure("wallpaper_timing", "wallpaper", observed=True)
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
