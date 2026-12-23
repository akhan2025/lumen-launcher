import unittest

from ambient_compare import compare, RUN_ORDER
from test_ambient_report import valid_report


class AmbientCompareTest(unittest.TestCase):
    def setUp(self):
        self.raw = {run: valid_report() for run in RUN_ORDER}

    def compare(self):
        return compare(self.raw, "a" * 40, "b" * 40)

    def test_pool_measured_events_only_and_keep_run_order(self):
        for key in ("candidate-1", "candidate-2"):
            for sample in self.raw[key]["samples"]:
                sample["ms"] *= .5
            for sample in self.raw[key]["warmup"]:
                sample["ms"] *= 100
        result = self.compare()
        self.assertEqual(result["run_order"], RUN_ORDER)
        self.assertEqual(result["measured_events_per_revision"], 150)
        m = result["metrics"]["first_artwork"]
        self.assertEqual(m["baseline"]["n"], 10)
        self.assertEqual(m["candidate"]["median_ms"], 15.5)
        self.assertEqual(m["candidate"]["run_medians_ms"], [15.5, 15.5])
        self.assertEqual(m["median_change_pct"], -50)
        self.assertEqual(result["metrics"]["focus_move"]["candidate"]["n"], 60)

    def test_reject_partial_comparison(self):
        self.raw.pop("baseline-2")
        with self.assertRaises(ValueError):
            self.compare()

    def test_reject_mismatched_image_content_or_viewport(self):
        self.raw["baseline-2"]["fixture"]["fullJpegBytes"] += 1
        with self.assertRaises(ValueError):
            self.compare()
        self.raw["baseline-2"] = valid_report()
        self.raw["candidate-2"]["viewport"]["densityDpi"] = 240
        with self.assertRaises(ValueError):
            self.compare()

    def test_reject_invalid_samples_and_same_commit(self):
        self.raw["candidate-2"]["samples"].pop()
        with self.assertRaises(ValueError):
            self.compare()
        with self.assertRaises(ValueError):
            compare({run: valid_report() for run in RUN_ORDER}, "a" * 40, "a" * 40)


if __name__ == "__main__":
    unittest.main()
