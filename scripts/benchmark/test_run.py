import unittest
import xml.etree.ElementTree as ET
from unittest.mock import Mock, patch
from run import Bench, benchmark_schedule, parse_focus_probe, parse_gfx, parse_pss, parse_start, parse_ui, parse_wallpaper_draws, summarize

class ParserTest(unittest.TestCase):
    def test_start(self):
        self.assertEqual(parse_start("Status: ok\nTotalTime: 823\nWaitTime: 831\n"), 823)
        for output in ["Status: timeout\nTotalTime: 20", "Status: ok", "Status: ok\nTotalTime: 0"]:
            with self.assertRaises(ValueError):
                parse_start(output)

    def test_gfx(self):
        raw = """Total frames rendered: 50
Janky frames: 10 (20.00%)
50th percentile: 9ms
90th percentile: 21ms
95th percentile: 34ms
99th percentile: 44ms
"""
        first = parse_gfx(raw)
        self.assertEqual(first["p95_ms"], 34)
        self.assertEqual(summarize([first, {**first, "frames": 100, "janky": 10}])["jank_pct"], 13.33)
        with self.assertRaises(ValueError):
            parse_gfx(raw.replace("rendered: 50", "rendered: 0"))
        with self.assertRaises(ValueError):
            parse_gfx(raw.replace("99th percentile: 44ms", ""))

    def test_pss(self):
        self.assertEqual(parse_pss(" TOTAL PSS: 123456  TOTAL RSS: 654321"), 123456)
        self.assertEqual(parse_pss("    TOTAL   123456   45678"), 123456)

    def test_first_draw_revision_matching(self):
        log = """wallpaper choice=coast revision=1 request_to_draw_ns=80000000
wallpaper choice=coast revision=2 request_to_draw_ns=99000000
wallpaper choice=alpine revision=2 request_to_draw_ns=10000000
wallpaper choice=alpine revision=4 request_to_draw_ns=5000000
wallpaper choice=coast revision=5 request_to_draw_ns=5000000"""
        draws = parse_wallpaper_draws(log)
        self.assertEqual([d["revision"] for d in draws], [1, 2, 4])
        self.assertEqual(draws[0]["request_to_first_draw_ms"], 80)
        self.assertEqual(draws[1]["request_to_first_draw_ms"], 10)
        with self.assertRaises(ValueError):
            parse_wallpaper_draws(log + "\nwallpaper choice=coast revision=1 request_to_draw_ns=99")
        sample = {"frames": 5, "janky": 2, **{f"p{x}_ms": 12 for x in (50,90,95,99)},
                  "wallpaper_draws": draws}
        summary = summarize([sample])
        self.assertEqual(summary["wallpaper_draws_expected"], 4)
        self.assertEqual(summary["wallpaper_draws_observed"], 3)
        self.assertEqual(summary["median_request_to_first_draw_ms"], 10)
        self.assertEqual(summary["min_run_p95_ms"], 12)
        self.assertEqual(summary["max_run_p95_ms"], 12)

    def test_unknown_launch_retries_without_fabricating_timing(self):
        b = Bench.__new__(Bench)
        b.untimed_launch_retries = 0
        b.shell = Mock(side_effect=["", "Status: ok\nLaunchState: UNKNOWN (0)\nWaitTime: 129", "",
                                    "Status: ok\nTotalTime: 1234"])
        with patch("run.time.sleep"):
            self.assertEqual(b.launch("fixture"), 1234)
        self.assertEqual(b.untimed_launch_retries, 1)

    def test_focus_resolution_does_not_treat_a_whole_row_as_a_focused_tile(self):
        root = ET.fromstring("""<hierarchy><node focused="true" bounds="[0,0][100,50]">
          <node content-desc="Bench App 01" bounds="[0,0][50,50]"/>
          <node content-desc="Bench App 02" bounds="[50,0][100,50]"/>
        </node></hierarchy>""")
        self.assertEqual(parse_ui(root)["focus"], [""])
        self.assertTrue(parse_ui(root)["app_visible"])

    def test_focus_resolution_with_compose_descendant_or_exact_bounds(self):
        root = ET.fromstring("""<hierarchy>
          <node focused="true" bounds="[0,0][10,10]"><node content-desc="Bench App 01"/></node>
          <node focused="true" bounds="[10,0][20,10]"/>
          <node content-desc="Bench App 02" bounds="[10,0][20,10]"/>
          <node text="Bench Program 01"/>
        </hierarchy>""")
        parsed = parse_ui(root)
        self.assertEqual(parsed["focus"], ["Bench App 01", "Bench App 02"])
        self.assertTrue(parsed["app_visible"])
        self.assertTrue(parsed["program_visible"])

    def test_focus_probe_tracks_gain_and_loss_instead_of_last_log_line(self):
        raw = """--------- beginning of main
I/LumenBenchmarkFocus( 123): focused=true label=Bench App 01
I/LumenBenchmarkFocus( 123): focused=true label=Bench App 02
I/LumenBenchmarkFocus( 123): focused=false label=Bench App 01
I/LumenBenchmarkFocus( 123): focused=false label=Settings
"""
        self.assertEqual(parse_focus_probe(raw), ["Bench App 02"])
        self.assertEqual(parse_focus_probe(raw + "I/LumenBenchmarkFocus( 123): focused=false label=Bench App 02"), [])
        self.assertEqual(parse_focus_probe("unrelated focused=true label=Bench App 01"), [])

    def test_preflight_uses_probe_when_accessibility_label_is_missing(self):
        b = Bench.__new__(Bench)
        b.favorites = Mock()
        b.ui = Mock(side_effect=[{"app_visible": True, "focus": [""]} for _ in range(3)])
        b.fixture_focus = Mock(side_effect=[["Bench App 01"], ["Bench App 02"], ["Scene: Coast"]])
        b.keys = Mock()
        with patch("run.time.sleep"):
            result = b.preflight("gallery")
        self.assertTrue(result["horizontal_focus_verified"])
        self.assertEqual(result["horizontal_focus_source"], "fixture_focus_probe")
        b.favorites.assert_called_once_with("gallery", observe_focus=True)

    def test_preflight_rejects_unchanged_or_nonfavorite_probe_focus(self):
        for initial, after in [(["Bench App 01"], ["Bench App 01"]),
                               (["Settings"], ["Bench App 01"])]:
            b = Bench.__new__(Bench)
            b.favorites = Mock()
            b.ui = Mock(side_effect=[{"app_visible": True, "focus": [""]} for _ in range(2)])
            b.fixture_focus = Mock(side_effect=[initial, after])
            b.keys = Mock()
            with patch("run.time.sleep"), self.assertRaises(RuntimeError):
                b.preflight("gallery")

    def test_layout_pairs_run_adjacent_and_alternate_first_apk(self):
        schedule = benchmark_schedule(True)
        self.assertEqual(schedule, [
            ("baseline", "gallery"), ("candidate", "gallery"),
            ("candidate", "cinema"), ("baseline", "cinema"),
            ("baseline", "essential"), ("candidate", "essential"),
        ])
        self.assertEqual(benchmark_schedule(False), [
            ("baseline", "legacy"), ("candidate", "gallery"),
            ("candidate", "cinema"), ("candidate", "essential"),
        ])

    def test_wallpaper_timing_opt_in_is_explicit(self):
        b = Bench.__new__(Bench)
        b.untimed_launch_retries = 0
        b.shell = Mock(return_value="Status: ok\nTotalTime: 100")
        with patch("run.time.sleep"):
            b.launch("fixture", "gallery")
            b.shell.assert_called_with("am", "start", "-W", "-n", "fixture", "--es", "preset", "gallery")
            b.launch("fixture", "gallery", observe_wallpaper_draw=True)
            b.shell.assert_called_with("am", "start", "-W", "-n", "fixture", "--es", "preset", "gallery",
                                       "--ez", "wallpaper_timing", "true")
            b.launch("fixture", "gallery", observe_focus=True)
            b.shell.assert_called_with("am", "start", "-W", "-n", "fixture", "--es", "preset", "gallery",
                                       "--ez", "focus_preflight", "true")

    def test_refuses_physical(self):
        with self.assertRaises(ValueError):
            Bench("192.168.1.159:5555", "lumen-benchmark")

if __name__ == "__main__":
    unittest.main()
