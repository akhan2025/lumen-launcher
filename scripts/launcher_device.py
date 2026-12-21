"""Host-side migration for an explicitly selected, enrolled Google TV. Requires authorized adb."""
import argparse
import fcntl
import json
import os
from pathlib import Path
import re
import shlex
import signal
import subprocess
import sys
import tempfile
import time

from apk_identity import apk_package

SERIAL = None
MODEL = None
PKG = "app.lumen.tv"
MAIN = PKG + "/.MainActivity"
STOCK = "com.google.android.apps.tv.launcherx"
SERVICE = "com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService"
REDIRECT = PKG + "/app.lumen.tv.service.HomeRedirectService"
SERVICES = "enabled_accessibility_services"
ENABLED = "accessibility_enabled"
COMPONENT = r"[A-Za-z][\w.]+/[\w.$]+"
STOCK_STATES = ["default-state", "enable", "disable", "disable-user", "disable-until-used"]
ROOT = Path(__file__).resolve().parents[1]


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def configure_target(serial=None):
    """Require a deliberate device and expected Android product model before any adb call."""
    global SERIAL, MODEL
    env_serial = os.environ.get("LUMEN_ADB_SERIAL")
    require(not serial or not env_serial or serial == env_serial,
            "--serial differs from LUMEN_ADB_SERIAL")
    selected = serial or env_serial
    require(selected and re.fullmatch(r"[A-Za-z0-9\[][A-Za-z0-9._:\[\]%-]*", selected),
            "Set LUMEN_ADB_SERIAL (or --serial) to the exact authorized adb target")
    expected = os.environ.get("LUMEN_EXPECTED_MODEL", "")
    require(expected.strip() and expected.strip().lower() not in ("unknown", "null") and
            expected == expected.strip() and not any(ord(c) < 32 for c in expected),
            "Set LUMEN_EXPECTED_MODEL to the verified TV's exact ro.product.model value")
    SERIAL, MODEL = selected, expected


def adb(*args):
    require(SERIAL is not None and MODEL is not None, "Device target has not been configured")
    result = subprocess.run(["adb", "-s", SERIAL, *args], text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE, timeout=150)
    require(result.returncode == 0, (result.stderr or result.stdout or repr(args)).strip())
    diagnostic = result.stderr + "\n" + result.stdout
    require(not re.search(r"^(?:Error:|Exception occurred while executing)", diagnostic, re.M),
            diagnostic.strip())
    return result.stdout.rstrip("\r\n")


def shell(*args):
    # adb shell serializes its arguments through the remote shell.
    return adb("shell", " ".join(shlex.quote(arg) for arg in args))


def identity():
    require(adb("get-state") == "device", "TV is offline or unauthorized")
    model = shell("getprop", "ro.product.model")
    require(model == MODEL, f"Unexpected model {model!r}. Verify the physical TV before onboarding.")
    require(shell("am", "get-current-user") == "0", "Expected active Android user 0")
    hardware = shell("getprop", "ro.serialno")
    require(hardware and hardware.lower() not in ("unknown", "null"), "Missing hardware serial")
    version = shell("getprop", "ro.build.version.sdk")
    require(version.isdecimal() and int(version) >= 31, "Android 12 (API 31) or newer is required")
    features = set(shell("pm", "list", "features").splitlines())
    require("feature:android.software.leanback" in features or
            "feature:android.software.leanback_only" in features,
            "Expected an Android TV (leanback) device")
    # The migration helpers deliberately support Google TV launcherx only.
    # Fail closed before changing any package or HOME state on a different platform.
    stock_state()
    return dict(serial=SERIAL, model=model, hardware=hardware, user=0)


def setting(key):
    value = shell("settings", "--user", "0", "get", "secure", key)
    return None if value == "null" else value


def set_setting(key, value):
    if setting(key) == value:
        return
    if value is None:
        shell("settings", "--user", "0", "delete", "secure", key)
    else:
        shell("settings", "--user", "0", "put", "secure", key, value)
    require(setting(key) == value, f"Could not restore or update {key}")


def grant_access():
    shell("appops", "set", "--user", "0", PKG, "GET_USAGE_STATS", "allow")
    mode = shell("appops", "get", "--user", "0", PKG, "GET_USAGE_STATS")
    require(re.search(r"^GET_USAGE_STATS:\s*allow\b", mode, re.M), "Usage access did not become allowed")
    permission = "android.permission.READ_TV_LISTINGS"
    shell("pm", "grant", "--user", "0", PKG, permission)
    dump = shell("dumpsys", "package", PKG)
    user = re.search(r"^([ ]*)User 0:[^\n]*(?:\n\1[ \t]+[^\n]*)*", dump, re.M)
    require(user and re.search(r"^\s*" + re.escape(permission) + r": granted=true\b", user[0], re.M),
            "User 0 TV listings permission did not become granted")


