"""Synthetic local catalog validation, no device, network, or private images."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from test_wallpaper_pack import JPEG


SCRIPT = Path(__file__).resolve().parents[1] / "validate-ambient-pack.py"
DIGEST = hashlib.sha256(JPEG).hexdigest()


class AmbientPack(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.pack = Path(self.temp.name) / "ambient"
        (self.pack / "thumbs").mkdir(parents=True)
        (self.pack / "demo.jpg").write_bytes(JPEG)
        (self.pack / "thumbs" / "demo.jpg").write_bytes(JPEG)
        self.record = dict(id="demo", title="Synthetic artwork", creator="Synthetic artist",
                           credit="Test only", category="fine-art", bytes=len(JPEG), sha256=DIGEST,
                           thumbnailBytes=len(JPEG), thumbnailSha256=DIGEST)
        self.write_manifest([self.record])

    def write_manifest(self, records):
        (self.pack / "catalog.json").write_text(json.dumps(dict(version=1, entries=records)))

    def run_validator(self, *args, success=True):
        result = subprocess.run([sys.executable, str(SCRIPT), "--pack", str(self.pack), *args],
                                capture_output=True, text=True)
        report = json.loads(result.stdout)
        self.assertEqual(result.returncode == 0, success, report)
        self.assertEqual(report["valid"], success)
        self.assertNotIn("Synthetic artist", result.stdout)
        return report

    def test_more_than_fixed_home_ids(self):
        entries = []
        for i in range(40):
            slug = f"entry-{i}"
            (self.pack / f"{slug}.jpg").write_bytes(JPEG)
            entry = dict(self.record, id=slug)
            del entry["thumbnailBytes"]
            del entry["thumbnailSha256"]
            entries.append(entry)
        self.write_manifest(entries)
        report = self.run_validator()
        self.assertEqual(report["photos"], 40)
        self.assertEqual(report["categories"]["fine-art"], 40)

    def test_duplicate_path_unknown_category_control_char_and_missing_thumbnail(self):
        for entries in ([self.record, self.record],
                        [dict(self.record, id="../escape")],
                        [dict(self.record, category="all")],
                        [dict(self.record, creator="A\u202eB")],
                        [dict(self.record, thumbnailBytes=0)]):
            self.write_manifest(entries)
            self.run_validator(success=False)
        self.write_manifest([self.record])
        (self.pack / "thumbs" / "demo.jpg").unlink()
        self.run_validator(success=False)

    def test_same_size_replacement_and_oversized_dimensions_rejected(self):
        damaged = bytearray(JPEG)
        damaged[-3] ^= 1
        (self.pack / "demo.jpg").write_bytes(damaged)
        self.assertIn("digest", self.run_validator(success=False)["error"])
        raw = bytearray(JPEG)
        frame = JPEG.index(b"\xff\xc0")
        raw[frame + 5:frame + 7] = (6000).to_bytes(2, "big")
        raw[frame + 7:frame + 9] = (6000).to_bytes(2, "big")
        (self.pack / "demo.jpg").write_bytes(raw)
        self.write_manifest([dict(self.record, sha256=hashlib.sha256(raw).hexdigest())])
        self.assertIn("dimensions", self.run_validator(success=False)["error"])

    def test_symlink_to_valid_local_image_rejected(self):
        (self.pack / "demo.jpg").rename(self.pack / "elsewhere.jpg")
        (self.pack / "demo.jpg").symlink_to(self.pack / "elsewhere.jpg")
        self.assertIn("symlink", self.run_validator(success=False)["error"])

    def test_manifest_bounds_invalid_utf8_and_duplicate_json_fields(self):
        manifest = self.pack / "catalog.json"
        for content in (b" " * (256 * 1024 + 1), b"\xff", b'{"version":1,"version":1,"entries":[]}'):
            manifest.write_bytes(content)
            self.run_validator(success=False)
        self.write_manifest([self.record] * 513)
        self.run_validator(success=False)

    def test_strict_provenance_binds_every_id_and_digest(self):
        self.run_validator("--require-provenance", success=False)
        record = dict(id="demo", sha256=DIGEST, source_page="https://example.invalid/art",
                      license="Test fixture", license_url="https://example.invalid/license",
                      retrieved_on="2026-12-21")
        (self.pack / "provenance.json").write_text(json.dumps({"photos": [record]}))
        self.run_validator("--require-provenance")
        (self.pack / "provenance.json").write_text(json.dumps({"photos": [dict(record, sha256="0" * 64)]}))
        self.assertIn("digest", self.run_validator("--require-provenance", success=False)["error"])


if __name__ == "__main__":
    unittest.main()
