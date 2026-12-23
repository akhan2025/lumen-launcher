import copy
import unittest

from ambient_report import summarize

# Independent public contract fixture: five measured repetitions and one
# separately identified warmup. Exact routes detect skipped/duplicate events.
ROUTE = [
    ("library_open", "All previews"),
    ("focus_move", "Landscapes"), ("focus_move", "Wildlife"),
    ("focus_move", "Fine Art"), ("focus_move", "Cities"),
    ("focus_move", "Landscapes"), ("focus_move", "All"),
    ("first_artwork", "Synthetic benchmark artwork 1"),
    ("next_artwork", "Synthetic benchmark artwork 2"),
    ("next_artwork", "Synthetic benchmark artwork 3"),
    ("next_artwork", "Synthetic benchmark artwork 4"),
    ("previous_artwork", "Synthetic benchmark artwork 3"),
    ("previous_artwork", "Synthetic benchmark artwork 2"),
    ("previous_artwork", "Synthetic benchmark artwork 1"),
    ("return_library", "All previews"),
]


def valid_report():
    def events(rep):
        return [{"rep": rep, "metric": metric, "target": target, "ms": rep * 10 + 1}
                for metric, target in ROUTE]
    return {
        "version": 1, "build": "debug-instrumented-emulator",
        "fixture": {
            "photos": 49, "distinctEncodedVariants": 6,
            "sourceWidth": 2560, "sourceHeight": 1440,
            "thumbnailWidth": 320, "thumbnailHeight": 180,
            "categoryCounts": {"landscapes": 10, "wildlife": 11, "cities": 12, "fine-art": 16},
            "fullJpegBytes": 17000000, "thumbnailJpegBytes": 500000,
            "variantSha256": [f"{i:064x}" for i in range(6)],
        },
        "viewport": {"widthPx": 1920, "heightPx": 1080, "densityDpi": 320},
        "repetitions": 5,
        "warmup": events(0),
        "samples": [event for rep in range(1, 6) for event in events(rep)],
        "gfxinfoProcessWide": {"available": False},
    }


class AmbientReportTest(unittest.TestCase):
    def test_reports_independent_metric_distribution_without_warmup(self):
        report = summarize(valid_report())
        self.assertEqual(report["samples"], 75)
        self.assertEqual(report["warmup_samples"], 15)
        self.assertEqual(report["metrics"]["first_artwork"],
                         {"n": 5, "median_ms": 31, "p95_nearest_rank_ms": 51, "min_ms": 11, "max_ms": 51})
        self.assertEqual(report["metrics"]["focus_move"]["n"], 30)
        self.assertEqual(report["metrics"]["next_artwork"]["n"], 15)
        self.assertFalse(report["gfxinfo_process_wide"]["available"])

    def test_rejects_missing_skipped_duplicate_or_wrong_targets(self):
        for mutate in (lambda r: r["samples"].pop(),
                       lambda r: r["samples"].clear(),
                       lambda r: r["samples"].append(copy.deepcopy(r["samples"][0])),
                       lambda r: r["samples"][8].update(target="another photo"),
                       lambda r: r.update(warmup=[])):
            report = valid_report()
            mutate(report)
            with self.assertRaises(ValueError):
                summarize(report)

    def test_rejects_invalid_metadata_or_duration(self):
        for mutate in (lambda r: r["fixture"].update(photos=48),
                       lambda r: r["fixture"].update(variantSha256=["broken"] * 6),
                       lambda r: r["viewport"].update(widthPx=0),
                       lambda r: r["samples"][0].update(ms=float("nan")),
                       lambda r: r["samples"][0].update(ms=False),
                       lambda r: r["samples"][0].update(ms=0)):
            report = valid_report()
            mutate(report)
            with self.assertRaises(ValueError):
                summarize(report)

    def test_optional_readiness_and_memory_validate_independent_samples(self):
        report = valid_report()
        report["libraryReadiness"] = [
            {"rep": rep, "operation": op, "indexMs": 100 + rep, "focusMs": 200 + rep,
             "previewsMs": 400 + rep}
            for rep in range(1, 6) for op in ("library_open", "return_library")
        ]
        report["memory"] = [
            {"rep": rep, "totalPssKb": 400000 + rep, "nativePssKb": 1234, "dalvikPssKb": 5678,
             "otherPssKb": 300000, "nativeHeapAllocatedBytes": 55000000, "javaHeapUsedBytes": 44000000}
            for rep in range(1, 6)
        ]
        result = summarize(report)
        self.assertEqual(result["library_readiness"]["library_open"]["indexMs"]["n"], 5)
        self.assertEqual(result["library_readiness"]["return_library"]["previewsMs"]["median_ms"], 403)
        self.assertEqual(result["memory"]["totalPssKb"],
                         {"n": 5, "median": 400003, "min": 400001, "max": 400005})
        for mutate in (lambda r: r["libraryReadiness"].pop(),
                       lambda r: r["libraryReadiness"][0].update(operation="return_library"),
                       lambda r: r["libraryReadiness"][0].update(focusMs=float("inf")),
                       lambda r: r["memory"].pop(),
                       lambda r: r["memory"][0].update(totalPssKb=0),
                       lambda r: r["memory"][0].update(nativePssKb=True)):
            bad = copy.deepcopy(report)
            mutate(bad)
            with self.assertRaises(ValueError):
                summarize(bad)

    def test_optional_process_frame_stats_are_validated_not_attributed_to_photo(self):
        report = valid_report()
        report["gfxinfoProcessWide"] = {"available": True, "frames": 100, "jankyFrames": 18, "p95Ms": 35}
        stats = summarize(report)["gfxinfo_process_wide"]
        self.assertEqual(stats["janky_pct"], 18)
        self.assertEqual(stats["p95Ms"], 35)
        report["gfxinfoProcessWide"]["jankyFrames"] = 101
        with self.assertRaises(ValueError):
            summarize(report)


if __name__ == "__main__":
    unittest.main()
