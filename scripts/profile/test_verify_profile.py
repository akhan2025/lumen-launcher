import tempfile
import unittest
import zipfile
from pathlib import Path

from verify_profile import app_methods, check_source, packed_profiles, verify

MAIN = "HSLapp/lumen/tv/MainActivity;->onCreate()V"
HOME = "HLapp/lumen/tv/ui/HomeScreenKt;->HomeScreen()V"
AMBIENT = "HLapp/lumen/tv/ui/AmbientExperienceKt;->AmbientExperience()V"
LIBRARY = "HLandroidx/compose/runtime/Composer;->skip()V"
SOURCE = "\n".join([MAIN, HOME, AMBIENT])


class ProfileGateTest(unittest.TestCase):
    def apk(self, directory, name, payload):
        p = Path(directory) / name
        with zipfile.ZipFile(p, "w") as z:
            z.writestr("assets/dexopt/baseline.prof", b"pro\0" + payload)
            z.writestr("assets/dexopt/baseline.profm", b"prm\0" + b"0000")
        return p

    def test_counts_distinct_app_methods_ignoring_flags_and_dependencies(self):
        self.assertEqual(app_methods(MAIN + "\n" + MAIN[1:] + "\n" + LIBRARY),
                         {"Lapp/lumen/tv/MainActivity;->onCreate()V"})

    def test_rejects_incomplete_journeys(self):
        for source in ("", LIBRARY, MAIN, MAIN + "\n" + HOME):
            with self.subTest(source=source), self.assertRaises(ValueError):
                check_source(source)

    def test_rejects_fixture_rules_and_unknown_syntax(self):
        for line in ("HLapp/lumen/tv/BenchmarkActivity;->onCreate()V",
                     "HSPLapp/lumen/tv/FocusKt;->benchmarkFocusProbe()V", "not a profile"):
            with self.subTest(line=line), self.assertRaises(ValueError):
                app_methods(line)

    def test_rejects_missing_or_wrong_profile(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "absent.apk"
            with zipfile.ZipFile(p, "w") as z:
                z.writestr("classes.dex", b"fake")
            with self.assertRaises(ValueError):
                packed_profiles(p)
            with zipfile.ZipFile(p, "w") as z:
                z.writestr("assets/dexopt/baseline.prof", b"bad-header")
                z.writestr("assets/dexopt/baseline.profm", b"prm\0" + b"0000")
            with self.assertRaises(ValueError):
                packed_profiles(p)

    def test_accepts_extra_app_rules_and_changed_profile(self):
        with tempfile.TemporaryDirectory() as tmp:
            control = self.apk(tmp, "control.apk", b"base")
            candidate = self.apk(tmp, "candidate.apk", b"next")
            result = verify(SOURCE, LIBRARY, SOURCE, control, candidate)
            self.assertEqual(result["new_app_methods"], 3)
            self.assertEqual(result["source_journey_method_counts"],
                             {"startup": 1, "home": 1, "ambient": 1})

    def test_rejects_dependency_only_or_flag_only_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            control = self.apk(tmp, "control.apk", b"base")
            candidate = self.apk(tmp, "candidate.apk", b"next")
            for decoded in (LIBRARY, MAIN[1:]):
                with self.subTest(decoded=decoded), self.assertRaises(ValueError):
                    verify(SOURCE, MAIN, decoded, control, candidate)

    def test_rejects_unchanged_compiled_profile(self):
        with tempfile.TemporaryDirectory() as tmp:
            control = self.apk(tmp, "control.apk", b"base")
            candidate = self.apk(tmp, "candidate.apk", b"base")
            with self.assertRaises(ValueError):
                verify(SOURCE, LIBRARY, SOURCE, control, candidate)


if __name__ == "__main__":
    unittest.main()
