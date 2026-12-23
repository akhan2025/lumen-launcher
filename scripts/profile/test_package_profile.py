"""Host regression checks for the packaging evidence boundary."""
import copy
import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

from package_profile import validate_source, release_manifest, shared_dependencies, SOURCE
from verify_manifest import ANDROID

ROOT = Path(__file__).resolve().parents[2]
PROFILE = (ROOT / SOURCE).read_bytes()
PROVENANCE = json.loads((ROOT / "scripts/profile/profile_provenance.json").read_text())


class PackageProfileTest(unittest.TestCase):
    def test_reviewed_generation_artifact_matches_provenance(self):
        self.assertEqual(validate_source(PROFILE, PROVENANCE),
                         {"startup": 107, "home": 245, "ambient": 258})

    def test_rejects_mismatch_and_missing_coverage(self):
        for field, value in (("source_profile_sha256", "0" * 64),
                             ("source_profile_bytes", 0),
                             ("source_sha", "not-a-commit"),
                             ("artifact_id", 0),
                             ("source_journey_method_counts", {"startup": 107})):
            with self.subTest(field=field), self.assertRaises(ValueError):
                validate_source(PROFILE, {**PROVENANCE, field: value})
        for text in (b"", b"HLapp/lumen/tv/MainActivity;->onCreate()V\n",
                     PROFILE + b"HLandroidx/compose/runtime/Foo;->m()V\n",
                     PROFILE + b"HLapp/lumen/tv/BenchmarkActivity;->m()V\n"):
            with self.subTest(size=len(text)), self.assertRaises(ValueError):
                validate_source(text, {**PROVENANCE,
                    "source_profile_bytes": len(text),
                    "source_profile_sha256": hashlib.sha256(text).hexdigest()})

    def test_both_arms_need_shared_dependency_methods(self):
        lib = "HLandroidx/compose/runtime/Foo;->m()V"
        app = "HLapp/lumen/tv/MainActivity;->onCreate()V"
        result = shared_dependencies(lib, lib + "\n" + app)
        self.assertEqual(result["shared_dependency_methods"], 1)
        for ctrl, cand in ((app, lib), (lib, app), (lib, lib.replace("Foo", "Bar"))):
            with self.subTest(ctrl=ctrl, cand=cand), self.assertRaises(ValueError):
                shared_dependencies(ctrl, cand)

    def test_release_manifest_rejects_fixture_and_experiment_flags(self):
        original = ElementTree.parse(ROOT / "app/src/main/AndroidManifest.xml")
        original.getroot().set("package", "app.lumen.tv")
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "AndroidManifest.xml"
            original.write(path, encoding="unicode")
            release_manifest(path)
            for variant in ("debuggable", "profileable", "fixture", "phone-category"):
                manifest = copy.deepcopy(original)
                app = manifest.getroot().find("application")
                if variant == "debuggable":
                    app.set(ANDROID + "debuggable", "true")
                elif variant == "profileable":
                    ElementTree.SubElement(app, "profileable", {ANDROID + "shell": "true"})
                elif variant == "fixture":
                    ElementTree.SubElement(app, "activity", {ANDROID + "name": ".BenchmarkActivity"})
                else:
                    ElementTree.SubElement(app.find("activity/intent-filter"), "category",
                                            {ANDROID + "name": "android.intent.category.LAUNCHER"})
                manifest.write(path, encoding="unicode")
                with self.subTest(variant=variant), self.assertRaises(ValueError):
                    release_manifest(path)
