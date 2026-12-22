import json
import os
import shutil
from pathlib import Path
import subprocess
import tempfile
import unittest

from apk_fixture import write_apk

SCRIPTS = Path(__file__).resolve().parents[1]
MAIN = "app.lumen.tv/.MainActivity"
STOCK = "com.google.android.apps.tv.launcherx"
ORIGINAL = "com.example.home/.Home"
SERVICE = "com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService"
OTHERS = ["org.example/.Reader", SERVICE + "Other"]
SERVICES = ":".join([OTHERS[0], SERVICE, OTHERS[1]])


class Migration(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.apk = self.root / "CI artifact.apk"
        write_apk(self.apk, "app.lumen.tv")
        (self.root / "adb").symlink_to(SCRIPTS / "tests/fake_adb.py")
        self.device = self.root / "device.json"
        self.device.write_text(json.dumps(dict(online="device", model="XR-55X90J", hardware="tv-A",
                user="0", home=ORIGINAL, original=ORIGINAL, stock=0, accessibility_enabled="1",
                enabled_accessibility_services=SERVICES, resumed=ORIGINAL, log=[])))
        self.env = dict(os.environ, PATH=str(self.root) + ":" + os.environ["PATH"],
                        FAKE_DEVICE=str(self.device), LUMEN_STATE_DIR=str(self.root / "state"),
                        LUMEN_ADB_SERIAL="test-tv-adb", LUMEN_EXPECTED_MODEL="XR-55X90J")

    def state(self):
        return json.loads(self.device.read_text())

    def change(self, **keys):
        self.device.write_text(json.dumps(dict(self.state(), **keys)))

    def call(self, name, *args, ok=True):
        path = SCRIPTS / (name + ".sh")
        self.assertTrue(path.exists(), f"missing {name} entry point")
        result = subprocess.run(["bash", str(path), *args], env=self.env, capture_output=True, text=True)
        self.assertEqual(result.returncode == 0, ok, result.stdout + result.stderr)

    def install(self, ok=True):
        self.call("install", "--apk", str(self.apk), ok=ok)

    def stage(self):
        self.install()
        self.call("smoke")

    def baseline(self, services=SERVICES, flag="1", stock=0):
        d = self.state()
        self.assertEqual((d["home"], d["stock"], d["enabled_accessibility_services"], d["accessibility_enabled"]),
                         (ORIGINAL, stock, services, flag))

    def test_target(self):
        self.call("install", "--serial", "wrong", "--apk", str(self.apk), ok=False)
        for key, value in [("online","offline"), ("model","other"), ("user","10"),
                           ("sdk","30"), ("not_tv", True), ("missing_stock", True), ("hardware", "unknown")]:
            before = self.state().get(key)
            self.change(**{key:value})
            self.install(ok=False)
            if before is None:
                current = self.state()
                current.pop(key, None)
                self.device.write_text(json.dumps(current))
            else:
                self.change(**{key:before})
        self.assertFalse(any(c.startswith(("install", "pm grant", "appops set")) for c in self.state()["log"]))

    def test_requires_explicit_target_and_expected_model_before_any_adb(self):
        for key in ("LUMEN_ADB_SERIAL", "LUMEN_EXPECTED_MODEL"):
            previous = self.env.pop(key)
            self.change(log=[])
            self.install(ok=False)
            self.assertEqual(self.state()["log"], [])
            self.env[key] = previous
        self.change(log=[])
        self.call("install", "--serial", "conflicting-device", "--apk", str(self.apk), ok=False)
        self.assertEqual(self.state()["log"], [])
        self.env.pop("LUMEN_ADB_SERIAL")
        self.call("install", "--serial", "test-tv-adb", "--apk", str(self.apk))
        self.assertTrue(any(c.startswith("install") for c in self.state()["log"]))

    def test_matching_explicit_model_allows_other_google_tv_model(self):
        self.change(model="Other Google TV")
        self.env["LUMEN_EXPECTED_MODEL"] = "Other Google TV"
        self.stage()
        self.call("activate")
        self.call("restore")
        self.baseline()

    def test_staging_failure_blocks_activation(self):
        for failure in ["install -r " + str(self.apk.resolve()),
                        "appops set --user 0 app.lumen.tv GET_USAGE_STATS allow",
                        "pm grant --user 0 app.lumen.tv android.permission.READ_TV_LISTINGS"]:
            self.change(fail=failure)
            self.install(ok=False)
            self.call("activate", ok=False)
        self.install()
        self.call("activate", ok=False)
        self.change(fail="am start --user 0 -W -n " + MAIN)
        self.call("smoke", ok=False)
        self.call("activate", ok=False)
        self.assertFalse(any("set-home-activity" in c for c in self.state()["log"]))

    def test_activation_restore(self):
        self.stage()
        self.baseline()
        self.call("activate")
        self.assertEqual(self.state()["home"], MAIN)
        self.assertEqual(self.state()["enabled_accessibility_services"], ":".join(OTHERS))
        self.assertEqual(self.state()["accessibility_enabled"], "1")
        self.assertFalse(any("disable-user" in c for c in self.state()["log"]))
        self.stage()
        self.call("activate")
        self.apk.unlink()
        self.call("restore")
        self.call("restore")
        self.baseline()
        self.assertEqual(self.state()["resumed"], ORIGINAL)

    def test_redirect_keeps_stock_enabled_and_restores_accessibility(self):
        stock_home = STOCK + "/.home.HomeActivity"
        redirect = "app.lumen.tv/app.lumen.tv.service.HomeRedirectService"
        self.change(home=stock_home, original=stock_home, resumed=stock_home)
        self.stage()
        self.call("activate", "--redirect")
        active = self.state()
        self.assertEqual(active["home"], stock_home)
        self.assertEqual(active["stock"], 0)
        self.assertEqual(active["enabled_accessibility_services"], ":".join(OTHERS + [redirect]))
        self.assertEqual(active["resumed"], MAIN)
        self.assertFalse(any("disable-user" in c for c in active["log"]))
        self.call("restore")
        self.assertEqual(self.state()["enabled_accessibility_services"], SERVICES)
        self.assertEqual(self.state()["resumed"], stock_home)

    def test_redirect_failure_restores_existing_home_and_services(self):
        stock_home = STOCK + "/.home.HomeActivity"
        self.change(home=stock_home, original=stock_home, resumed=stock_home, redirect_failure=True)
        self.stage()
        self.call("activate", "--redirect", ok=False)
        d = self.state()
        self.assertEqual((d["home"], d["stock"], d["enabled_accessibility_services"], d["accessibility_enabled"], d["resumed"]),
                         (stock_home, 0, SERVICES, "1", stock_home))

    def test_rollback(self):
        self.stage()
        for condition in [dict(fail="cmd package set-home-activity --user 0 " + MAIN),
                          dict(fail="pm disable-user --user 0 " + STOCK),
                          dict(resolve_failure=True), dict(resume_failure=True)]:
            self.change(**condition)
            self.call("activate", "--disable-stock", ok=False)
            self.baseline()
            self.assertEqual(self.state()["resumed"], ORIGINAL)
            self.change(resolve_failure=False, resume_failure=False)

    def test_exact_restore(self):
        for services, flag, stock in [(None, None, 1), ("", "0", 0), (SERVICE, "1", 1)]:
            self.change(enabled_accessibility_services=services, accessibility_enabled=flag, stock=stock)
            self.stage()
            self.call("activate", "--disable-stock")
            self.assertEqual(self.state()["stock"], 3)
            self.assertEqual(self.state()["accessibility_enabled"], flag)
            self.call("restore")
            self.baseline(services, flag, stock)

    def test_invalid_snapshot_rejected(self):
        self.stage()
        saved = self.root / "state" / "migration.json"
        state = json.loads(saved.read_text())
        state["home"] = "$(touch " + str(self.root / "executed") + ")"
        saved.write_text(json.dumps(state))
        self.change(log=[])
        self.call("restore", ok=False)
        self.assertFalse((self.root / "executed").exists())
        self.assertFalse(any("set-home-activity" in c or "keyevent" in c for c in self.state()["log"]))

    def test_grant_text_error(self):
        self.change(text_error="appops set --user 0 app.lumen.tv GET_USAGE_STATS allow")
        self.install(ok=False)
        self.call("activate", ok=False)
        self.baseline()

    def test_restore_allows_saved_projectivy_home_override(self):
        self.stage()
        self.call("activate")
        self.change(projectivy_intercepts=True)
        self.call("restore")
        self.baseline()
        self.assertEqual(self.state()["resumed"], "com.spocky.projengmenu/.Launcher")

    def test_home_reclaim_after_key_dispatch_rolls_back(self):
        self.stage()
        self.change(delayed_reclaim=True)
        self.call("activate", ok=False)
        self.baseline()

    def test_last_service_removal_preserves_global_flag(self):
        self.change(enabled_accessibility_services=SERVICE, flag_follows_services=True)
        self.stage()
        self.call("activate")
        self.assertEqual(self.state()["accessibility_enabled"], "1")

    def test_performance_capture(self):
        self.stage()
        output = self.root / "perf"
        self.call("test-device", "--build-label", "fake release fixture", "--output", str(output))
        self.assertEqual(len(list(output.glob("cold-*.txt"))), 5)
        self.assertIn("TotalTime: 425", (output / "cold-5.txt").read_text())
        self.assertIn("fake release fixture", (output / "device.txt").read_text())
        self.assertIn("TOTAL PSS", (output / "post-scroll-memory.txt").read_text())
        self.assertIn("TOTAL PSS", (output / "idle-memory.txt").read_text())
        self.assertIn("Janky frames:", (output / "framestats.txt").read_text())
        self.assertEqual(sum("keyevent KEYCODE_DPAD_" in c for c in self.state()["log"]), 50)

    def test_accessibility_drift_blocks_activation_without_overwriting_changes(self):
        self.stage()
        current = SERVICES + ":org.new/.ScreenReader"
        self.change(enabled_accessibility_services=current, log=[])
        self.call("activate", ok=False)
        self.assertEqual(self.state()["enabled_accessibility_services"], current)
        self.assertFalse(any("set-home-activity" in c for c in self.state()["log"]))

    def test_performance_requires_matching_snapshot_before_keys_or_launch(self):
        output = self.root / "perf"
        args = ("--build-label", "fake", "--output", str(output))
        self.call("test-device", *args, ok=False)
        self.assertFalse(output.exists())
        self.stage()
        self.change(hardware="other", log=[])
        self.call("test-device", *args, ok=False)
        self.assertFalse(any(c.startswith(("am start", "input ")) for c in self.state()["log"]))

    def test_home_stock_or_candidate_drift_prevents_switch(self):
        self.stage()
        for variation in [dict(home="other.home/.Launcher"), dict(stock=3),
                          dict(missing_candidate=True)]:
            self.change(**variation, log=[])
            self.call("activate", ok=False)
            self.assertFalse(any(c.startswith(("cmd package set-home", "pm disable", "am start", "input "))
                                 for c in self.state()["log"]))
            self.change(home=ORIGINAL, stock=0, missing_candidate=False)

    def test_wallpaper_pack_requires_matching_enrollment_before_transfer(self):
        # Copy the script only into a temporary fixture root; never touch the
        # actual repo's wallpaper pack or a real adb device.
        fixture = self.root / "wallpaper-fixture"
        scripts = fixture / "scripts"
        scripts.mkdir(parents=True)
        for filename in ("install-wallpaper-pack.sh", "launcher_device.py", "apk_identity.py"):
            shutil.copyfile(SCRIPTS / filename, scripts / filename)
        pack = fixture / "local-wallpapers" / "wallpapers"
        (pack / "thumbs").mkdir(parents=True)
        for path in (pack / "alpine.jpg", pack / "thumbs" / "alpine.jpg"):
            path.write_bytes(b"\xff\xd8fake-jpeg")

        def call(ok):
            result = subprocess.run(["bash", str(scripts / "install-wallpaper-pack.sh")],
                                    env=self.env, capture_output=True, text=True)
            self.assertEqual(result.returncode == 0, ok, result.stdout + result.stderr)

        def assert_no_transfer():
            self.assertFalse(any(c.startswith(("mkdir ", "push ", "rm ")) for c in self.state()["log"]))

        call(False)
        assert_no_transfer()
        self.stage()
        self.change(hardware="another-hardware", log=[])
        call(False)
        assert_no_transfer()
        self.change(hardware="tv-A", log=[])
        selected = self.env.pop("LUMEN_ADB_SERIAL")
        call(False)
        self.assertEqual(self.state()["log"], [])
        self.env["LUMEN_ADB_SERIAL"] = selected
        call(True)
        self.assertEqual(sum(c.startswith("push ") for c in self.state()["log"]), 2)
        self.assertTrue(any(c == "rm -f /sdcard/Android/data/app.lumen.tv/files/wallpapers/alpine.credit.txt"
                            for c in self.state()["log"]))

        credit = pack / "alpine.credit.txt"
        credit.write_text("Example photographer — local credit", encoding="utf-8")
        self.change(log=[])
        call(True)
        self.assertEqual(sum(c.startswith("push ") for c in self.state()["log"]), 3)
        self.assertTrue(any(c.startswith("push ") and c.endswith("/wallpapers/alpine.credit.txt")
                            for c in self.state()["log"]))
        transfers = [c for c in self.state()["log"] if c.startswith(("rm ", "push "))]
        self.assertEqual(transfers[0], "rm -f /sdcard/Android/data/app.lumen.tv/files/wallpapers/alpine.credit.txt")
        self.assertTrue(transfers[-1].endswith("/wallpapers/alpine.credit.txt"))

        credit.write_text("Invalid\nmultiline", encoding="utf-8")
        self.change(log=[])
        call(False)
        assert_no_transfer()

    def test_wrong_or_malformed_apk_never_installs_over_existing_lumen(self):
        self.stage()
        write_apk(self.apk, "com.unrelated.app")
        self.change(log=[])
        self.install(ok=False)
        self.apk.write_bytes(b"malformed zip")
        self.install(ok=False)
        self.assertFalse(any(c.startswith(("install", "pm grant", "appops set")) for c in self.state()["log"]))

    def test_both_grants_are_read_back_for_user_zero(self):
        for key in ("op_denied", "listings_denied"):
            self.change(**{key:True})
            self.install(ok=False)
            self.call("activate", ok=False)
            self.change(**{key:False})
        self.install()

    def test_hardware_mismatch(self):
        self.stage()
        self.call("activate")
        self.change(hardware="tv-B", log=[])
        self.call("restore", ok=False)
        self.call("activate", ok=False)
        self.install(ok=False)
        self.assertFalse(any(c.startswith(("install", "pm grant", "pm enable", "pm disable", "pm default-state",
                                          "cmd package set-", "settings --user 0 put"))
                             for c in self.state()["log"]))


if __name__ == "__main__":
    unittest.main(verbosity=2)
