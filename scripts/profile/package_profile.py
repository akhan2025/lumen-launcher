"""Build-independent acceptance of a paired release Baseline Profile experiment.

The workflow builds exact archives differing only in the app profile. This
tool checks their identities, provenance and strict SDK-decoded ART rules.
It does not install, sign, or time either APK.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path
from xml.etree import ElementTree

from export_profile import MAX_PROFILE_BYTES, app_profile
from verify_profile import APP, FIXTURE, RULE, check_source, packed_profiles, verify

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
sys.path.insert(0, str(SCRIPTS / "tests"))
from apk_identity import apk_package
from verify_manifest import ANDROID, verify as verify_manifest

SOURCE = Path("app/src/main/baseline-prof.txt")
APK = Path("app/build/outputs/apk/release/app-release-unsigned.apk")
MAPPING = Path("app/build/outputs/mapping/release/mapping.txt")
MERGED = Path("app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
SHA = re.compile(r"[0-9a-f]{40}")
HASH = re.compile(r"[0-9a-f]{64}")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def validate_source(profile: bytes, provenance: dict) -> dict:
    if not 0 < len(profile) <= MAX_PROFILE_BYTES:
        raise ValueError("Invalid app-owned source profile size")
    for field, pattern in (("source_sha", SHA), ("artifact_sha256", HASH),
                           ("source_profile_sha256", HASH),
                           ("fixture_sha256", HASH), ("journey_sha256", HASH)):
        if not isinstance(provenance.get(field), str) or not pattern.fullmatch(provenance[field]):
            raise ValueError(f"Invalid profile provenance field: {field}")
    for field in ("generator_run_id", "artifact_id"):
        if type(provenance.get(field)) is not int or provenance[field] <= 0:
            raise ValueError(f"Invalid profile provenance field: {field}")
    if (provenance.get("source_profile_bytes") != len(profile)
            or provenance["source_profile_sha256"] != sha256(profile)):
        raise ValueError("Source profile does not match generation evidence")
    text = profile.decode("utf-8")
    if app_profile(text) != text:
        raise ValueError("Source profile contains noncanonical, dependency or fixture rules")
    coverage = check_source(text)
    if (provenance.get("app_rules") != len(text.splitlines())
            or provenance.get("source_journey_method_counts") != coverage):
        raise ValueError("Source profile counts do not match generation evidence")
    return coverage


def release_manifest(path: Path) -> None:
    manifest = ElementTree.parse(path).getroot()
    errors = verify_manifest(manifest, source_only=False)
    app = manifest.find("application")
    if app is None or app.get(ANDROID + "debuggable") == "true" or app.find("profileable") is not None:
        errors.append("Normal release must not be debug or experiment-profileable")
    if FIXTURE.search(ElementTree.tostring(manifest, encoding="unicode")):
        errors.append("Synthetic fixture leaked into release manifest")
    if any(category.get(ANDROID + "name") == "android.intent.category.LAUNCHER"
           for category in manifest.findall(".//activity/intent-filter/category")):
        errors.append("Scratch-only phone launch category leaked into release")
    if errors:
        raise ValueError("; ".join(errors))


def apk_manifest(apk: Path) -> bytes:
    if apk_package(apk) != "app.lumen.tv":
        raise ValueError("Unexpected APK package identity")
    with zipfile.ZipFile(apk) as z:
        if len(set(z.namelist())) != len(z.namelist()) or z.testzip() is not None:
            raise ValueError("Duplicate or corrupt APK entries")
        if any(re.match(r"META-INF/[^/]+\.(SF|RSA|DSA|EC)$", n, re.I) for n in z.namelist()):
            raise ValueError("Unexpected APK signing entries")
        return z.read("AndroidManifest.xml")


def decode(root: Path, profgen: Path, scratch: Path, label: str) -> str:
    apk, mapping = root / APK, root / MAPPING
    if not mapping.is_file() or mapping.stat().st_size == 0:
        raise ValueError(f"{label}: missing release R8 mapping")
    if FIXTURE.search(mapping.read_text(encoding="utf-8")):
        raise ValueError(f"{label}: synthetic fixture leaked into R8 mapping")
    packed_profiles(apk)
    binary = scratch / f"{label}.prof"
    decoded = scratch / f"{label}.txt"
    with zipfile.ZipFile(apk) as z:
        binary.write_bytes(z.read("assets/dexopt/baseline.prof"))
    # SDK 16.0 uses a standalone boolean flag (strict defaults to true).
    subprocess.run([str(profgen), "dumpProfile", "--profile", str(binary),
                    "--apk", str(apk), "--map", str(mapping),
                    "--strict", "--output", str(decoded)], check=True)
    if not decoded.is_file() or decoded.stat().st_size == 0:
        raise ValueError(f"{label}: strict SDK decoder returned no rules")
    return decoded.read_text(encoding="utf-8")


def shared_dependencies(control: str, candidate: str) -> dict:
    """Both arms must retain actual dependency methods, not just nonempty binaries."""
    def dependency_methods(text: str) -> set[str]:
        result = set()
        for line in text.splitlines():
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            match = RULE.fullmatch(line.strip())
            if not match:
                raise ValueError("Unsupported decoded HRF rule")
            descriptor, method = match.groups()
            if method and not descriptor.startswith(APP):
                result.add(descriptor + method)
        return result

    ctrl = dependency_methods(control)
    cand = dependency_methods(candidate)
    shared = ctrl & cand
    if not shared:
        raise ValueError("Control and candidate lack shared dependency profile methods")
    return {"control_dependency_methods": len(ctrl),
            "candidate_dependency_methods": len(cand),
            "shared_dependency_methods": len(shared)}


def accept(control: Path, candidate: Path, provenance: dict, profgen: Path,
           revision: str) -> dict:
    if not SHA.fullmatch(revision):
        raise ValueError("Expected exact packaging source revision")
    if control.resolve() == candidate.resolve():
        raise ValueError("Control and candidate must be separate archives")
    if (control / SOURCE).exists() or (control / SOURCE).is_symlink():
        raise ValueError("Control unexpectedly contains app-owned profile")
    profile = (candidate / SOURCE).read_bytes()
    validate_source(profile, provenance)
    for root in (control, candidate):
        release_manifest(root / MERGED)
    control_manifest = apk_manifest(control / APK)
    candidate_manifest = apk_manifest(candidate / APK)
    if control_manifest != candidate_manifest:
        raise ValueError("Packaged release manifests differ")
    with tempfile.TemporaryDirectory(prefix="lumen-profgen-") as directory:
        scratch = Path(directory)
        ctrl = decode(control, profgen, scratch, "control")
        cand = decode(candidate, profgen, scratch, "candidate")
        evidence = verify(profile.decode("utf-8"), ctrl, cand,
                          control / APK, candidate / APK)
        evidence.update(shared_dependencies(ctrl, cand))
    evidence.update({
        "packaging_source_sha": revision,
        "generation_source_sha": provenance["source_sha"],
        "generation_artifact_id": provenance["artifact_id"],
        "source_profile_sha256": provenance["source_profile_sha256"],
        "source_profile_bytes": len(profile),
        "source_app_rules": provenance["app_rules"],
        "apk_manifest_sha256": sha256(control_manifest),
        "control_apk_sha256": sha256((control / APK).read_bytes()),
        "candidate_apk_sha256": sha256((candidate / APK).read_bytes()),
        "control_mapping_sha256": sha256((control / MAPPING).read_bytes()),
        "candidate_mapping_sha256": sha256((candidate / MAPPING).read_bytes()),
        "decoder": "Android SDK cmdline-tools 16.0 profgen dumpProfile --strict",
        "status": "compiled profile acceptance only; not installed or performance-validated",
    })
    return evidence


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--control", type=Path, required=True)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--provenance", type=Path, required=True)
    parser.add_argument("--profgen", type=Path, required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or args.output.is_symlink():
        raise ValueError("Packaging evidence output must be fresh")
    result = accept(args.control.resolve(), args.candidate.resolve(),
                    json.loads(args.provenance.read_text(encoding="utf-8")),
                    args.profgen.resolve(strict=True), args.source_sha)
    encoded = json.dumps(result, indent=2, sort_keys=True) + "\n"
    args.output.write_text(encoded, encoding="utf-8")
    print(encoded, end="")


if __name__ == "__main__":
    main()
