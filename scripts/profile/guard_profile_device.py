"""Fail closed before Gradle may install/collect/input on connected devices."""
from __future__ import annotations

import argparse
import os
import subprocess

SERIAL = "emulator-5560"
AVD = "lumen-profile"
ADB_PORT = "5039"
ADB_SOCKET = "tcp:5039"


def verify_environment(env):
    # ADB auto-starts only local socket specs; a numeric host, even loopback,
    # is treated as remote. Pin both the CLI socket and port used by ddmlib.
    if (env.get("ADB_SERVER_SOCKET") != ADB_SOCKET
            or env.get("ANDROID_ADB_SERVER_PORT") != ADB_PORT
            or env.get("ANDROID_ADB_SERVER_ADDRESS")
            or env.get("ANDROID_SERIAL") != SERIAL):
        raise ValueError("Expected the dedicated local ADB endpoint and serial")


def device_entries(adb):
    lines = adb("devices").replace("\r", "").splitlines()
    if not lines or lines[0].strip() != "List of devices attached":
        raise ValueError("Malformed ADB device enumeration")
    return [line.split() for line in lines[1:] if line.strip()]


def verify_empty(adb):
    if device_entries(adb):
        raise ValueError("Expected an empty dedicated ADB server before boot")


def verify_device(adb):
    # Check *all* entries including offline and unauthorized targets.
    if device_entries(adb) != [[SERIAL, "device"]]:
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
    cli = argparse.ArgumentParser(description=__doc__)
    modes = cli.add_mutually_exclusive_group()
    modes.add_argument("--before-server", action="store_true")
    modes.add_argument("--before-boot", action="store_true")
    args = cli.parse_args()
    verify_environment(os.environ)
    if args.before_server:
        return

    def adb(*args):
        return subprocess.check_output(["adb", *args], text=True, timeout=15)
    if args.before_boot:
        verify_empty(adb)
    else:
        verify_device(adb)


if __name__ == "__main__":
    main()
