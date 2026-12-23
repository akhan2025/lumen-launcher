"""Fail closed before Gradle may install/collect/input on connected devices."""
from __future__ import annotations

import subprocess

SERIAL = "emulator-5560"
AVD = "lumen-profile"


def verify_device(adb):
    # Check *all* entries including offline and unauthorized targets.
    devices = adb("devices").replace("\r", "").splitlines()
    entries = [line.split() for line in devices if line.strip()
               and not line.startswith("List of devices attached")]
    if entries != [[SERIAL, "device"]]:
        raise ValueError("Expected only the dedicated online emulator")
    def selected(*args):
        return adb("-s", SERIAL, *args).strip().replace("\r", "")
    if selected("emu", "avd", "name").splitlines() != [AVD, "OK"]:
        raise ValueError("Unexpected AVD name")
    for prop, expected in (("ro.kernel.qemu", "1"), ("ro.build.version.sdk", "34"),
                           ("ro.product.cpu.abi", "x86"),
                           ("sys.boot_completed", "1")):
        if selected("shell", "getprop", prop) != expected:
            raise ValueError(f"Unexpected emulator {prop}")
    if selected("shell", "pm", "has-feature", "android.software.leanback") != "true":
        raise ValueError("Expected a TV emulator")


def main():
    def adb(*args):
        return subprocess.check_output(["adb", *args], text=True, timeout=15)
    verify_device(adb)


if __name__ == "__main__":
    main()
