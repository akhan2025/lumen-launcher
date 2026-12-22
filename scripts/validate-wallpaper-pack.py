#!/usr/bin/env python3
"""Inspect an ignored local Lumen photo pack. Read-only; no ADB or network."""
import argparse
from collections import Counter
from datetime import date
import hashlib
import json
from pathlib import Path
import sys
import unicodedata
from urllib.parse import urlsplit


CATEGORIES = {
    "landscapes": "alpine coast forest aurora desert dolomites waterfall banff napali",
    "wildlife": "fox wolf elephant owl",
    "cities": "new-york tokyo kyoto amsterdam paris",
    "fine-art": "turner monet cole hokusai van-gogh bierstadt",
}
CATEGORY = {photo: category for category, ids in CATEGORIES.items() for photo in ids.split()}
SOF_MARKERS = {0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF}


def inspect_jpeg(path, byte_limit):
    if path.is_symlink() or not path.is_file():
        raise ValueError("missing or symlinked JPEG")
    if not 0 < path.stat().st_size < byte_limit:
        raise ValueError("JPEG exceeds size limit or is empty")
    with path.open("rb") as stream:
        data = stream.read(byte_limit)
    if not 0 < len(data) < byte_limit:
        raise ValueError("JPEG exceeds size limit or is empty")
    if not data.startswith(b"\xff\xd8") or not data.endswith(b"\xff\xd9"):
        raise ValueError("missing JPEG start or end marker")
    dimensions = None
    cursor = 2
    # Inspect bounded marker metadata up to the first scan. This does not
    # decode the entropy stream; Android's decoder still validates pixels.
    while cursor < len(data) - 2:
        if data[cursor] != 0xFF:
            raise ValueError("malformed JPEG marker sequence")
        while cursor < len(data) and data[cursor] == 0xFF:
            cursor += 1
        if cursor + 2 >= len(data):
            break
        marker = data[cursor]
        cursor += 1
        length = int.from_bytes(data[cursor:cursor + 2], "big")
        if length < 2 or cursor + length > len(data) - 2:
            raise ValueError("malformed JPEG segment length")
        payload = cursor + 2
        if marker in SOF_MARKERS:
            if length < 8:
                raise ValueError("malformed JPEG frame header")
            precision, components = data[payload], data[payload + 5]
            height = int.from_bytes(data[payload + 1:payload + 3], "big")
            width = int.from_bytes(data[payload + 3:payload + 5], "big")
            if (precision != 8 or components not in (1, 3) or
                    length != 8 + 3 * components or not width or not height):
                raise ValueError("expected an 8-bit grayscale or RGB JPEG")
            dimensions = (width, height)
        elif marker == 0xDA:
            if dimensions is None or length < 6 or cursor + length >= len(data) - 2:
                raise ValueError("missing JPEG frame or scan data")
            return dimensions, hashlib.sha256(data).hexdigest()
        cursor += length
    raise ValueError("missing JPEG frame or scan data")


def validate_credit(path):
    if path.is_symlink() or not path.is_file() or not 0 < path.stat().st_size <= 1024:
        raise ValueError("invalid credit file or symlink")
    with path.open("rb") as stream:
        data = stream.read(1025)
    if not 0 < len(data) <= 1024:
        raise ValueError("credit exceeds byte limit")
    text = data.decode("utf-8").strip()
    if (not 0 < len(text.encode("utf-16-le")) // 2 <= 160 or
            any(unicodedata.category(char) in ("Cc", "Cf") for char in text)):
        raise ValueError("credit must be one plain-text line of at most 160 UTF-16 units")


def is_source_url(value):
    if not isinstance(value, str):
        return False
    try:
        url = urlsplit(value)
        return bool(url.scheme in ("http", "https") and url.hostname and
                    not url.username and not url.password)
    except ValueError:
        return False


