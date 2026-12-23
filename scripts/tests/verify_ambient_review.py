#!/usr/bin/env python3
"""Check that all required emulator-only gallery review frames were captured."""
import argparse
from pathlib import Path
import struct


FRAMES = (
    "07-ambient-gallery.png",
    "08-ambient-library.png",
    "09-ambient-playback-controls.png",
    "10-ambient-fill-crop.png",
    "11-ambient-original-aspect.png",
)


def check_review(directory, width, height):
    for name in FRAMES:
        path = directory / name
        with path.open("rb") as stream:
            header = stream.read(24)
        if (len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n"
                or header[8:16] != b"\x00\x00\x00\rIHDR"):
            raise ValueError(f"{name}: invalid PNG header")
        actual = struct.unpack(">II", header[16:24])
        if actual != (width, height):
            raise ValueError(f"{name}: expected {width}×{height}, captured {actual[0]}×{actual[1]}")
    return len(FRAMES)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("width", type=int)
    parser.add_argument("height", type=int)
    args = parser.parse_args()
    try:
        count = check_review(args.directory, args.width, args.height)
    except (ValueError, OSError) as exc:
        parser.exit(1, f"Gallery review evidence incomplete: {exc}\n")
    print(f"Verified {count} required {args.width}×{args.height} gallery review frames.")
