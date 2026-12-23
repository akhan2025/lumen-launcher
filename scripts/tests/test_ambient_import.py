"""Synthetic host-only tests of the enrolled-device import command boundary."""
import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
spec = importlib.util.spec_from_file_location("ambient_import", SCRIPTS / "install-ambient-pack.py")
importer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(importer)


class AmbientImport(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.state = self.root / "state"
        self.state.mkdir()
        self.snapshot = self.root / "snapshot"
        self.snapshot.mkdir()
        (self.state / "migration.json").write_text(json.dumps({"installed": True, "smoked": True}))
        self.entries = [
            {"id": "synthetic-a", "thumbnailSha256": "0" * 64},
            {"id": "synthetic-b"},
        ]
        self.calls = []
        for name in ("configure_target", "identity", "validate", "shell", "adb"):
            mock = patch.object(importer, name, side_effect=lambda *args, name=name: self.calls.append((name, *args)))
            self.addCleanup(mock.stop)
            mock.start()

    def test_paths_are_manifest_only(self):
        self.assertEqual(list(importer.artwork_paths(self.entries)), [
            "synthetic-a.jpg", "thumbs/synthetic-a.jpg", "synthetic-b.jpg"
        ])

    def test_validate_first_stage_all_before_promotion_and_manifest_last(self):
        importer.transfer(self.snapshot, self.entries, self.state)
        self.assertEqual([event[0] for event in self.calls[:3]], ["configure_target", "identity", "validate"])
        pushes = [event for event in self.calls if event[:2] == ("adb", "push")]
        moves = [event for event in self.calls if event[:3] == ("shell", "mv", "-f")]
        self.assertEqual(len(pushes), 4)
        self.assertEqual(len(moves), 4)
        self.assertTrue(all("/.incoming-" in event[-1] for event in pushes))
        self.assertTrue(all(self.calls.index(push) < self.calls.index(moves[0]) for push in pushes))
        self.assertEqual(moves[-1][-1], importer.DEST + "/catalog.json")
        self.assertFalse(any("provenance.json" in str(event) for event in self.calls))
        self.assertFalse(any(event[:2] == ("shell", "rm") for event in self.calls))

    def test_identity_failure_never_writes(self):
        importer.validate.side_effect = RuntimeError("wrong enrolled hardware")
        with self.assertRaises(RuntimeError):
            importer.transfer(self.snapshot, self.entries, self.state)
        importer.shell.assert_not_called()
        importer.adb.assert_not_called()

    def test_incomplete_upload_never_promotes(self):
        importer.adb.side_effect = RuntimeError("transfer failed")
        with self.assertRaises(RuntimeError):
            importer.transfer(self.snapshot, self.entries, self.state)
        self.assertFalse(any(event[:3] == ("shell", "mv", "-f") for event in self.calls))

    def test_unstaged_app_never_writes(self):
        (self.state / "migration.json").write_text(json.dumps({"installed": True, "smoked": False}))
        with self.assertRaises(RuntimeError):
            importer.transfer(self.snapshot, self.entries, self.state)
        importer.shell.assert_not_called()
        importer.adb.assert_not_called()


if __name__ == "__main__":
    unittest.main()
