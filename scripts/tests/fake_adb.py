#!/usr/bin/env python3
"""Stateful Android 12 command boundary used exclusively by the host tests."""
import json
import os
from pathlib import Path
import shlex
import sys

path = Path(os.environ["FAKE_DEVICE"])
d = json.loads(path.read_text())
args = sys.argv[1:]
assert args[:2] == ["-s", "test-tv-adb"], args
args = args[2:]
a = shlex.split(" ".join(args[1:])) if args[0] == "shell" else args
cmd = " ".join(a)
d["log"].append(cmd)
main = "app.lumen.tv/.MainActivity"
redirect = "app.lumen.tv/app.lumen.tv.service.HomeRedirectService"
out = ""
failed = False
if cmd == d.get("fail"):
    d["fail"] = None
    failed = True
elif cmd == d.get("text_error"):
    out = "Error: grant rejected"
elif cmd == "get-state":
    out = d["online"]
elif cmd.startswith("getprop "):
    out = {"ro.product.model": d["model"], "ro.serialno": d["hardware"], "ro.build.version.sdk": d.get("sdk", "31")}[a[1]]
elif cmd == "am get-current-user":
    out = d["user"]
elif cmd == "pm list features":
    out = "feature:android.software.leanback" if not d.get("not_tv") else "feature:android.hardware.touchscreen"
elif a[0] == "install":
    out = "Success"
elif a[:2] == ["appops", "set"]:
    assert a[2:] == ["--user", "0", "app.lumen.tv", "GET_USAGE_STATS", "allow"]
elif cmd == "appops get --user 0 app.lumen.tv GET_USAGE_STATS":
    out = "GET_USAGE_STATS: " + ("ignore" if d.get("op_denied") else "allow")
elif cmd == "dumpsys package app.lumen.tv":
    granted = "false" if d.get("listings_denied") else "true"
    out = ("    User 0: installed=true\n      runtime permissions:\n"
           f"        android.permission.READ_TV_LISTINGS: granted={granted}, flags=[]\n"
           "    User 10: installed=true\n      runtime permissions:\n"
           "        android.permission.READ_TV_LISTINGS: granted=true, flags=[]")
elif a[:2] == ["pm", "grant"]:
    pass
elif a[:2] == ["dumpsys", "package"] and d.get("missing_stock"):
    out = "Packages:\n"
elif a[:2] == ["dumpsys", "package"]:
    out = ("Packages:\n  Package [com.google.android.apps.tv.launcherx] (active):\n"
           "    User 0: ceDataInode=53 installed=true stopped=false enabled=%s instant=false\n"
           "\nHidden system packages:\n  Package [com.google.android.apps.tv.launcherx] (factory):\n"
           "    User 0: ceDataInode=0 installed=true stopped=false enabled=4 instant=false\n") % d["stock"]
elif a[0] == "pm" and a[1] in ["default-state", "enable", "disable", "disable-user", "disable-until-used"]:
    assert a[2:] == ["--user","0","com.google.android.apps.tv.launcherx"]
    d["stock"] = ["default-state","enable","disable","disable-user","disable-until-used"].index(a[1])
elif "query-activities" in a:
    assert "-p" in a and a[a.index("-p")+1] == d["original"].split("/")[0]
    out = "" if d.get("missing_candidate") else d["original"]
elif "resolve-activity" in a:
    out = main if "-n" in a else d["home"]
    if d.get("resolve_failure") and d["home"] == main:
        out = d["original"]
elif "set-home-activity" in a:
    d["home"] = a[-1]
    out = "Success"
elif a[0] == "settings":
    assert a[1:3] == ["--user","0"]
    op, namespace, key = a[3:6]
    assert namespace == "secure"
    if op == "get":
        out = d[key] if d[key] is not None else "null"
    elif op == "delete":
        d[key] = None
    elif op == "put":
        d[key] = a[6]
        if d.get("flag_follows_services") and key == "enabled_accessibility_services" and a[6] == "":
            d["accessibility_enabled"] = "0"
    else:
        raise AssertionError(a)
elif cmd == "wm size":
    out = "Physical size: 1920x1080"
elif cmd == "wm density":
    out = "Physical density: 320"
elif cmd == "dumpsys meminfo app.lumen.tv":
    out = "TOTAL PSS: 51000"
elif cmd == "dumpsys gfxinfo app.lumen.tv reset":
    pass
elif cmd == "dumpsys gfxinfo app.lumen.tv framestats":
    out = "Janky frames: 1"
elif cmd == "dumpsys accessibility":
    active = redirect in (d["enabled_accessibility_services"] or "").split(":") and d["accessibility_enabled"] == "1"
    out = " Bound services:{Service[label=Lumen Home redirect, feedbackType[FEEDBACK_GENERIC]]}" if active else " Bound services:{}"
elif a[:2] == ["am", "start"]:
    d["resumed"] = "com.android.tv.settings/.MainSettings" if "android.settings.SETTINGS" in a else main
    out = "Status: ok\nTotalTime: 425\nActivity: " + d["resumed"]
elif a[:2] == ["mkdir", "-p"]:
    assert a[2] == "/sdcard/Android/data/app.lumen.tv/files/wallpapers/thumbs"
elif a[:2] == ["rm", "-f"]:
    # The importer may remove only the obsolete credit for a replaced photo.
    assert len(a) == 3
    credit = Path(a[2])
    assert str(credit.parent) == "/sdcard/Android/data/app.lumen.tv/files/wallpapers"
    assert credit.name.endswith(".credit.txt") and "/" not in credit.name
elif a[0] == "push":
    assert a[2].startswith("/sdcard/Android/data/app.lumen.tv/files/wallpapers/")
    assert Path(a[1]).is_file()
    out = "1 file pushed"
elif a[:2] == ["input","keyevent"]:
    d["resumed"] = d["home"] if not d.get("resume_failure") else d["original"]
    if d["accessibility_enabled"] == "1" and redirect in (d["enabled_accessibility_services"] or "").split(":") and not d.get("redirect_failure"):
        d["resumed"] = main
    if d.get("projectivy_intercepts") and "ProjectivyAccessibilityService:" in (d["enabled_accessibility_services"] or ""):
        d["resumed"] = "com.spocky.projengmenu/.Launcher"
    if d.get("delayed_reclaim") and d["home"] == main:
        d["reclaim_pending"] = True
elif cmd == "dumpsys activity activities":
    out = " mResumedActivity: ActivityRecord{01 u0 %s t10}" % d["resumed"]
    if d.pop("reclaim_pending", False):
        d["home"] = d["original"]
        d["resumed"] = d["original"]
else:
    raise AssertionError(a)
path.write_text(json.dumps(d))
print(out)
sys.exit(int(failed))
