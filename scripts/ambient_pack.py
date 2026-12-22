"""Offline validation of an ignored Lumen ambient catalog. No ADB or network."""
from datetime import date
import json
from pathlib import Path
import re
import runpy
import unicodedata

MAX_ENTRIES = 512
MAX_MANIFEST_BYTES = 256 * 1024
MAX_JPEG_BYTES = 3 * 1024 * 1024
MAX_THUMB_BYTES = 256 * 1024
MAX_PROVENANCE_BYTES = 1024 * 1024
CATEGORIES = {"landscapes", "wildlife", "cities", "fine-art"}
SLUG = re.compile(r"[a-z0-9][a-z0-9-]{0,63}")
HASH = re.compile(r"[a-f0-9]{64}")

# Reuse the established local wallpaper validator's bounded, dependency-free
# JPEG marker and source-URL checks. These are NOT a complete pixel decode.
_wallpaper = runpy.run_path(str(Path(__file__).with_name("validate-wallpaper-pack.py")))
inspect_jpeg = _wallpaper["inspect_jpeg"]
is_source_url = _wallpaper["is_source_url"]


def _source(root, relative):
    path = root / relative
    if not path.is_file() or path.resolve(strict=True) != path:
        raise ValueError("missing or symlinked file")
    return path


def _unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON field")
        result[key] = value
    return result


def _json(root, relative, limit):
    file = _source(root, relative)
    if not 0 < file.stat().st_size <= limit:
        raise ValueError("invalid JSON byte size")
    with file.open("rb") as stream:
        content = stream.read(limit + 1)
    if not 0 < len(content) <= limit:
        raise ValueError("invalid JSON byte size")
    try:
        return json.loads(content.decode("utf-8"), object_pairs_hook=_unique_object)
    except (ValueError, UnicodeError, RecursionError):
        raise ValueError("invalid JSON document") from None


def _plain(value, limit):
    if not isinstance(value, str):
        return False
    # No control, formatting, or unpaired surrogate characters in display text.
    value = value.strip()
    return (bool(value) and not any(unicodedata.category(c) in ("Cc", "Cf", "Cs") for c in value)
            and len(value.encode("utf-16-le")) // 2 <= limit)


def _image(root, relative, byte_limit, expected_bytes, expected_hash, preview):
    if type(expected_bytes) is not int or not 0 < expected_bytes < byte_limit:
        raise ValueError("invalid declared JPEG byte size")
    if not isinstance(expected_hash, str) or not HASH.fullmatch(expected_hash):
        raise ValueError("invalid declared JPEG digest")
    path = _source(root, relative)
    if path.stat().st_size != expected_bytes:
        raise ValueError("JPEG byte size mismatch")
    (width, height), digest = inspect_jpeg(path, byte_limit)
    if path.stat().st_size != expected_bytes or digest != expected_hash:
        raise ValueError("JPEG digest mismatch")
    if width * height > 24_000_000 or preview and (width > 320 or height > 320):
        raise ValueError("JPEG dimensions exceed limit")


def _provenance(root, entries):
    document = _json(root, "provenance.json", MAX_PROVENANCE_BYTES)
    photos = document.get("photos") if isinstance(document, dict) else None
    if not isinstance(photos, list) or len(photos) != len(entries):
        raise ValueError("provenance must cover every catalog entry exactly once")
    expected = {entry["id"]: entry["sha256"] for entry in entries}
    seen = set()
    for record in photos:
        if not isinstance(record, dict):
            raise ValueError("invalid provenance record")
        slug = record.get("id")
        if not isinstance(slug, str) or slug not in expected or slug in seen:
            raise ValueError("invalid or duplicate provenance identity")
        seen.add(slug)
        if record.get("sha256") != expected[slug]:
            raise ValueError("provenance digest mismatch")
        if not is_source_url(record.get("source_page")) or not is_source_url(record.get("license_url")):
            raise ValueError("missing provenance source or license URL")
        if not _plain(record.get("license"), 200):
            raise ValueError("missing provenance license")
        try:
            date.fromisoformat(record.get("retrieved_on"))
        except (ValueError, TypeError):
            raise ValueError("invalid provenance retrieval date") from None


def validate_pack(pack: Path, require_provenance=False):
    """Return validated manifest records; raise ValueError on malformed content.
    Does not print or write any files. Caller should copy only these fixed paths
    and catalog.json. The original private provenance never needs to be copied."""
    try:
        if pack.is_symlink() or not pack.is_dir():
            raise ValueError("missing or symlinked ambient pack")
        root = pack.resolve(strict=True)
        document = _json(root, "catalog.json", MAX_MANIFEST_BYTES)
        if (not isinstance(document, dict) or type(document.get("version")) is not int
                or document["version"] != 1):
            raise ValueError("unrecognized catalog version")
        entries = document.get("entries")
        if not isinstance(entries, list) or not 0 < len(entries) <= MAX_ENTRIES:
            raise ValueError("empty or excessive catalog entries")
        seen = set()
        for index, entry in enumerate(entries, 1):
            try:
                if not isinstance(entry, dict):
                    raise ValueError("invalid catalog record")
                slug = entry.get("id")
                if not isinstance(slug, str) or not SLUG.fullmatch(slug) or slug in seen:
                    raise ValueError("invalid or duplicate identity")
                seen.add(slug)
                if entry.get("category") not in CATEGORIES:
                    raise ValueError("unknown category")
                if not _plain(entry.get("title"), 120):
                    raise ValueError("invalid title")
                if "creator" in entry and not _plain(entry["creator"], 120):
                    raise ValueError("invalid creator")
                if "credit" in entry and not _plain(entry["credit"], 160):
                    raise ValueError("invalid credit")
                _image(root, slug + ".jpg", MAX_JPEG_BYTES, entry.get("bytes"), entry.get("sha256"), False)
                has_thumb = "thumbnailBytes" in entry or "thumbnailSha256" in entry
                if has_thumb:
                    _image(root, "thumbs/" + slug + ".jpg", MAX_THUMB_BYTES,
                           entry.get("thumbnailBytes"), entry.get("thumbnailSha256"), True)
            except (ValueError, TypeError, OSError, RuntimeError) as error:
                # All our messages are generic; OS errors can contain paths.
                reason = str(error) if type(error) is ValueError else "unreadable or malformed record"
                raise ValueError(f"Catalog record {index}: {reason}") from None
        if require_provenance or (root / "provenance.json").exists():
            _provenance(root, entries)
        return entries
    except (OSError, TypeError, RuntimeError):
        raise ValueError("unreadable or malformed ambient pack") from None
