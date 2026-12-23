"""Host-only coverage: no ADB invocation, Gradle, SDK, or TV."""
import hashlib
import json
import shutil
import tempfile
import unittest
from pathlib import Path

from export_profile import app_profile, export
from guard_profile_device import verify_device, verify_empty, verify_environment
from prepare_profile import prepare

REPO = Path(__file__).resolve().parents[2]
SHA = "a" * 40
FIXTURE_FILES = (
    "settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/java/app/lumen/tv/HomeActions.kt",
    "app/src/main/java/app/lumen/tv/ui/WallpaperBackground.kt",
    "app/src/main/java/app/lumen/tv/ui/FocusTile.kt",
)
COMPLETE = "\n".join((
    "HLapp/lumen/tv/MainActivity;->onCreate()V",
    "HLapp/lumen/tv/ui/HomeScreenKt;->HomeScreen()V",
    "HLapp/lumen/tv/ui/AmbientExperienceKt;->AmbientExperience()V",
))


class GeneratorTest(unittest.TestCase):
    def archive(self, root):
        for rel in FIXTURE_FILES:
            dst = root / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(REPO / rel, dst)

    def test_prepare_actual_archive_preserves_working_sources(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.archive(root)
            originals = {rel: (REPO / rel).read_bytes() for rel in FIXTURE_FILES}
            prepare(root, SHA, REPO / "scripts/benchmark/prepare.py")
            self.assertIn('include(":baseline-profile")', (root / "settings.gradle.kts").read_text())
            self.assertIn('id("androidx.baselineprofile") version "1.3.4"', (root / "build.gradle.kts").read_text())
            app = (root / "app/build.gradle.kts").read_text()
            for expected in ("mergeIntoMain = true", "automaticGenerationDuringBuild = false",
                             'include("app.lumen.tv.**")',
                             'baselineProfile(project(":baseline-profile"))',
                             'signingConfig = signingConfigs.getByName("debug")'):
                self.assertIn(expected, app)
            manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
            for expected in ("android.intent.category.HOME", "android.intent.category.LEANBACK_LAUNCHER",
                             "android.intent.category.LAUNCHER", "BenchmarkActivity"):
                self.assertIn(expected, manifest)
            self.assertIn("class ProfileJourneys", (root / "baseline-profile/src/main/java/app/lumen/tv/profileproducer/ProfileJourneys.kt").read_text())
            # The profile-only window-aware probe lives in the fixture helper,
            # not normal app output or the reusable timing producer.
            tile = (root / "app/src/main/java/app/lumen/tv/ui/FocusTile.kt").read_text()
            fixture = (root / "app/src/main/java/app/lumen/tv/BenchmarkActivity.kt").read_text()
            self.assertIn("app.lumen.tv.profileFixtureFocus(label, focused)", tile)
            self.assertNotIn("benchmarkFocusProbe?.invoke", tile)
            self.assertIn("LocalWindowInfo.current.isWindowFocused", fixture)
            self.assertIn("DisposableEffect(active, label)", fixture)
            self.assertIn("if (active) emit(false)", fixture)
            self.assertIn("elapsedRealtimeNanos()", fixture)
            self.assertEqual(SHA, json.loads((root / "lumen-profile-source.json").read_text())["source_sha"])
            self.assertEqual(originals, {rel: (REPO / rel).read_bytes() for rel in FIXTURE_FILES})
            with self.assertRaises(ValueError):
                prepare(root, SHA, REPO / "scripts/benchmark/prepare.py")

    def test_remote_route_is_shell_only_and_asserts_every_target(self):
        journey = (REPO / "scripts/profile/ProfileJourneys.kt.template").read_text()
        self.assertIn("enum class RemoteKey { DPAD_RIGHT, DPAD_LEFT, DPAD_DOWN, DPAD_UP, DPAD_CENTER, BACK }", journey)
        self.assertIn('device.executeShellCommand("input keyevent KEYCODE_${key.name}")', journey)
        self.assertNotIn("device.press", journey)
        self.assertIn("val sentAt = remote(key)\n        requireFocus(target, sentAt, key.name)", journey)
        self.assertIn("active.values.singleOrNull()", journey)
        self.assertIn("current.second >= notBefore", journey)
        self.assertIn("LumenProfileFocus:I", journey)
        self.assertIn('move(RemoteKey.BACK, "All apps")', journey)
        self.assertIn('move(RemoteKey.BACK, "Landscapes")', journey)
        for key, photo in (("DPAD_CENTER", "Matterhorn at twilight"),
                           ("DPAD_LEFT", "Cape Blanco"), ("DPAD_RIGHT", "Matterhorn at twilight")):
            self.assertIn(f'remote(RemoteKey.{key})\n            requirePhoto("{photo}", RemoteKey.{key})', journey)
        self.assertIn('move(RemoteKey.BACK, "Ambient gallery")', journey)

    def test_reject_checkout_and_invalid_sha_before_mutation(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.archive(root)
            (root / ".git").mkdir()
            with self.assertRaises(ValueError):
                prepare(root, SHA, REPO / "scripts/benchmark/prepare.py")
            (root / ".git").rmdir()
            with self.assertRaises(ValueError):
                prepare(root, "main", REPO / "scripts/benchmark/prepare.py")
            self.assertNotIn("baseline-profile", (root / "settings.gradle.kts").read_text())

    def test_export_filters_dependencies_fixture_and_checks_coverage(self):
        raw = COMPLETE + "\nHLandroidx/compose/ui/Foo;->m()V\nHLapp/lumen/tv/BenchmarkActivity;->seed()V\n"
        raw += "HLapp/lumen/tv/BenchmarkActivityKt;->profileFixtureFocus()V\n"
        result = app_profile(raw)
        self.assertNotIn("profileFixtureFocus", result)
        self.assertNotIn("androidx", result)
        self.assertNotIn("BenchmarkActivity", result)
        self.assertEqual(3, len(result.splitlines()))
        for raw in ("not HRF", "HLapp/lumen/tv/MainActivity;->onCreate()V", ""):
            with self.subTest(raw=raw), self.assertRaises(ValueError):
                app_profile(raw)

    def export_fixture(self, root):
        path = root / "app/src/main/generated/baselineProfiles/baseline-prof.txt"
        path.parent.mkdir(parents=True)
        (root / "lumen-profile-source.json").write_text(json.dumps({
            "source_sha": SHA, "benchmark_version": "1.3.4", "fixture": "synthetic",
            "fixture_sha256": "b" * 64, "journey_sha256": "c" * 64,
        }))
        return path

    def test_export_large_dependency_profile_keeps_small_app_candidate(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            path = self.export_fixture(root)
            # Over the old 1.5 MB whole-file cap, with distinct valid dependency rules.
            raw = COMPLETE + "\n" + "\n".join(
                f"HLandroidx/compose/runtime/Dependency;->method{i:06d}()V"
                for i in range(32_000))
            path.write_text(raw)
            self.assertGreater(path.stat().st_size, 1_500_000)
            output = root / "result"
            export(root, output, SHA)
            expected = "\n".join(sorted(COMPLETE.splitlines())) + "\n"
            self.assertEqual(expected, (output / "baseline-prof.txt").read_text())
            evidence = json.loads((output / "evidence.json").read_text())
            self.assertEqual(path.stat().st_size, evidence["generated_profile_bytes"])
            self.assertEqual(len(expected.encode()), evidence["source_profile_bytes"])
            self.assertEqual(hashlib.sha256(expected.encode()).hexdigest(),
                             evidence["source_profile_sha256"])

    def test_export_rejects_oversized_app_candidate(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            path = self.export_fixture(root)
            path.write_text(COMPLETE + "\n" + "\n".join(
                f"HLapp/lumen/tv/Unrelated;->method{i:06d}WithLongName()V"
                for i in range(32_000)))
            self.assertGreater(path.stat().st_size, 1_500_000)
            output = root / "result"
            with self.assertRaisesRegex(ValueError, "App-owned profile exceeds"):
                export(root, output, SHA)
            self.assertFalse(output.exists())

    def test_export_distinguishes_missing_empty_symlink_and_input_limit(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            path = self.export_fixture(root)
            output = root / "result"
            with self.assertRaisesRegex(ValueError, "Generated profile missing"):
                export(root, output, SHA)
            path.touch()
            with self.assertRaisesRegex(ValueError, "Generated profile is empty"):
                export(root, output, SHA)
            path.unlink()
            target = root / "outside-profile.txt"
            target.write_text(COMPLETE)
            path.symlink_to(target)
            with self.assertRaisesRegex(ValueError, "Generated profile must be a regular file"):
                export(root, output, SHA)
            path.unlink()
            with path.open("wb") as stream:
                stream.truncate(16 * 1024 * 1024 + 1)
            with self.assertRaisesRegex(ValueError, "Generated profile exceeds raw input limit"):
                export(root, output, SHA)
            self.assertFalse(output.exists())

    def test_export_refuses_wrong_sha_and_exports_only_candidate(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.export_fixture(root).write_text(COMPLETE)
            output = root / "result"
            with self.assertRaises(ValueError):
                export(root, output, "b" * 40)
            self.assertFalse(output.exists())
            export(root, output, SHA)
            self.assertEqual({"baseline-prof.txt", "evidence.json"}, {p.name for p in output.iterdir()})
            data = json.loads((output / "evidence.json").read_text())
            self.assertEqual(3, data["app_rules"])
            self.assertIn("not packaged", data["status"])
            with self.assertRaises(ValueError):
                export(root, output, SHA)


class DeviceGuardTest(unittest.TestCase):
    def test_reject_nonlocal_wildcard_or_mismatched_adb_endpoint(self):
        good = {
            "ADB_SERVER_SOCKET": "tcp:5039",
            "ANDROID_ADB_SERVER_PORT": "5039",
            "ANDROID_SERIAL": "emulator-5560",
        }
        verify_environment(good)
        for key, value in (
            ("ADB_SERVER_SOCKET", "tcp:127.0.0.1:5039"),
            ("ADB_SERVER_SOCKET", "tcp:5037"),
            ("ADB_SERVER_SOCKET", ""),
            ("ANDROID_ADB_SERVER_PORT", "5037"),
            ("ANDROID_ADB_SERVER_ADDRESS", "127.0.0.1"),
            ("ANDROID_SERIAL", "unexpected"),
        ):
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                verify_environment({**good, key: value})

    def test_before_boot_requires_successful_empty_server_enumeration(self):
        verify_empty(lambda *args: "List of devices attached\r\n\r\n")
        for reply in ("", "unexpected", "physical\tdevice\n",
                      "List of devices attached\nphysical\toffline\n",
                      "List of devices attached\nemulator-5560\tdevice\n"):
            with self.subTest(reply=reply), self.assertRaises(ValueError):
                verify_empty(lambda *args: reply)

    def verify(self, overrides=None):
        replies = {
            ("devices",): "List of devices attached\nemulator-5560\tdevice\n",
            ("-s", "emulator-5560", "emu", "avd", "name"): "lumen-profile\r\nOK\r\n",
            ("-s", "emulator-5560", "shell", "getprop", "ro.kernel.qemu"): "1\n",
            ("-s", "emulator-5560", "shell", "getprop", "ro.build.version.sdk"): "34\n",
            ("-s", "emulator-5560", "shell", "getprop", "ro.product.cpu.abi"): "x86\n",
            ("-s", "emulator-5560", "shell", "getprop", "sys.boot_completed"): "1\n",
            ("-s", "emulator-5560", "shell", "pm", "has-feature", "android.software.leanback"): "true\n",
        }
        replies.update(overrides or {})
        verify_device(lambda *args: replies[args])

    def test_only_expected_emulator(self):
        self.verify()

    def test_reject_any_unexpected_target_or_environment(self):
        for overrides in (
            {("devices",): "List of devices attached\nemulator-5560\tdevice\nphysical\toffline\n"},
            {("devices",): "unexpected\nemulator-5560\tdevice\n"},
            {("devices",): "List of devices attached\nphysical\tdevice\n"},
            {("-s", "emulator-5560", "emu", "avd", "name"): "other\nOK"},
            {("-s", "emulator-5560", "shell", "getprop", "ro.kernel.qemu"): "0"},
            {("-s", "emulator-5560", "shell", "getprop", "ro.build.version.sdk"): "33"},
            {("-s", "emulator-5560", "shell", "pm", "has-feature", "android.software.leanback"): "false"},
        ):
            with self.subTest(overrides=overrides), self.assertRaises(ValueError):
                self.verify(overrides)
