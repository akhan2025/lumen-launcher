"""Export only reviewed-source-candidate HRF and bounded generation evidence."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from verify_profile import APP, RULE, FIXTURE, check_source

# Human-readable, dependency-heavy input is not the shipped profile. Bound
# scratch input separately; keep the existing strict app candidate limit.
MAX_RAW_PROFILE_BYTES = 16 * 1024 * 1024
MAX_PROFILE_BYTES = 1_500_000


def app_profile(raw: str) -> str:
    """Keep normal app rules; strip fixture rules and dependency-owned classes."""
    lines = []
    for rule in raw.splitlines():
        rule = rule.strip()
        if not rule or rule.startswith("#"):
            continue
        match = RULE.fullmatch(rule)
        if not match:
            raise ValueError("Unsupported generated HRF syntax")
        descriptor, _ = match.groups()
        if descriptor.startswith(APP) and not FIXTURE.search(rule):
            lines.append(rule)
    result = "\n".join(sorted(set(lines))) + "\n"
    check_source(result)
    return result


def export(archive: Path, output: Path, expected_sha: str) -> None:
    input_path = archive / "app/src/main/generated/baselineProfiles/baseline-prof.txt"
    metadata_path = archive / "lumen-profile-source.json"
    metadata = json.loads(metadata_path.read_text())
    if metadata.get("source_sha") != expected_sha:
        raise ValueError("Generated profile source does not match workflow revision")
    if input_path.is_symlink():
        raise ValueError("Generated profile must be a regular file, not a symlink")
    if not input_path.exists():
        raise ValueError("Generated profile missing at app/src/main/generated/baselineProfiles/baseline-prof.txt")
    if not input_path.is_file():
        raise ValueError("Generated profile must be a regular file")
    size = input_path.stat().st_size
    if size == 0:
        raise ValueError("Generated profile is empty")
    if size > MAX_RAW_PROFILE_BYTES:
        raise ValueError(f"Generated profile exceeds raw input limit: {size} > {MAX_RAW_PROFILE_BYTES} bytes")
    with input_path.open("rb") as stream:
        raw = stream.read(MAX_RAW_PROFILE_BYTES + 1)
    if len(raw) != size:
        raise ValueError("Generated profile size changed during export")

    print(f"Generated profile: {size} bytes before app-owned filtering")
    profile = app_profile(raw.decode("utf-8"))
    encoded = profile.encode("utf-8")
    if len(encoded) > MAX_PROFILE_BYTES:
        raise ValueError(f"App-owned profile exceeds candidate limit: {len(encoded)} > {MAX_PROFILE_BYTES} bytes")
    if output.exists():
        raise ValueError("Output directory must be fresh")
    output.mkdir(parents=True)
    (output / "baseline-prof.txt").write_bytes(encoded)
    evidence = {
        "source_sha": metadata["source_sha"],
        "benchmark_version": metadata["benchmark_version"],
        "fixture": metadata["fixture"],
        "fixture_sha256": metadata["fixture_sha256"],
        "journey_sha256": metadata["journey_sha256"],
        "emulator": "Android TV API 34 x86 / 1920x1080 / 320 dpi",
        "generated_profile_bytes": size,
        "source_profile_bytes": len(encoded),
        "app_rules": len(profile.splitlines()),
        "source_journey_method_counts": check_source(profile),
        "source_profile_sha256": hashlib.sha256(encoded).hexdigest(),
        "status": "generated source candidate; not packaged, installed or performance-validated",
    }
    (output / "evidence.json").write_text(json.dumps(evidence, indent=2, sort_keys=True) + "\n")
    print(f"App-owned profile: {len(encoded)} bytes, {evidence['app_rules']} rules, "
          f"journey coverage {evidence['source_journey_method_counts']}")


def main() -> None:
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("archive", type=Path)
    cli.add_argument("output", type=Path)
    cli.add_argument("--source-sha", required=True)
    args = cli.parse_args()
    export(args.archive, args.output, args.source_sha)


if __name__ == "__main__":
    main()
