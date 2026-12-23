"""Reject dependency-only or fixture-only Lumen Baseline Profile evidence.

The caller supplies human-readable profiles obtained by strictly decoding
each APK with its corresponding R8 mapping (see docs/art-baseline-profile.md).
This host-side gate is not evidence that ART installed or used a profile.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile

APP = "Lapp/lumen/tv/"
RULE = re.compile(r"^[HSP]*(L[^;\s]+;)(->\S+)?$")
FIXTURE = re.compile(r"BenchmarkActivity|[Bb]enchmarkFocusProbe|LumenBenchmark")


def app_methods(profile):
    result = set()
    for line in profile.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        match = RULE.fullmatch(line)
        if not match:
            raise ValueError("Unsupported HRF rule; review generator/decoder format")
        descriptor, method = match.groups()
        if descriptor.startswith(APP):
            if FIXTURE.search(line):
                raise ValueError("Synthetic fixture rule must not enter the app profile")
            if method:
                result.add(descriptor + method)
    return result


def check_journeys(methods, profile_label):
    families = {
        "startup": ("MainActivity", "HomeViewModel"),
        "home": ("ui/HomeScreen", "ui/HomeNavigation", "ui/FocusTile", "ui/HomeLayout"),
        "ambient": ("ui/Ambient", "data/Ambient"),
    }
    counts = {name: sum(any(rule.startswith(APP + family) for family in prefixes)
                        for rule in methods)
              for name, prefixes in families.items()}
    if not all(counts.values()):
        raise ValueError(f"{profile_label} profile misses a critical journey family: " + str(counts))
    return counts


def check_source(source):
    return check_journeys(app_methods(source), "Generated source")


def packed_profiles(apk):
    entries = {
        "assets/dexopt/baseline.prof": b"pro\x00",
        "assets/dexopt/baseline.profm": b"prm\x00",
    }
    with zipfile.ZipFile(apk) as z:
        result = {}
        for name, magic in entries.items():
            if z.namelist().count(name) != 1:
                raise ValueError("Missing or duplicate profile entry: " + name)
            # Android's profile install limit applies to the compiled .prof.
            info = z.getinfo(name)
            if not 8 <= info.file_size <= 1_500_000:
                raise ValueError("Invalid profile size: " + name)
            content = z.read(info)
            if not content.startswith(magic):
                raise ValueError("Invalid profile header: " + name)
            result[name] = {"bytes": len(content), "sha256": hashlib.sha256(content).hexdigest()}
    return result


def verify(source, control_rules, candidate_rules, control_apk, candidate_apk):
    source_methods = app_methods(source)
    coverage = check_journeys(source_methods, "Generated source")
    control = app_methods(control_rules)
    candidate = app_methods(candidate_rules)
    candidate_coverage = check_journeys(candidate, "Decoded candidate")
    added = candidate - control
    added_from_source = added & source_methods
    if not added_from_source:
        raise ValueError("No newly added app-owned methods match the source profile; "
                         "review strict deobfuscation and R8 rewrites manually")
    control_packed = packed_profiles(control_apk)
    candidate_packed = packed_profiles(candidate_apk)
    key = "assets/dexopt/baseline.prof"
    if control_packed[key]["sha256"] == candidate_packed[key]["sha256"]:
        raise ValueError("Packaged compiled profiles did not differ")
    return {
        "source_journey_method_counts": coverage,
        "candidate_journey_method_counts": candidate_coverage,
        "control_app_methods": len(control),
        "candidate_app_methods": len(candidate),
        "new_app_methods": len(added),
        "new_source_matching_app_methods": len(added_from_source),
        "control_profiles": control_packed,
        "candidate_profiles": candidate_packed,
    }


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--source", type=Path, required=True)
    cli.add_argument("--control-decoded", type=Path, required=True)
    cli.add_argument("--candidate-decoded", type=Path, required=True)
    cli.add_argument("--control-apk", type=Path, required=True)
    cli.add_argument("--candidate-apk", type=Path, required=True)
    args = cli.parse_args()
    print(json.dumps(verify(
        args.source.read_text(), args.control_decoded.read_text(), args.candidate_decoded.read_text(),
        args.control_apk, args.candidate_apk,
    ), indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
