"""Offline fixture tests for the optional Pillow-based local curator."""
import hashlib
import importlib.util
from io import BytesIO
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

try:
    from PIL import Image
except ImportError:
    raise unittest.SkipTest("Optional curator tests require Pillow")

SPEC = importlib.util.spec_from_file_location(
    "curator", Path(__file__).resolve().parents[1]/"prepare-curated-ambient-pack.py")
curator = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(curator)


class CuratorTest(unittest.TestCase):
    def setUp(self):
        self.candidate = ["landscapes", "mock-mountain", "commons", "Fixture.jpg", "Fixture mountain"]
        self.info = {
            "extmetadata": {k:{"value":v} for k,v in {
                "LicenseShortName":"CC BY-SA 4.0", "LicenseUrl":"https://creativecommons.org/licenses/by-sa/4.0",
                "Artist":'<a href="https://example.org">Fixture author</a>',
                "ObjectName":"Fixture original title", "Restrictions":""
            }.items()},
            "mime":"image/jpeg", "size":10000,
            "descriptionurl":"https://commons.wikimedia.org/wiki/File:Fixture.jpg",
            "url":"https://upload.wikimedia.org/fixture.jpg",
        }

    def test_explicit_license_and_credit(self):
        record = curator.commons_record(self.candidate, self.info)
        self.assertEqual(record["credit"], "Fixture author · CC BY-SA 4.0")
        self.assertEqual(record["license_url"], "https://creativecommons.org/licenses/by-sa/4.0/")

    def test_reject_unknown_license_and_restrictions(self):
        self.info["extmetadata"]["LicenseShortName"]["value"] = "unknown"
        with self.assertRaises(ValueError):
            curator.commons_record(self.candidate, self.info)
        self.info["extmetadata"]["LicenseShortName"]["value"] = "CC BY-SA 4.0"
        self.info["extmetadata"]["Restrictions"]["value"] = "Additional rights restriction"
        with self.assertRaises(ValueError):
            curator.commons_record(self.candidate, self.info)

    def test_reject_non_https_non_source_hosts(self):
        for url in ("https://example.invalid/img", "http://commons.wikimedia.org/img",
                    "https://commons.wikimedia.org@localhost/image", "https://commons.wikimedia.org:8080/image"):
            self.assertFalse(curator.valid_source(url))
        self.assertTrue(curator.valid_source("https://commons.wikimedia.org/img"))

    def test_prepare_preserves_portrait_and_links_hashes(self):
        src = Image.new("RGB", (1200, 1600), "darkgreen")
        raw = BytesIO()
        src.save(raw, "JPEG", quality=90)
        record = curator.commons_record(self.candidate, self.info)
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp)
            (dest/"thumbs").mkdir()
            with patch.object(curator, "request_bytes", return_value=raw.getvalue()):
                e, p = curator.prepare(record, dest)
            for path, digest, maximum in (
                (dest/"mock-mountain.jpg", e["sha256"], (2560, 1440)),
                (dest/"thumbs"/"mock-mountain.jpg", e["thumbnailSha256"], (320, 180))):
                self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), digest)
                with Image.open(path) as photo:
                    self.assertLessEqual(photo.width, maximum[0])
                    self.assertLessEqual(photo.height, maximum[1])
                    self.assertAlmostEqual(photo.width/photo.height, 3/4, places=2)
            self.assertEqual(e["sha256"], p["sha256"])
            self.assertEqual(hashlib.sha256(raw.getvalue()).hexdigest(), p["source_sha256"])


if __name__ == "__main__":
    unittest.main()
