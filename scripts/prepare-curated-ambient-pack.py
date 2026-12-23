#!/usr/bin/env python3
"""Opt-in, local-only curator: retrieve item records, verify rights, prepare bounded JPEGs."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
import hashlib
from html.parser import HTMLParser
from io import BytesIO
import json
from pathlib import Path
import re
import shutil
import tempfile
import unicodedata
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, HTTPRedirectHandler, build_opener
from urllib.error import URLError

from PIL import Image, ImageCms, ImageOps

ROOT = Path(__file__).resolve().parents[1]
MAX_RESPONSE = 20 * 1024 * 1024
MAX_JPEG = 3 * 1024 * 1024
MAX_THUMB = 256 * 1024
MAX_SOURCE_PIXELS = 40_000_000
Image.MAX_IMAGE_PIXELS = MAX_SOURCE_PIXELS
UA = "LumenLauncher-Curation/1.0 (local user-selected art; https://github.com/akhan2025/lumen-launcher)"
HOSTS = {"commons.wikimedia.org", "thumb.wikimedia.org", "upload.wikimedia.org",
         "collectionapi.metmuseum.org", "images.metmuseum.org", "images2.metmuseum.org"}
CATEGORIES = {"landscapes", "wildlife", "cities", "fine-art"}
CC0 = "https://creativecommons.org/publicdomain/zero/1.0/"
FIELDS = "Artist|Attribution|Credit|LicenseShortName|LicenseUrl|ObjectName|ImageDescription|Restrictions|AttributionRequired|UsageTerms|Copyrighted"


def valid_source(uri):
    try:
        parsed = urlsplit(uri)
        return (parsed.scheme == "https" and parsed.hostname in HOSTS and
                parsed.port in (None, 443) and not parsed.username and not parsed.password)
    except (ValueError, TypeError):
        return False


class SourceRedirectHandler(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not valid_source(newurl):
            raise ValueError("Unexpected redirected host")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def request_bytes(url, cap=MAX_RESPONSE):
    if not valid_source(url):
        raise ValueError("Unexpected source host")
    opener = build_opener(SourceRedirectHandler)
    with opener.open(Request(url, headers={"User-Agent": UA, "Accept": "*/*"}), timeout=30) as res:
        if not valid_source(res.geturl()):
            raise ValueError("Unexpected redirected host")
        size = res.headers.get("Content-Length")
        if size and int(size) > cap:
            raise ValueError("Response too large")
        data = res.read(cap + 1)
        if len(data) > cap or not data:
            raise ValueError("Response empty or too large")
        return data


def request_json(url):
    return json.loads(request_bytes(url, 4 * 1024 * 1024))


class TextParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []
    def handle_data(self, data):
        self.parts.append(data)


def plain(value):
    parser = TextParser()
    parser.feed(value or "")
    return " ".join(" ".join(parser.parts).split())


def check_text(value, limit):
    if not value or len(value.encode("utf-16-le")) // 2 > limit or any(
        unicodedata.category(c) in ("Cc", "Cf") for c in value
    ):
        raise ValueError("Invalid or overlong display attribution/title")
    return value


def commons_records(candidates):
    params = {"action":"query", "titles":"|".join("File:" + x[3] for x in candidates),
              "prop":"imageinfo", "iiprop":"url|size|mime|extmetadata", "iiurlwidth":"2560",
              "iiextmetadatafilter":FIELDS, "format":"json", "formatversion":"2"}
    response = request_json("https://commons.wikimedia.org/w/api.php?" + urlencode(params))
    return {page["title"]: page["imageinfo"][0] for page in response["query"]["pages"] if page.get("imageinfo")}


def base_record(candidate, *, creator, source_page, title, license, license_url, source_image, **extra):
    category, identifier, provider, _, display_title = candidate
    return dict(id=identifier, category=category, title=check_text(display_title, 120),
                creator=check_text(creator, 120), source_title=title, provider=provider,
                license=license, license_url=license_url, source_page=source_page,
                source_image=source_image, **extra)


def commons_record(candidate, info):
    md = {k:v.get("value", "") for k,v in info["extmetadata"].items()}
    lic = md.get("LicenseShortName", "")
    link = md.get("LicenseUrl", "")
    # Reject unverified or nonstandard terms. Do not infer public-domain status
    # merely from file age or author. Use the item-specific metadata.
    m = re.fullmatch(r"CC (BY(?:-SA)?) (2\.0|2\.5|3\.0|4\.0)", lic)
    if m:
        canonical = f"https://creativecommons.org/licenses/{m[1].lower()}/{m[2]}/"
        if link.rstrip("/") != canonical.rstrip("/"):
            raise ValueError("Unexpected CC license URL")
    elif lic == "CC0" and link.rstrip("/") == CC0.rstrip("/"):
        canonical = CC0
    else:
        raise ValueError("No supported explicit Commons license")
    if plain(md.get("Restrictions", "")):
        raise ValueError("Source lists additional restrictions; review manually")
    if info["mime"] not in ("image/jpeg", "image/png"):
        raise ValueError("Unsupported source format")
    creator = plain(md.get("Artist", ""))
    attribution = plain(md.get("Attribution", "")) or creator
    credit = check_text(f"{attribution} · {lic}", 160)
    return base_record(candidate, creator=creator, source_page=info["descriptionurl"],
                       title=plain(md.get("ObjectName", "")) or candidate[3], license=lic,
                       license_url=canonical, source_image=info.get("thumburl") or info["url"],
                       original_url=info["url"], original_bytes=info["size"], credit=credit)


def museum_record(candidate):
    _, _, provider, object_id, _ = candidate
    if provider == "met":
        u = f"https://collectionapi.metmuseum.org/public/collection/v1/objects/{object_id}"
        d = request_json(u)
        if d.get("isPublicDomain") is not True or not d.get("primaryImage"):
            raise ValueError("Met object record not explicitly Open Access")
        return base_record(candidate, creator=d["artistDisplayName"], title=d["title"],
                           source_page=d["objectURL"], license="CC0", license_url=CC0,
                           source_image=d["primaryImage"], fallback_image=d.get("primaryImageSmall"),
                           credit=check_text(d["artistDisplayName"] + " · The Met · CC0", 160),
                           institution="The Metropolitan Museum of Art", object_id=object_id,
                           accession=d.get("accessionNumber"), artwork_date=d.get("objectDate"))
    raise ValueError("Unsupported source provider")


def normalize_photo(data):
    with Image.open(BytesIO(data)) as src:
        if src.width * src.height > MAX_SOURCE_PIXELS or min(src.size) < 500 or max(src.size) < 1000:
            raise ValueError("Source too small or too large")
        if src.format not in ("JPEG", "PNG"):
            raise ValueError("Expected JPEG or PNG")
        src.load()
        im = ImageOps.exif_transpose(src)
        if im.info.get("icc_profile"):
            # Preserve visible color faithfully; avoid embedding source EXIF/GPS.
            im = ImageCms.profileToProfile(im, BytesIO(im.info["icc_profile"]),
                    ImageCms.createProfile("sRGB"), outputMode="RGB")
        else:
            im = im.convert("RGB")
        im.thumbnail((2560, 1440), Image.Resampling.LANCZOS)
        return im.copy()


def encode(im, cap, maximum_quality):
    for quality in range(maximum_quality, 59, -5):
        buffer = BytesIO()
        im.save(buffer, "JPEG", quality=quality, optimize=True, progressive=False, subsampling=0)
        if 0 < len(buffer.getvalue()) < cap:
            return buffer.getvalue()
    raise ValueError("Unable to keep JPEG within size cap")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def prepare(record, dest):
    source = record["source_image"]
    try:
        data = request_bytes(source)
        im = normalize_photo(data)
    except (URLError, ValueError, OSError):
        fallback = record.get("fallback_image")
        if not fallback and record.get("original_bytes", MAX_RESPONSE + 1) <= MAX_RESPONSE:
            fallback = record.get("original_url")
        if not fallback or fallback == source:
            raise
        source = fallback
        data = request_bytes(source)
        im = normalize_photo(data)
    photo = encode(im, MAX_JPEG, 90)
    im.thumbnail((320, 180), Image.Resampling.LANCZOS)
    thumb = encode(im, MAX_THUMB, 85)
    identifier = record["id"]
    photo_path, thumb_path = dest / f"{identifier}.jpg", dest / "thumbs" / f"{identifier}.jpg"
    try:
        photo_path.write_bytes(photo)
        thumb_path.write_bytes(thumb)
    except OSError:
        photo_path.unlink(missing_ok=True)
        thumb_path.unlink(missing_ok=True)
        raise
    entry = {key:record[key] for key in ("id","title","creator","category","credit")}
    entry.update(sha256=digest(photo), bytes=len(photo), thumbnailSha256=digest(thumb), thumbnailBytes=len(thumb))
    provenance = {key:val for key,val in record.items() if key not in ("original_bytes","fallback_image","credit")}
    provenance.update(source_image=source, source_sha256=digest(data), sha256=entry["sha256"],
                      retrieved_on=datetime.now(timezone.utc).date().isoformat(),
                      modifications="Fitted without crop; EXIF orientation corrected; converted to sRGB, resized and re-encoded JPEG; matching thumbnail. Source metadata stripped.",
                      thumbnail_sha256=entry["thumbnailSha256"], bytes=entry["bytes"])
    return entry, provenance


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources", type=Path, default=ROOT/"docs"/"ambient-curation-sources.json")
    parser.add_argument("--output", type=Path, default=ROOT/"local-wallpapers"/"ambient-curation")
    args = parser.parse_args()
    candidates = json.loads(args.sources.read_text(encoding="utf-8"))
    if not isinstance(candidates, list) or not 1 <= len(candidates) <= 60 or any(
        not isinstance(c, list) or len(c) != 5 or not isinstance(c[0], str) or c[0] not in CATEGORIES or
        not isinstance(c[1], str) or not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,63}", c[1]) or
        c[2] not in ("commons", "met") or
        not isinstance(c[3], str if c[2] == "commons" else int) or
        not isinstance(c[4], str) or not c[4] for c in candidates):
        parser.error("Invalid curation source list")
    if len({c[1] for c in candidates}) != len(candidates):
        parser.error("Duplicate source IDs")
    parent = ROOT/"local-wallpapers"
    parent.mkdir(mode=0o700, exist_ok=True)
    if parent.is_symlink() or args.output.parent.resolve() != parent.resolve() or args.output.exists() or args.output.is_symlink():
        parser.error("Specify a new direct child directory of ignored local-wallpapers; existing packs are never overwritten")
    dest = Path(tempfile.mkdtemp(prefix=".curation-", dir=parent))
    (dest/"thumbs").mkdir()
    errors = []
    records = {}
    commons = [c for c in candidates if c[2] == "commons"]
    try:
        for i in range(0, len(commons), 12):
            batch = commons[i:i+12]
            try:
                data = commons_records(batch)
            except Exception as exc:
                errors.extend({"id":c[1], "reason":str(exc)} for c in batch)
                continue
            for c in batch:
                try:
                    records[c[1]] = commons_record(c, data["File:" + c[3]])
                except Exception as exc:
                    errors.append({"id":c[1], "reason":str(exc)})
        others = [c for c in candidates if c[2] != "commons"]
        def museum(c):
            try:
                return c[1], museum_record(c), None
            except Exception as exc:
                return c[1], None, str(exc)
        with ThreadPoolExecutor(max_workers=4) as pool:
            for identifier, record, error in pool.map(museum, others):
                if error:
                    errors.append({"id":identifier,"reason":error})
                else:
                    records[identifier] = record
        print(f"Verified {len(records)} source records", flush=True)
        entries, provenance = [], []
        def fetch(record):
            try:
                e, p = prepare(record, dest)
                return e, p, None
            except Exception as exc:
                return None, None, {"id":record["id"],"reason":str(exc)}
        ordered = [records[c[1]] for c in candidates if c[1] in records]
        with ThreadPoolExecutor(max_workers=4) as pool:
            for entry, record, error in pool.map(fetch, ordered):
                if error:
                    errors.append(error)
                    print(f"Skipped {error['id']}: {error['reason']}", flush=True)
                else:
                    entries.append(entry)
                    provenance.append(record)
                    print(f"Prepared {entry['id']}: {entry['bytes']} bytes", flush=True)
        if not entries:
            raise ValueError("No images prepared")
        for filename, value in (("catalog.json", {"version":1,"entries":entries}),
                                ("provenance.json", {"photos":provenance}),
                                ("skipped.json", errors)):
            (dest/filename).write_text(json.dumps(value, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
        dest.rename(args.output)
        print(json.dumps({"counts":{c:sum(x["category"]==c for x in entries) for c in sorted(CATEGORIES)},
                          "entries":len(entries), "skipped":len(errors),
                          "jpeg_bytes":sum(x["bytes"]+x["thumbnailBytes"] for x in entries)}))
        return int(bool(errors))
    finally:
        if dest.exists():
            shutil.rmtree(dest)


if __name__ == "__main__":
    raise SystemExit(main())
