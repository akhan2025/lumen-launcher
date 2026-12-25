import copy
import unittest

from home_compare import compare, PRESETS, VERSIONS, WORKLOAD

BASE, CANDIDATE = "a" * 40, "b" * 40


def fixture():
    startup = {"samples_ms": [10, 20, 30, 40, 50], "median_ms": 30, "min_ms": 10, "max_ms": 50}
    frames = {"status": "complete", "median_run_p95_ms": 100, "min_run_p95_ms": 100,
              "max_run_p95_ms": 100, "frames": 300, "janky": 60, "jank_pct": 20.0,
              "samples": [{"p95_ms": 100, "pss_kib_after": 51200, "frames": 100, "janky": 20} for _ in range(3)]}
    timing = copy.deepcopy(frames)
    for sample in timing["samples"]:
        sample["wallpaper_draws"] = [
            {"revision": index + 1, "choice": ("coast", "alpine")[index % 2],
             "request_to_first_draw_ms": 20} for index in range(4)]
    timing.update(wallpaper_draws_expected=12, wallpaper_draws_observed=12,
                  median_request_to_first_draw_ms=20, max_request_to_first_draw_ms=20)
    versions = {}
    for version in VERSIONS:
        layouts = {}
        for preset in PRESETS:
            layout = {"art_compile": "Success", "fixture_cold_start": copy.deepcopy(startup),
                      "median_navigation_pss_mib": 50, "median_workload_pss_mib": 50,
                      **{kind: copy.deepcopy(frames) for kind in ("horizontal", "vertical", "wallpaper")},
                      "wallpaper_timing": copy.deepcopy(timing)}
            focus = {"horizontal_focus_verified": True, "horizontal_focus_source": "fixture_focus_probe"}
            for step, label in zip(("initial", "right", "two_down"), (
                    "Bench App 01", "Bench App 02",
                    "Bench App 11" if preset == "cinema" else "Scene: Matterhorn at twilight")):
                focus[step] = {"app_visible": True, "program_visible": True,
                               "focus": [label], "fixture_focus": [label]}
            layout["preflight"] = focus
            layouts[preset] = layout
        versions[version] = {"art_compile": "Success", "main_cold_start": copy.deepcopy(startup),
                             "presets": layouts}
    return {"baseline_sha": BASE, "candidate_sha": CANDIDATE,
            "device": {"avd": "lumen-benchmark", "sdk": "34", "abi": "x86",
                       "size": "Physical size: 1920x1080", "density": "Physical density: 320"},
            "workload": dict(WORKLOAD), "layout_run_order": [
                {"version": v, "preset": p} for p, order in
                zip(PRESETS, (VERSIONS, VERSIONS[::-1], VERSIONS)) for v in order],
            "versions": versions}


class HomeCompareTest(unittest.TestCase):
    def setUp(self):
        self.data = fixture()
        self.gallery = self.data["versions"]["candidate"]["presets"]["gallery"]

    def result(self):
        return compare(self.data, BASE, CANDIDATE)

    def test_complete_evidence(self):
        result = self.result()
        self.assertEqual(result["status"], "complete")
        self.assertEqual(len(result["focus"]), 6)
        self.assertEqual(result["wallpaper_draws"]["candidate.cinema"]["observed"], 12)
        self.assertEqual(result["comparisons"]["main_cold_start_ms"]["change_pct"], 0)
        self.assertEqual(result["advisories"], [])

    def test_exact_full_versions_required(self):
        for a, b in ((BASE[:7], CANDIDATE), (CANDIDATE, BASE), (BASE, BASE), ("c"*40, CANDIDATE)):
            with self.assertRaises(ValueError):
                compare(self.data, a, b)

    def test_focus_and_layouts_required(self):
        self.gallery["preflight"]["right"]["fixture_focus"] = ["Bench App 01"]
        del self.data["versions"]["baseline"]["presets"]["essential"]
        result = self.result()
        self.assertEqual(result["status"], "incomplete")
        self.assertTrue(any("candidate.gallery.preflight" in msg for msg in result["evidence_issues"]))
        self.assertTrue(any("baseline.essential" in msg for msg in result["evidence_issues"]))
        self.assertNotIn("gallery.horizontal.p95_ms", result["comparisons"])

    def test_advisories_not_gate(self):
        horizontal = self.gallery["horizontal"]
        for item in horizontal["samples"]:
            item.update(p95_ms=111, pss_kib_after=56320)
        horizontal.update(median_run_p95_ms=111, min_run_p95_ms=111, max_run_p95_ms=111)
        self.gallery["median_navigation_pss_mib"] = 52.5
        result = self.result()
        self.assertEqual(result["status"], "complete")
        flags = {item["metric"] for item in result["advisories"]}
        self.assertIn("gallery.horizontal.p95_ms", flags)
        self.assertIn("gallery.horizontal.pss_kib", flags)
        self.assertNotIn("gallery.median_navigation_pss_mib", flags)  # exactly 5%

    def test_partial_and_invalid_numbers_excluded(self):
        self.gallery["vertical"]["status"] = "partial"
        self.gallery["horizontal"]["samples"][0]["pss_kib_after"] = False
        self.gallery["fixture_cold_start"]["samples_ms"][0] = float("nan")
        result = self.result()
        self.assertEqual(result["status"], "incomplete")
        for key in ("vertical.p95_ms", "horizontal.pss_kib", "fixture_cold_start_ms"):
            self.assertNotIn("gallery." + key, result["comparisons"])

    def test_draw_duplicates_and_missing_counts_rejected(self):
        observed = self.gallery["wallpaper_timing"]
        observed["samples"][0]["wallpaper_draws"][1]["revision"] = 1
        result = self.result()
        self.assertEqual(result["status"], "incomplete")
        self.assertNotIn("candidate.gallery", result["wallpaper_draws"])
        self.assertNotIn("gallery.wallpaper_timing.request_to_first_draw_ms", result["comparisons"])

    def test_summary_tampering_and_observer_mixing(self):
        self.gallery["horizontal"]["median_run_p95_ms"] = 99
        self.gallery["wallpaper"]["samples"][0]["wallpaper_draws"] = []
        self.gallery["wallpaper_timing"]["wallpaper_draws_observed"] = 0
        result = self.result()
        self.assertEqual(result["status"], "incomplete")
        self.assertGreaterEqual(len(result["evidence_issues"]), 3)


if __name__ == "__main__":
    unittest.main()