def provenance(root, ids, hashes, errors, warnings, strict):
    path = root / "provenance.json"
    missing = errors if strict else warnings
    if not path.exists() and not path.is_symlink():
        missing.append("No local provenance.json; verify rights and sources before sharing images")
        return
    try:
        if path.is_symlink() or not path.is_file() or not 0 < path.stat().st_size <= 512 * 1024:
            raise ValueError()
        with path.open("rb") as stream:
            data = stream.read(512 * 1024 + 1)
        if len(data) > 512 * 1024:
            raise ValueError()
        records = json.loads(data.decode("utf-8"))
        records = records.get("photos") if isinstance(records, dict) else None
        if not isinstance(records, list) or len(records) > len(CATEGORY):
            raise ValueError()
    except (ValueError, OSError, UnicodeError, RecursionError):
        errors.append("Malformed, oversized or symlinked provenance.json")
        return
    seen = set()
    for index, record in enumerate(records, 1):
        identifier = record.get("id") if isinstance(record, dict) else None
        if not isinstance(identifier, str) or identifier not in CATEGORY:
            errors.append(f"Provenance entry {index}: unrecognized ID")
            continue
        if identifier in seen:
            errors.append(f"{identifier}: duplicate provenance ID")
            continue
        seen.add(identifier)
        if identifier not in ids:
            errors.append(f"{identifier}: provenance entry has no matching JPEG")
        expected = record.get("jpeg_sha256")
        if expected is None:
            missing.append(f"{identifier}: missing JPEG digest in provenance")
        elif not isinstance(expected, str) or expected != hashes.get(identifier):
            errors.append(f"{identifier}: stale or invalid JPEG digest in provenance")
        if record.get("category") != CATEGORY[identifier]:
            errors.append(f"{identifier}: mismatched provenance category")
        if any(not isinstance(record.get(field), str) or not record[field].strip()
               for field in ("title", "creator", "license", "modifications")):
            errors.append(f"{identifier}: incomplete provenance description")
        if record.get("rights_basis") == "own-photo":
            if any(record.get(field) is not None and not is_source_url(record.get(field))
                   for field in ("source_page", "license_url")):
                errors.append(f"{identifier}: own-photo source and rights links must be HTTP(S) or null")
        elif not all(is_source_url(record.get(field)) for field in ("source_page", "license_url")):
            errors.append(f"{identifier}: provenance requires source and rights HTTP(S) links")
        try:
            recorded = record.get("retrieved_on")
            if date.fromisoformat(recorded).isoformat() != recorded:
                raise ValueError()
        except (TypeError, ValueError):
            errors.append(f"{identifier}: retrieval date must be YYYY-MM-DD")
    for identifier in sorted(ids - seen):
        missing.append(f"{identifier}: missing provenance record")


def inspect_pack(root, strict):
    errors, warnings = [], []
    counts = dict.fromkeys(CATEGORIES, 0)
    pack = root / "wallpapers"
    previews = pack / "thumbs"
    if any(path.is_symlink() or not path.is_dir() for path in (root, pack, previews)):
        errors.append("Pack, wallpapers and thumbs must be real local directories, not symlinks")
        return dict(counts=counts, errors=errors, warnings=warnings)
    photos = sorted(pack.glob("*.jpg"))
    if not photos:
        errors.append("No local JPEGs")
    ids = {path.stem for path in photos if path.stem in CATEGORY}
    digests = {}
    photo_hashes = {}
    for photo in photos:
        identifier = photo.stem
        if identifier not in CATEGORY:
            errors.append("Unrecognized photo ID")
            continue
        counts[CATEGORY[identifier]] += 1
        try:
            (width, height), digest = inspect_jpeg(photo, 3 * 1024 * 1024)
            if width * height > 24_000_000:
                errors.append(f"{identifier}: source exceeds 24 megapixels")
            if digest in digests:
                warnings.append(f"{identifier}: byte-identical image to {digests[digest]}")
            digests[digest] = identifier
            photo_hashes[identifier] = digest
        except (OSError, ValueError) as exc:
            errors.append(f"{identifier}: {exc if isinstance(exc, ValueError) else 'unreadable JPEG'}")
        try:
            (width, height), _ = inspect_jpeg(previews / photo.name, 256 * 1024)
            if width * height > 2_000_000:
                errors.append(f"{identifier}: thumbnail exceeds 2 megapixels")
        except (OSError, ValueError) as exc:
            errors.append(f"{identifier}: preview: {exc if isinstance(exc, ValueError) else 'unreadable JPEG'}")
        credit = pack / (identifier + ".credit.txt")
        if credit.exists() or credit.is_symlink():
            try:
                validate_credit(credit)
            except (OSError, UnicodeError, ValueError):
                errors.append(f"{identifier}: invalid plain-text credit or symlink")
        else:
            warnings.append(f"{identifier}: no optional display credit")
    for path in previews.glob("*.jpg"):
        if path.stem not in ids:
            errors.append("Orphan or unrecognized thumbnail")
    for path in pack.glob("*.credit.txt"):
        if path.name.removesuffix(".credit.txt") not in ids:
            errors.append("Orphan or unrecognized credit sidecar")
    provenance(root, ids, photo_hashes, errors, warnings, strict)
    return dict(counts=counts, errors=errors, warnings=warnings)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pack", type=Path, default=Path(__file__).resolve().parents[1] / "local-wallpapers")
    parser.add_argument("--require-provenance", action="store_true",
                        help="fail on missing provenance, not merely warn")
    args = parser.parse_args()
    report = inspect_pack(args.pack, args.require_provenance)
    # No personal filenames, credits, provenance strings or source URLs in output.
    report["note"] = "JPEG header checks and provenance structure only; does not decode pixels or verify legal rights."
    print(json.dumps(report, indent=2, ensure_ascii=True))
    return int(bool(report["errors"]))


if __name__ == "__main__":
    sys.exit(main())
