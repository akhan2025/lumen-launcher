#!/usr/bin/env python3
"""Verify a private, offline ambient catalog without decoding or installing it."""
import argparse
from collections import Counter
import json
from pathlib import Path

from ambient_pack import validate_pack


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pack", type=Path, default=Path(__file__).resolve().parents[1] / "local-wallpapers" / "ambient")
    parser.add_argument("--require-provenance", action="store_true")
    args = parser.parse_args()
    try:
        entries = validate_pack(args.pack, args.require_provenance)
    except ValueError as error:
        print(json.dumps({"valid": False, "error": str(error)}))
        return 1
    print(json.dumps({"valid": True, "photos": len(entries),
                      "thumbnails": sum("thumbnailBytes" in record for record in entries),
                      "categories": dict(Counter(record["category"] for record in entries)),
                      "note": "File size, digest and JPEG header checks only; verify image rights and actual pixel decoding separately."},
                     indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
