"""Reporting seam: validated benchmark result JSON -> descriptive report."""
import unittest
from test_home_compare import fixture, BASE, CANDIDATE
from home_compare import compare
from run import benchmark_schedule


class RepeatedEvidenceTest(unittest.TestCase):
    def test_reverse_order_is_adjacent_and_inverts_each_pair(self):
        self.assertEqual(benchmark_schedule(True, "reverse"), [
            ("candidate", "gallery"), ("baseline", "gallery"),
            ("baseline", "cinema"), ("candidate", "cinema"),
            ("candidate", "essential"), ("baseline", "essential")])
        with self.assertRaises(ValueError):
            benchmark_schedule(False, "reverse")

    def test_existing_order_still_works_and_reverse_is_validated(self):
        data = fixture()
        self.assertEqual(compare(data, BASE, CANDIDATE)["pair_order"], "forward")
        data["layout_run_order"] = [{"version": v, "preset": p}
                                    for v, p in benchmark_schedule(True, "reverse")]
        data["pair_order"] = "reverse"
        report = compare(data, BASE, CANDIDATE)
        self.assertEqual(report["status"], "complete")
        self.assertEqual(report["pair_order"], "reverse")
        data["pair_order"] = "forward"
        self.assertEqual(compare(data, BASE, CANDIDATE)["status"], "incomplete")

    def test_sample_ranges_keep_uncertainty_visible(self):
        data = fixture()
        h = data["versions"]["candidate"]["presets"]["gallery"]["horizontal"]
        for s, value in zip(h["samples"], [70, 90, 110]):
            s["p95_ms"] = value
        h.update(median_run_p95_ms=90, min_run_p95_ms=70, max_run_p95_ms=110)
        report = compare(data, BASE, CANDIDATE)
        metric = report["sample_ranges"]["gallery.horizontal.p95_ms"]
        self.assertEqual(metric["candidate"], {"n": 3, "median": 90, "min": 70, "max": 110})
        self.assertEqual(metric["range_relation"], "overlaps")
        self.assertEqual(report["sample_ranges"]["main_cold_start_ms"]["baseline"]["n"], 5)

    def test_jank_is_weighted_and_zero_is_valid(self):
        data = fixture()
        h = data["versions"]["candidate"]["presets"]["gallery"]["horizontal"]
        for s, (frames, janky) in zip(h["samples"], [(100, 0), (200, 0), (100, 0)]):
            s.update(frames=frames, janky=janky)
        h.update(frames=400, janky=0, jank_pct=0)
        r = compare(data, BASE, CANDIDATE)
        self.assertEqual(r["status"], "complete")
        self.assertEqual(r["jank"]["gallery.horizontal"]["change_percentage_points"], -20)
        self.assertEqual(r["jank"]["gallery.horizontal"]["candidate"]["n"], 3)
        h["samples"][0]["janky"] = 101
        r = compare(data, BASE, CANDIDATE)
        self.assertEqual(r["status"], "incomplete")
        self.assertNotIn("gallery.horizontal", r["jank"])

    def test_jank_summary_must_match_counts(self):
        data = fixture()
        h = data["versions"]["candidate"]["presets"]["gallery"]["horizontal"]
        h["jank_pct"] = 2
        r = compare(data, BASE, CANDIDATE)
        self.assertEqual(r["status"], "incomplete")
        self.assertNotIn("gallery.horizontal.p95_ms", r["comparisons"])

    def test_partial_evidence_never_appears_as_range(self):
        data = fixture()
        data["versions"]["candidate"]["presets"]["gallery"]["horizontal"]["status"] = "partial"
        r = compare(data, BASE, CANDIDATE)
        self.assertEqual(r["status"], "incomplete")
        self.assertNotIn("gallery.horizontal.p95_ms", r["sample_ranges"])


if __name__ == "__main__":
    unittest.main()
