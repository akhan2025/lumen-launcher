#!/usr/bin/env python3
"""Explicitly copy a validated private gallery to an enrolled Google TV.

No launcher/system changes, network sourcing, or implicit device selection.
"""
import argparse
import fcntl
import json
import os
from pathlib import Path
import sys
import tempfile
import uuid

from ambient_pack import validate_pack
from launcher_device import adb, configure_target, identity, require, shell, validate

DEST = "/sdcard/Android/data/app.lumen.tv/files/ambient"


def artwork_paths(entries):
    for entry in entries:
        name = entry["id"] + ".jpg"
        yield name
        if entry.get("thumbnailSha256") is not None:
            yield "thumbs/" + name


def snapshot_pack(pack, snapshot):
    entries = validate_pack(pack, require_provenance=True)
    require(entries, "The ambient pack is empty; no changes made")
    (snapshot / "thumbs").mkdir()
    for relative in [*artwork_paths(entries), "catalog.json", "provenance.json"]:
        limit = (1024 * 1024 if relative == "provenance.json" else
                 256 * 1024 if relative == "catalog.json" or relative.startswith("thumbs/") else
                 3 * 1024 * 1024)
        with (pack / relative).open("rb") as stream:
            content = stream.read(limit + 1)
        require(0 < len(content) <= limit, "Source changed or exceeded its import bound")
        (snapshot / relative).write_bytes(content)
    # Second validation binds the immutable transfer snapshot to the exact
    # manifest, size, digest and provenance, even if the original pack changes.
    return validate_pack(snapshot, require_provenance=True)


def transfer(snapshot, entries, state_dir):
    configure_target()
    require((state_dir / "migration.json").is_file(), "Missing enrolled migration snapshot")
    with (state_dir / "lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        state = json.loads((state_dir / "migration.json").read_text())
        validate(state, identity())
        require(state["installed"] and state["smoked"], "Lumen must already be staged")
        # Stage all files before touching live artwork. The manifest is committed
        # last; an interrupted promotion may temporarily hide changed entries,
        # but the app refuses to display stale attributions or unverified bytes.
        # No existing photo, Home wallpaper or unrelated data is removed.
        incoming = DEST + "/.incoming-" + uuid.uuid4().hex
        paths = list(artwork_paths(entries))
        shell("mkdir", "-p", incoming + "/thumbs")
        for relative in [*paths, "catalog.json"]:
            adb("push", str(snapshot / relative), incoming + "/" + relative)
        shell("mkdir", "-p", DEST + "/thumbs")
        for relative in paths:
            shell("mv", "-f", incoming + "/" + relative, DEST + "/" + relative)
        shell("mv", "-f", incoming + "/catalog.json", DEST + "/catalog.json")
        shell("rmdir", incoming + "/thumbs", incoming)


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--pack", required=True, type=Path, help="Local ambient directory")
    args.add_argument("--state-dir", type=Path, default=os.environ.get("LUMEN_STATE_DIR"),
                      help="Enrolled migration state directory (or LUMEN_STATE_DIR)")
    options = args.parse_args()
    os.umask(0o077)
    try:
        require(options.state_dir is not None, "Set --state-dir or LUMEN_STATE_DIR")
        with tempfile.TemporaryDirectory(prefix="lumen-ambient-") as temp:
            snapshot = Path(temp)
            entries = snapshot_pack(options.pack, snapshot)
            transfer(snapshot, entries, options.state_dir)
        print(f"Installed {len(entries)} locally validated ambient artworks.")
    except (OSError, ValueError, RuntimeError, KeyError) as exc:
        print(f"Ambient import did not complete: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
