"""Export only reviewed-source-candidate HRF and bounded generation evidence."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from verify_profile import APP, RULE, FIXTURE, check_source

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
    if not input_path.is_file() or input_path.is_symlink() or not 0 < input_path.stat().st_size <= MAX_PROFILE_BYTES:
        raise ValueError("Generated profile missing or too large")
    raw = input_path.read_text()
    profile = app_profile(raw)
    if output.exists():
        raise ValueError("Output directory must be fresh")
    output.mkdir(parents=True)
    (output / "baseline-prof.txt").write_text(profile)
    evidence = {
        "source_sha": metadata["source_sha"],
        "benchmark_version": metadata["benchmark_version"],
        "fixture": metadata["fixture"],
        "fixture_sha256": metadata["fixture_sha256"],
        "journey_sha256": metadata["journey_sha256"],
        "emulator": "Android TV API 34 x86 / 1920x1080 / 320 dpi",
        "app_rules": len(profile.splitlines()),
        "source_journey_method_counts": check_source(profile),
        "source_profile_sha256": hashlib.sha256(profile.encode()).hexdigest(),
        "status": "generated source candidate; not packaged, installed or performance-validated",
    }
    (output / "evidence.json").write_text(json.dumps(evidence, indent=2, sort_keys=True) + "\n")


def main() -> None:
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("archive", type=Path)
    cli.add_argument("output", type=Path)
    cli.add_argument("--source-sha", required=True)
    args = cli.parse_args()
    export(args.archive, args.output, args.source_sha)


if __name__ == "__main__":
    main()
