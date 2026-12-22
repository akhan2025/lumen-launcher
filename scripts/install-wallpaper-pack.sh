#!/bin/bash
# Private local wallpaper pack: only copies approved files to Lumen's own directory.
set -euo pipefail
cd "$(dirname "$0")/.."
STATE="${LUMEN_STATE_DIR:?Point LUMEN_STATE_DIR to the enrolled TV migration state}"
PACK="$PWD/local-wallpapers/wallpapers"
export PYTHONPATH="$PWD/scripts"
python3 - "$STATE" "$PACK" <<'PY'
import fcntl
import json
import os
import pathlib
import sys
import unicodedata
from launcher_device import adb, configure_target, identity, shell, require, validate

configure_target()
os.umask(0o077)
state_dir = pathlib.Path(sys.argv[1])
require((state_dir / "migration.json").is_file(), "Missing enrolled migration snapshot")
pack = pathlib.Path(sys.argv[2])
allowed = {"alpine","coast","forest","fox","wolf","new-york","tokyo","turner","monet","cole",
           "aurora","desert","dolomites","waterfall","banff","napali","kyoto","amsterdam",
           "paris","elephant","owl","hokusai","van-gogh","bierstadt"}
files = sorted(pack.glob("*.jpg"))
require(files, "No wallpapers found in the local pack")
require(not pack.is_symlink() and not (pack / "thumbs").is_symlink(),
        "Wallpaper or preview directory must not be a symlink")
credits = {}
for file in files:
    require(file.stem in allowed and not file.is_symlink(), "Unrecognized or symlinked wallpaper")
    thumb = pack / "thumbs" / file.name
    for path, cap in ((file, 3 * 1024 * 1024), (thumb, 256 * 1024)):
        require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size < cap,
                "Invalid or missing JPEG/thumbnail")
        with path.open("rb") as f:
            require(f.read(2) == b"\xff\xd8", "Expected JPEG file")
    credit = pack / (file.stem + ".credit.txt")
    if credit.exists() or credit.is_symlink():
        require(credit.is_file() and not credit.is_symlink() and 0 < credit.stat().st_size <= 1024,
                "Invalid photo credit sidecar")
        try:
            text = credit.read_text(encoding="utf-8").strip()
        except (UnicodeError, OSError):
            require(False, "Invalid UTF-8 photo credit")
        require(0 < len(text.encode("utf-16-le")) // 2 <= 160 and
                not any(unicodedata.category(c) in ("Cc", "Cf") for c in text),
                "Credit must be a single plain-text line (up to 160 characters)")
        credits[file.stem] = credit

# Hold the same lock used by staging/recovery for the entire transfer. Do not
# write until the expected TV, platform and original hardware snapshot match.
with (state_dir / "lock").open("a") as lock:
    fcntl.flock(lock, fcntl.LOCK_EX)
    state = json.loads((state_dir / "migration.json").read_text())
    validate(state, identity())
    require(state["installed"] and state["smoked"], "Lumen must already be staged")
    dest = "/sdcard/Android/data/app.lumen.tv/files/wallpapers"
    shell("mkdir", "-p", dest + "/thumbs")
    for file in files:
        adb("push", str(file), dest + "/" + file.name)
        adb("push", str(pack / "thumbs" / file.name), dest + "/thumbs/" + file.name)
        # Only update metadata for the explicitly imported photo. Remove an
        # old credit if a replacement photo has no sidecar, to avoid
        # attributing the replacement to the previous photographer.
        credit_dest = dest + "/" + file.stem + ".credit.txt"
        if file.stem in credits:
            adb("push", str(credits[file.stem]), credit_dest)
        else:
            shell("rm", "-f", credit_dest)
print(f"Copied {len(files)} personal wallpapers and matching thumbnails to Lumen's directory")
PY