def stock_state():
    dump = shell("dumpsys", "package", STOCK)
    # Updated system apps have a second, hidden factory package record; it
    # is not the active launcher's enabled state. Restrict parsing to Packages.
    active = re.search(r"^Packages:\n((?:[ \t][^\n]*\n|\n)*)", dump + "\n", re.M)
    require(active is not None, "Missing active Packages section")
    packages = re.findall(r"^  Package \[" + re.escape(STOCK) +
                          r"\][^\n]*\n((?:[ \t]{4,}[^\n]*\n|\n)*)", active[1], re.M)
    require(len(packages) == 1, "Missing or ambiguous active launcherx package")
    states = re.findall(r"^\s*User 0: [^\n]*?\benabled=([0-4])\b", packages[0], re.M)
    require(len(states) == 1, "Missing or ambiguous launcherx enabled state")
    return int(states[0])


def set_stock(state):
    if stock_state() != state:
        shell("pm", STOCK_STATES[state], "--user", "0", STOCK)
    require(stock_state() == state, "launcherx enabled state did not change as requested")


def resolve(*intent):
    output = shell("cmd", "package", "resolve-activity", "--brief", "--user", "0", *intent)
    component = output.splitlines()[-1] if output else ""
    require(re.fullmatch(COMPONENT, component), f"Unresolved activity: {output}")
    return component


def home():
    return resolve("-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME")


def canonical(component):
    package, activity = component.split("/")
    return package + "/" + (package + activity if activity.startswith(".") else activity)


def resumed(component, allow_projectivy=False):
    deadline = time.monotonic() + 4
    while True:
        dump = shell("dumpsys", "activity", "activities")
        matches = re.findall(r"(?:mResumedActivity|topResumedActivity)[:=][^\n]*?\bu0 (" +
                             COMPONENT + r")\b", dump)
        if any(canonical(name) == canonical(component) or
               (allow_projectivy and name.split("/")[0] == "com.spocky.projengmenu") for name in matches):
            return
        require(time.monotonic() < deadline, f"{component} did not resume")
        time.sleep(0.2)


def explicit_smoke():
    require(canonical(resolve("-n", MAIN)) == canonical(MAIN), "Lumen activity unavailable")
    status = shell("am", "start", "--user", "0", "-W", "-n", MAIN)
    require(re.search(r"^Status: ok\s*$", status, re.M), f"Lumen launch failed: {status}")
    resumed(MAIN)


def set_home(component):
    output = shell("cmd", "package", "set-home-activity", "--user", "0", component)
    require(output.strip() == "Success", f"Cannot set HOME: {output}")


def go_home(component, allow_projectivy=False):
    require(canonical(home()) == canonical(component), "Unexpected default HOME")
    shell("input", "keyevent", "KEYCODE_HOME")
    resumed(component, allow_projectivy)
    # HOME dispatch and OEM interception are asynchronous on Android TV.
    time.sleep(0.6)
    require(canonical(home()) == canonical(component), "HOME changed after key dispatch")
    resumed(component, allow_projectivy)


def validate(snapshot, device):
    require(snapshot["device"] == device, "Snapshot identity differs from attached TV")
    previous = snapshot["home"]
    require(isinstance(previous, str) and re.fullmatch(COMPONENT, previous)
            and previous.split("/")[0] not in ("android", PKG), "No recoverable previous HOME")
    require(type(snapshot["stock"]) is int and 0 <= snapshot["stock"] <= 4, "Invalid stock state")
    services = snapshot[SERVICES]
    require(services is None or isinstance(services, str) and
            all(not entry or re.fullmatch(COMPONENT, entry) for entry in services.split(":")),
            "Unrecognized accessibility service list")
    require(snapshot[ENABLED] in (None, "", "0", "1"), "Invalid accessibility enable flag")


def persist(path, data):
    with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, delete=False) as stream:
        temp = stream.name
        json.dump(data, stream)
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(temp, path)


