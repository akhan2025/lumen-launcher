import unittest
from unittest.mock import Mock, patch
from run import Bench, parse_gfx, parse_pss, parse_start, parse_wallpaper_draws, summarize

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

    def test_unknown_launch_retries_without_fabricating_timing(self):
        b = Bench.__new__(Bench)
        b.untimed_launch_retries = 0
        b.shell = Mock(side_effect=["", "Status: ok\nLaunchState: UNKNOWN (0)\nWaitTime: 129", "",
                                    "Status: ok\nTotalTime: 1234"])
        with patch("run.time.sleep"):
            self.assertEqual(b.launch("fixture"), 1234)
        self.assertEqual(b.untimed_launch_retries, 1)

    def test_refuses_physical(self):
        with self.assertRaises(ValueError):
            Bench("192.168.1.159:5555", "lumen-benchmark")

if __name__ == "__main__":
    unittest.main()
