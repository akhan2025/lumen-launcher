"""Synthetic-archive-only remote dispatch to focused outline draw evidence.

No production instrumentation. First Compose draw is not display presentation.
"""
import re
import statistics

TAG = "LumenFocusTiming"
KEY_LABEL = {19: "up", 20: "down", 21: "left", 22: "right"}
APP_1, APP_2 = "Bench App 01", "Bench App 02"
SCENE = "Scene: Matterhorn at twilight"
PROGRAM = "Bench Program 01"

def expected_route(preset):
    if preset not in ("gallery", "cinema", "essential"):
        raise ValueError("Focus timing requires a known matched layout")
    below, lower = (SCENE, "Bench App 11") if preset == "cinema" else (PROGRAM, SCENE)
    return ([(22, APP_1, APP_2), (21, APP_2, APP_1)] * 3 +
            [(20, APP_1, below), (20, below, lower),
             (19, lower, below), (19, below, APP_1)] * 3)

RECORD = re.compile(
    r"^I/LumenFocusTiming\(\s*\d+\): (start|draw) seq=(\d+) key=(\d+) "
    r"from=([^|]+?)(?: \| to=([^|]+?) \| gain_ns=(\d+) draw_ns=(\d+))?$", re.M)

def parse_focus_timing(log, preset):
    route = expected_route(preset)
    starts, draws, issues = {}, {}, []
    for kind, seq, key, origin, target, gain, draw in RECORD.findall(log):
        seq, key = int(seq), int(key)
        collection = starts if kind == "start" else draws
        if seq in collection:
            issues.append(f"Duplicate {kind} sequence {seq}")
            continue
        collection[seq] = (key, origin, target, gain, draw)
    samples = []
    for i, (key, origin, target) in enumerate(route, 1):
        start, draw = starts.get(i), draws.get(i)
        if start is None or draw is None:
            issues.append(f"Missing {'start' if start is None else 'draw'} for sequence {i}")
            continue
        if (start[:2] != (key, origin) or start[2:] != ("", "", "") or
                draw[:3] != (key, origin, target) or not draw[3] or not draw[4]):
            issues.append(f"Wrong transition at sequence {i}")
            continue
        gain, outline = int(draw[3]), int(draw[4])
        if not 0 < gain <= outline:
            issues.append(f"Invalid elapsed times at sequence {i}")
            continue
        samples.append({"sequence": i, "direction": KEY_LABEL[key], "from": origin, "to": target,
                        "dispatch_to_focus_gain_ms": round(gain / 1e6, 3),
                        "gain_to_outline_draw_ms": round((outline - gain) / 1e6, 3),
                        "dispatch_to_outline_draw_ms": round(outline / 1e6, 3)})
    if (set(starts) | set(draws)) - set(range(1, len(route) + 1)):
        issues.append("Unexpected extra sequence")
    # Expose malformed tagged lines rather than silently ignoring them.
    tagged = [line for line in log.splitlines() if re.match(r"^I/LumenFocusTiming\(", line)]
    if len(tagged) != len(RECORD.findall(log)):
        issues.append("Malformed timing record")
    return {"status": "complete" if not issues else "incomplete", "expected": len(route),
            "observed": len(samples), "issues": issues, "samples": samples}

def summarize_focus_timing(runs):
    """Keep per-direction distributions and individual samples; no hard speed gate."""
    result = {"status": "complete" if runs and all(x["status"] == "complete" for x in runs) else "incomplete",
              "expected": sum(x["expected"] for x in runs),
              "observed": sum(x["observed"] for x in runs), "runs": runs, "directions": {}}
    for direction in KEY_LABEL.values():
        samples = [sample for run in runs for sample in run["samples"] if sample["direction"] == direction]
        if not samples:
            continue
        stats = {"samples": len(samples)}
        for metric in ("dispatch_to_focus_gain_ms", "gain_to_outline_draw_ms", "dispatch_to_outline_draw_ms"):
            values = sorted(s[metric] for s in samples)
            stats[metric] = {"median": statistics.median(values),
                             "p95_nearest_rank": values[(95 * len(values) + 99) // 100 - 1],
                             "min": values[0], "max": values[-1]}
        result["directions"][direction] = stats
    return result

# Added *only* to source archives prepared for the isolated timing workload.
# State lives in the single fixture Activity process. An arm intent starts the
# counter after Cinema's initial vertical setup; a second key before draw
# replaces pending and leaves that sample incomplete.
KOTLIN = r'''
internal var benchmarkFocusTiming: BenchmarkFocusTiming? = null

internal class BenchmarkFocusTiming {
    private data class Pending(val sequence: Int, val key: Int, val origin: String, val requestedNs: Long,
                               var target: String? = null, var gainedNs: Long = 0L)
    private val active = mutableSetOf<String>()
    private var armed = false
    private var sequence = 0
    private var pending: Pending? = null

    fun arm() {
        pending = null
        sequence = 0
        armed = true
    }

    fun begin(key: Int) {
        if (!armed || key !in 19..22) return
        val origin = active.singleOrNull() ?: "?"
        val request = Pending(++sequence, key, origin, android.os.SystemClock.elapsedRealtimeNanos())
        pending = request
        android.util.Log.i("LumenFocusTiming", "start seq=${request.sequence} key=$key from=$origin")
    }

    fun focus(label: String, focused: Boolean) {
        if (focused) active.add(label) else active.remove(label)
        val request = pending ?: return
        if (focused && label != request.origin) {
            request.target = label
            request.gainedNs = android.os.SystemClock.elapsedRealtimeNanos() - request.requestedNs
        } else if (!focused && request.target == label) {
            request.target = null
            request.gainedNs = 0L
        }
    }

    fun draw(label: String) {
        val request = pending ?: return
        if (request.target != label || active.singleOrNull() != label || request.gainedNs <= 0L) return
        val elapsed = android.os.SystemClock.elapsedRealtimeNanos() - request.requestedNs
        pending = null
        android.util.Log.i("LumenFocusTiming",
            "draw seq=${request.sequence} key=${request.key} from=${request.origin} | to=$label | gain_ns=${request.gainedNs} draw_ns=$elapsed")
    }
}
'''

def _replace_once(source, old, new):
    if source.count(old) != 1:
        raise ValueError("Expected unique synthetic focus timing patch anchor: " + old)
    return source.replace(old, new)

def patch_focus_timing(focus, fixture):
    focus = _replace_once(focus, "                    app.lumen.tv.benchmarkFocusProbe?.invoke(label, it.isFocused)",
        "                    app.lumen.tv.benchmarkFocusProbe?.invoke(label, it.isFocused)\n"
        "                    app.lumen.tv.benchmarkFocusTiming?.focus(label, it.isFocused)")
    focus = _replace_once(focus, "                        style = activeBorder)\n",
        "                        style = activeBorder)\n                    app.lumen.tv.benchmarkFocusTiming?.draw(label)\n")
    fixture = _replace_once(fixture, '        seedWallpapers()',
        '        benchmarkFocusTiming = if (intent.getBooleanExtra("focus_timing", false)) BenchmarkFocusTiming() else null\n'
        '        seedWallpapers()')
    fixture = _replace_once(fixture, "    override fun onNewIntent(intent: Intent) {",
        """    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            benchmarkFocusTiming?.begin(event.keyCode)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {""")
    fixture = _replace_once(fixture, "        super.onNewIntent(intent)",
        '        super.onNewIntent(intent)\n        if (intent.getBooleanExtra("arm_focus_timing", false)) benchmarkFocusTiming?.arm()')
    return focus, fixture + KOTLIN
