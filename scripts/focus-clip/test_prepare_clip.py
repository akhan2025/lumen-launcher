import tempfile
import unittest
from pathlib import Path

from prepare_clip import DECLARATION, INNER, PIN, SOURCE, SWITCH, TEST, patch_source, prepare


class ClipPreparationTest(unittest.TestCase):
    def setUp(self):
        self.source = "package fake\n" + DECLARATION + ") { " + INNER + " }\n"

    def test_switch_defaults_to_existing_double_clip(self):
        changed = patch_source(self.source)
        self.assertIn("staticCompositionLocalOf { true }", changed)
        self.assertIn(SWITCH, changed)
        self.assertEqual(changed.replace(
            "internal val LocalBenchmarkInnerClip = staticCompositionLocalOf { true }\n\n", ""
        ).replace(SWITCH, INNER), self.source)

    def test_drift_fails_closed(self):
        for bad in (self.source.replace(INNER, "other"), self.source + INNER,
                    self.source + "LocalBenchmarkInnerClip"):
            with self.assertRaises(ValueError):
                patch_source(bad)

    def test_archive_only_and_pin(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / SOURCE).parent.mkdir(parents=True)
            (root / SOURCE).write_text(self.source)
            (root / "app/src/main/AndroidManifest.xml").write_text("synthetic manifest")
            (root / "app/build.gradle.kts").write_text("not pinned")
            with self.assertRaises(ValueError):
                prepare(root, "test")
            (root / "app/build.gradle.kts").write_text(PIN)
            (root / ".git").mkdir()
            with self.assertRaises(ValueError):
                prepare(root, "test")
            self.assertEqual((root / SOURCE).read_text(), self.source)
            (root / ".git").rmdir()
            digest = prepare(root, "test")
            self.assertEqual(len(digest), 64)
            self.assertEqual((root / TEST).read_text(), "test")
            self.assertIn(SWITCH, (root / SOURCE).read_text())
            with self.assertRaises(ValueError):
                prepare(root, "test")
