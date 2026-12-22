import unittest
from run import Bench, parse_gfx, parse_pss, parse_start, summarize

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

    def test_refuses_physical(self):
        with self.assertRaises(ValueError):
            Bench("192.168.1.159:5555", "lumen-benchmark")

if __name__ == "__main__":
    unittest.main()
