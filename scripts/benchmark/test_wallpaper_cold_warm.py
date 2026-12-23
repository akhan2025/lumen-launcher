import copy
import statistics
import unittest

from wallpaper_cold_warm import CHOICES, PRESETS, VERSIONS, review

BASE, CANDIDATE = "a" * 40, "b" * 40


def report(base=BASE, candidate=CANDIDATE):
    versions = {}
    for version in VERSIONS:
        presets = {}
        for preset in PRESETS:
            values = [90, 20, 30, 40] if version == "baseline" else [60, 20, 30, 40]
            samples = [{"wallpaper_draws": [
                {"revision": i + 1, "choice": choice, "request_to_first_draw_ms": values[i]}
                for i, choice in enumerate(CHOICES)
            ]} for _ in range(3)]
            presets[preset] = {"wallpaper_timing": {"status": "complete", "samples": samples,
                "wallpaper_draws_expected": 12, "wallpaper_draws_observed": 12,
                "median_request_to_first_draw_ms": statistics.median(values),
                "max_request_to_first_draw_ms": max(values)}}
        versions[version] = {"presets": presets}
    return {
        "baseline_sha": base, "candidate_sha": candidate,
        "device": {"avd": "lumen-benchmark", "sdk": "34", "abi": "x86", "size": "1920x1080", "density": "320"},
        "workload": {"wallpaper_changes": 4, "repetitions": 3,
                     "wallpaper_frame_runs_use_draw_observer": False,
                     "wallpaper_timing_runs_separate": True},
        "layout_run_order": [{"version": v, "preset": p} for p in PRESETS for v in VERSIONS],
        "versions": versions,
    }


def record(data):
    return data["versions"]["candidate"]["presets"]["gallery"]["wallpaper_timing"]


class ReviewTest(unittest.TestCase):
    def test_first_distinct_from_subsequent(self):
        result = review([report()], BASE, CANDIDATE)
        self.assertEqual(result["status"], "complete")
        cell = result["reports"][0]["versions"]["baseline"]["gallery"]
        self.assertEqual(cell["first_selection"]["median_ms"], 90)
        self.assertEqual(cell["subsequent_selections"]["n"], 9)
        self.assertEqual(cell["subsequent_selections"]["median_ms"], 30)
        self.assertEqual(cell["first_to_subsequent_median_ratio"], 3)
        self.assertEqual(result["pooled"]["gallery"]["first_selection"]["candidate"]["n"], 3)

    def test_bad_identity(self):
        result = review([report()], BASE, "c" * 40)
        self.assertEqual(result["status"], "incomplete")
        self.assertFalse(result["pooled"])
        with self.assertRaises(ValueError):
            review([report()], BASE[:8], CANDIDATE)

    def test_missing_duplicate_out_of_order_invalid_observations(self):
        mutations = (
            lambda draws: draws.pop(),
            lambda draws: draws.__setitem__(1, copy.deepcopy(draws[0])),
            lambda draws: draws.reverse(),
            lambda draws: draws[0].__setitem__("choice", "alpine"),
            lambda draws: draws[0].__setitem__("request_to_first_draw_ms", 0),
            lambda draws: draws[0].__setitem__("request_to_first_draw_ms", True),
            lambda draws: draws[0].__setitem__("request_to_first_draw_ms", float("inf")),
            lambda draws: draws[0].__setitem__("request_to_first_draw_ms", 1e308),
            lambda draws: draws[0].__setitem__("request_to_first_draw_ms", 1e-308),
            lambda draws: draws[0].__setitem__("revision", True),
        )
        for mutation in mutations:
            with self.subTest(mutation=mutation):
                data = report()
                mutation(record(data)["samples"][0]["wallpaper_draws"])
                result = review([data], BASE, CANDIDATE)
                self.assertEqual(result["status"], "incomplete")
                self.assertEqual(result["pooled"], {})

    def test_inconsistent_counts_and_summary(self):
        for field, value in (("wallpaper_draws_observed", 11), ("wallpaper_draws_expected", 13),
                             ("median_request_to_first_draw_ms", 5), ("status", "partial")):
            with self.subTest(field=field):
                data = report()
                record(data)[field] = value
                self.assertEqual(review([data], BASE, CANDIDATE)["status"], "incomplete")

    def test_workload_flags_and_run_order_fail_closed(self):
        data = report()
        data["workload"]["wallpaper_timing_runs_separate"] = False
        self.assertEqual(review([data], BASE, CANDIDATE)["status"], "incomplete")
        data = report()
        data["layout_run_order"].pop()
        self.assertEqual(review([data], BASE, CANDIDATE)["status"], "incomplete")

    def test_duplicate_and_incomparable_reports(self):
        data = report()
        self.assertEqual(review([data, data], BASE, CANDIDATE)["status"], "incomplete")
        other = report()
        other["device"]["density"] = "160"
        self.assertEqual(review([data, other], BASE, CANDIDATE)["status"], "incomplete")

    def test_explicit_same_sha_noise_floor(self):
        a = report(BASE, BASE)
        b = copy.deepcopy(a)
        b["layout_run_order"].reverse()
        with self.assertRaises(ValueError):
            review([a, b], BASE, BASE)
        result = review([a, b], BASE, BASE, allow_aa=True)
        self.assertEqual(result["status"], "complete")
        self.assertEqual(result["comparison"], "same-source A/A")
        self.assertEqual(result["pooled"]["gallery"]["first_selection"]["candidate"]["n"], 6)
        self.assertEqual(len(result["pooled"]["gallery"]["first_selection"]
                             ["per_report_candidate_minus_baseline_pct"]), 2)

    def test_partial_cell_does_not_pool_complete_cells(self):
        data = report()
        del data["versions"]["baseline"]["presets"]["essential"]["wallpaper_timing"]
        result = review([data], BASE, CANDIDATE)
        self.assertIn("gallery", result["reports"][0]["versions"]["baseline"])
        self.assertEqual(result["status"], "incomplete")
        self.assertEqual(result["pooled"], {})


if __name__ == "__main__":
    unittest.main()