def restore(snapshot):
    projectivy = snapshot[ENABLED] == "1" and SERVICE in (snapshot[SERVICES] or "").split(":")
    failures = []
    for operation, args in [(set_stock, (snapshot["stock"],)), (set_home, (snapshot["home"],)),
                            (set_setting, (SERVICES, snapshot[SERVICES])),
                            (set_setting, (ENABLED, snapshot[ENABLED])), (go_home, (snapshot["home"], projectivy))]:
        try:
            operation(*args)
        except Exception as exc:
            failures.append(str(exc))
    require(not failures, "Restore incomplete: " + " / ".join(failures))


def activate(snapshot, disable_stock):
    previous = snapshot["home"]
    candidates = shell("cmd", "package", "query-activities", "--components", "--user", "0",
                       "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME",
                       "-p", previous.split("/")[0])
    require(any(re.fullmatch(COMPONENT, name.strip()) and canonical(name.strip()) == canonical(previous)
                for name in candidates.splitlines()), "Saved HOME cannot handle HOME now. Restore before retrying")
    current = (canonical(home()), stock_state())
    baseline = (canonical(previous), snapshot["stock"])
    expected_active = (canonical(MAIN), snapshot.get("active_stock"))
    require(current in (baseline, expected_active), "HOME or stock state changed. Inspect the snapshot before recovery")
    services = setting(SERVICES)
    enabled = setting(ENABLED)
    original = snapshot[SERVICES]
    filtered = None if original is None else ":".join(s for s in original.split(":") if s != SERVICE)
    require(services in (original, filtered) and enabled == snapshot[ENABLED],
            "Accessibility changed since staging. Inspect the current settings and saved snapshot")
    explicit_smoke()
    try:
        set_home(MAIN)
        if services != filtered:
            set_setting(SERVICES, filtered)
            set_setting(ENABLED, enabled)
        if disable_stock:
            set_stock(3)
        go_home(MAIN)
        return stock_state()
    except (Exception, KeyboardInterrupt):
        print("Activation failed. Restoring the saved TV configuration.", file=sys.stderr)
        restore(snapshot)
        raise


def redirect_services(original):
    entries = [entry for entry in (original or "").split(":") if entry and entry not in (SERVICE, REDIRECT)]
    return ":".join(entries + [REDIRECT])


def verify_redirect(snapshot):
    require(canonical(home()) == canonical(snapshot["home"]) and stock_state() == snapshot["stock"],
            "Stock HOME or enabled state changed")
    require(setting(SERVICES) == redirect_services(snapshot[SERVICES]) and setting(ENABLED) == "1",
            "Lumen Home redirect accessibility settings not active")
    deadline = time.monotonic() + 6
    while True:
        dump = shell("dumpsys", "accessibility")
        if re.search(r"^\s*Bound services:.*Service\[label=Lumen Home redirect,", dump, re.M):
            break
        require(time.monotonic() < deadline, "Lumen Home redirect service did not bind")
        time.sleep(.25)
    # Verify real HOME dispatch from outside Lumen, rather than assuming a
    # package resolver or a successful accessibility write proves it works.
    status = shell("am", "start", "--user", "0", "-W", "-a", "android.settings.SETTINGS")
    require(re.search(r"^Status: ok\s*$", status, re.M), "Cannot open Settings for HOME test")
    shell("input", "keyevent", "KEYCODE_HOME")
    resumed(MAIN)
    time.sleep(.6)
    resumed(MAIN)
    require(canonical(home()) == canonical(snapshot["home"]) and stock_state() == snapshot["stock"],
            "Stock HOME changed during redirect test")


def activate_redirect(snapshot):
    # Explicitly optional workaround for OEMs where protected system launchers
    # win HOME even after role assignment. Do not disable any system package.
    require(snapshot["home"].split("/")[0] == STOCK and snapshot["stock"] in (0, 1),
            "Home redirect requires an enabled Google TV stock HOME baseline")
    require(canonical(home()) == canonical(snapshot["home"]) and stock_state() == snapshot["stock"],
            "Restore stock HOME before enabling the redirect")
    original = (snapshot[SERVICES], snapshot[ENABLED])
    desired = (redirect_services(snapshot[SERVICES]), "1")
    require((setting(SERVICES), setting(ENABLED)) in (original, desired), "Accessibility changed since staging")
    explicit_smoke()
    try:
        set_setting(SERVICES, desired[0])
        set_setting(ENABLED, desired[1])
        verify_redirect(snapshot)
        return stock_state()
    except (Exception, KeyboardInterrupt):
        print("Redirect activation failed. Restoring the saved TV configuration.", file=sys.stderr)
        restore(snapshot)
        raise


