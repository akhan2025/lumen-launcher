import tempfile
import unittest
from pathlib import Path

from wallpaper_stages import CHOICES, MISS, PREFIX, SUFFIX, checked_replace, parse_stages, patch_archive


def make_log():
    rows = []
    for idx, choice in enumerate(CHOICES, 1):
        stages = PREFIX + (MISS if idx == 1 else ("cache_previous",)) + SUFFIX
        t = idx * 100_000_000
        for stage in stages:
            span = 2_000_000 if stage in ("source_check", "lock_wait", "bitmap_decode", "grade", "source_recheck") else 0
            rows.append(f"I/LumenWallpaperStages( 123): revision={idx} choice={choice} stage={stage} start_ns={t} end_ns={t+span}")
            t += span + 1_000_000
    return rows


class WallpaperStageTests(unittest.TestCase):
    def test_complete_miss_then_hits(self):
        results = parse_stages("\n".join(make_log()))
        self.assertEqual([r["path"] for r in results], ["cache_miss"] + ["cache_previous"] * 3)
        self.assertEqual(results[0]["stage_ms"]["bitmap_decode"], 2)
        self.assertEqual(results[0]["stage_ms"]["grade"], 2)
        self.assertEqual(results[0]["publish_to_draw_ms"], 1)
        self.assertEqual(results[0]["request_to_draw_ms"], 18)
        self.assertEqual(results[0]["unattributed_before_publish_ms"], 7)
        self.assertNotIn("bitmap_decode", results[1]["stage_ms"])

    def test_visible_cache(self):
        log = "\n".join(make_log()).replace("cache_previous", "cache_visible")
        self.assertEqual(parse_stages(log)[1]["path"], "cache_visible")

    def test_invalid_evidence(self):
        lines = make_log()
        for candidate in (
            lines[:-1],
            lines + [lines[0]],
            [ln.replace("revision=1 choice=coast", "revision=1 choice=alpine") for ln in lines],
            [ln.replace("stage=bitmap_decode", "stage=unexpected") for ln in lines],
            [ln.replace("start_ns=100000000", "start_ns=100000001") for ln in lines],
            [ln.replace("stage=draw", "stage=publish") for ln in lines],
            lines + ["I/LumenWallpaperStages: malformed"],
            [],
        ):
            with self.subTest(candidate=candidate[:1]):
                with self.assertRaises(ValueError):
                    parse_stages("\n".join(candidate))

    def test_archive_guard(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / ".git").mkdir()
            with self.assertRaises(ValueError):
                patch_archive(root)

    def test_anchor_guard(self):
        for source in ("absent", "x x"):
            with self.assertRaises(ValueError):
                checked_replace(source, "x", "y")


if __name__ == "__main__":
    unittest.main()
