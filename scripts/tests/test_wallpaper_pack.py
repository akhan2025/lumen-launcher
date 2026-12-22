"""Offline validator contract, independent of ADB or real image packs."""
import base64
import json
import hashlib
import pathlib
import subprocess
import sys
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parents[1] / "validate-wallpaper-pack.py"
# A tiny synthetic JPEG, not photograph content. The fixture is generated from
# a constant-colour image in standard JPEG format and has no personal metadata.
JPEG = base64.b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0a"
    "HBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIy"
    "MjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAAEAAgDASIA"
    "AhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQA"
    "AAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3"
    "ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWm"
    "p6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEA"
    "AwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSEx"
    "BhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElK"
    "U1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3"
    "uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwCWiiiv"
    "YPLP/9k="
)


class WallpaperPack(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = pathlib.Path(self.temp.name)
        self.pack = self.root / "wallpapers"
        (self.pack / "thumbs").mkdir(parents=True)
        (self.pack / "alpine.jpg").write_bytes(JPEG)
        (self.pack / "thumbs" / "alpine.jpg").write_bytes(JPEG)

    def run_validator(self, *args):
        result = subprocess.run(
            [sys.executable, str(SCRIPT), "--pack", str(self.root), *args],
            capture_output=True, text=True,
        )
        return result, json.loads(result.stdout)

    def test_pack_with_missing_credits_is_valid_but_warns(self):
        result, report = self.run_validator()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(report["counts"]["landscapes"], 1)
        self.assertTrue(any("provenance" in warning.lower() for warning in report["warnings"]))

    def test_rejects_invalid_missing_and_orphan_preview(self):
        (self.pack / "alpine.jpg").write_bytes(b"\xff\xd8not a JPEG\xff\xd9")
        (self.pack / "thumbs" / "alpine.jpg").unlink()
        (self.pack / "thumbs" / "forest.jpg").write_bytes(JPEG)
        result, report = self.run_validator()
        self.assertNotEqual(result.returncode, 0)
        self.assertGreaterEqual(len(report["errors"]), 3)

    def test_strict_provenance_requires_complete_matching_record(self):
        result, report = self.run_validator("--require-provenance")
        self.assertNotEqual(result.returncode, 0)
        (self.pack / "alpine.credit.txt").write_text("Synthetic photographer")
        entry = {
            "id": "alpine", "title": "Synthetic Alpine fixture",
            "category": "landscapes", "creator": "Synthetic photographer",
            "source_page": "https://example.invalid/source", "license": "Test fixture",
            "license_url": "https://example.invalid/rights",
            "retrieved_on": "2026-12-21", "modifications": "None",
            "jpeg_sha256": hashlib.sha256(JPEG).hexdigest(),
        }
        (self.root / "provenance.json").write_text(json.dumps({"photos": [entry]}))
        result, report = self.run_validator("--require-provenance")
        self.assertEqual(result.returncode, 0, report["errors"])
        stale = dict(entry, jpeg_sha256="0" * 64)
        (self.root / "provenance.json").write_text(json.dumps({"photos": [stale]}))
        result, report = self.run_validator("--require-provenance")
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(any("digest" in error for error in report["errors"]))
        (self.root / "provenance.json").write_text(json.dumps({"photos": [entry, entry]}))
        result, report = self.run_validator("--require-provenance")
        self.assertNotEqual(result.returncode, 0)

    def test_symlink_and_duplicate_photo_rejected_or_reported(self):
        (self.pack / "forest.jpg").write_bytes(JPEG)
        (self.pack / "thumbs" / "forest.jpg").write_bytes(JPEG)
        (self.pack / "coast.jpg").symlink_to(self.pack / "forest.jpg")
        (self.pack / "thumbs" / "coast.jpg").write_bytes(JPEG)
        result, report = self.run_validator()
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(any("symlink" in issue.lower() for issue in report["errors"]))
        self.assertTrue(any("byte-identical" in warning for warning in report["warnings"]))

    def test_large_dimensions_and_control_character_credit_fail(self):
        # Change dimensions in the frame header, not in entropy data.
        raw = bytearray(JPEG)
        frame = JPEG.index(b"\xff\xc0")
        raw[frame + 5:frame + 7] = (6000).to_bytes(2, "big")
        raw[frame + 7:frame + 9] = (6000).to_bytes(2, "big")
        (self.pack / "alpine.jpg").write_bytes(raw)
        (self.pack / "alpine.credit.txt").write_text("Creator\u202eName", encoding="utf-8")
        result, report = self.run_validator()
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(any("24 megapixels" in error for error in report["errors"]))
        self.assertTrue(any("credit" in error for error in report["errors"]))


if __name__ == "__main__":
    unittest.main()