def performance(directory, build):
    directory.mkdir(parents=True, exist_ok=False)
    (directory / "device.txt").write_text(json.dumps(identity()) + "\nBuild: " + build + "\n" +
                                          shell("wm", "size") + "\n" + shell("wm", "density") + "\n")
    for index in range(1, 6):
        result = shell("am", "start", "--user", "0", "-S", "-W", "-n", MAIN)
        (directory / f"cold-{index}.txt").write_text(result + "\n")
        require(re.search(r"^Status: ok\s*$", result, re.M), "Cold launch failed")
        resumed(MAIN)
    time.sleep(3)
    (directory / "idle-memory.txt").write_text(shell("dumpsys", "meminfo", PKG))
    shell("dumpsys", "gfxinfo", PKG, "reset")
    for _ in range(5):
        for key in ("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_LEFT"):
            for _ in range(5):
                shell("input", "keyevent", key)
                time.sleep(0.2)
    (directory / "framestats.txt").write_text(shell("dumpsys", "gfxinfo", PKG, "framestats"))
    (directory / "post-scroll-memory.txt").write_text(shell("dumpsys", "meminfo", PKG))


def run():
    cli = argparse.ArgumentParser()
    subs = cli.add_subparsers(dest="action", required=True)
    for name in ("install", "smoke", "activate", "restore", "test-device"):
        parser = subs.add_parser(name)
        parser.add_argument("--serial", help="Exact authorized adb target (or set LUMEN_ADB_SERIAL)")
        if name == "install":
            parser.add_argument("--apk", type=Path)
        if name == "activate":
            modes = parser.add_mutually_exclusive_group()
            modes.add_argument("--disable-stock", action="store_true")
            modes.add_argument("--redirect", action="store_true", help="Owner-approved stock-home window redirect; keep system packages enabled")
        if name == "test-device":
            parser.add_argument("--output", type=Path, required=True)
            parser.add_argument("--build-label", required=True)
    args = cli.parse_args()
    configure_target(args.serial)
    os.umask(0o077)
    state_dir = Path(os.environ.get("LUMEN_STATE_DIR", Path.home() / ".lumen-tv"))
    state_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
    path = state_dir / "migration.json"
    with (state_dir / "lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        device = identity()
        state = json.loads(path.read_text()) if path.exists() else None
        if state is not None:
            validate(state, device)
        if args.action == "test-device":
            require(state is not None, "Stage Lumen before running performance tests")
            performance(args.output, args.build_label)
            return
        if args.action == "install":
            if state is None or state["restored"]:
                state = dict(device=device, home=home(), stock=stock_state(), restored=False,
                             enabled_accessibility_services=setting(SERVICES),
                             accessibility_enabled=setting(ENABLED))
                validate(state, device)
            state.update(installed=False, smoked=False)
            persist(path, state)
            apk = args.apk
            if apk is None:
                subprocess.run([str(ROOT / "gradlew"), ":app:assembleDebug"], cwd=ROOT, check=True)
                apk = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
            require(apk.is_file(), f"APK missing: {apk}")
            require(apk_package(apk) == PKG, "APK manifest package must be " + PKG)
            require("Success" in adb("install", "-r", str(apk.resolve())).splitlines(), "Install failed")
            grant_access()
            state["installed"] = True
        elif args.action == "restore":
            require(state is not None, f"No saved snapshot at {path}")
            if not state["restored"]:
                restore(state)
            state.update(restored=True, installed=False, smoked=False)
        else:
            require(state is not None and state["installed"], "Run scripts/install.sh successfully first")
            if args.action == "smoke":
                state["smoked"] = False
                persist(path, state)
                explicit_smoke()
                state["smoked"] = True
            else:
                require(state["smoked"], "Run scripts/smoke.sh and inspect the TV first")
                if args.redirect:
                    state["active_stock"] = activate_redirect(state)
                    state["redirect_active"] = True
                else:
                    state["active_stock"] = activate(state, args.disable_stock)
                    state["redirect_active"] = False
        persist(path, state)
        print(f"{args.action} verified. Recovery snapshot: {path}")


if __name__ == "__main__":
    def interrupt(signum, frame):
        raise KeyboardInterrupt()

    signal.signal(signal.SIGTERM, interrupt)
    signal.signal(signal.SIGHUP, interrupt)
    try:
        run()
    except (Exception, KeyboardInterrupt) as error:
        sys.exit(f"Stopped: {error}. For migration recovery run scripts/restore.sh with the same state directory.")
