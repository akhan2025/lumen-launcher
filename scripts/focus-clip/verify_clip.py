"""Require complete pixel and D-pad evidence; do not interpret mismatch as success."""
import json
from pathlib import Path
import sys

LABELS = ("Banner", "Program", "Square")


def verify(report, viewport):
    assert report["version"] == 1 and report["status"] == "complete"
    assert report["viewport"] == viewport and report["remoteActionsVerified"] is True
    rows = report["observations"]
    assert len(rows) == 3 and tuple(row["focused"] for row in rows) == LABELS
    for row in rows:
        w, h = row["width"], row["height"]
        assert type(w) is int and type(h) is int and w > 100 and h > 100
        for key in ("differentPixels", "baselineRepeatDifferentPixels"):
            n = row[key]
            assert type(n) is int and 0 <= n <= w * h
    stable = all(row["baselineRepeatDifferentPixels"] == 0 for row in rows)
    identical = all(row["differentPixels"] == 0 for row in rows)
    assert report["stableBaseline"] is stable
    assert report["identicalPixels"] is identical
    assert report["eligibleForNextBenchmark"] is (stable and identical)
    return "eligible for controlled benchmark" if stable and identical else (
        "different pixels; retain production clip" if stable else
        "unstable repeat capture; inconclusive; retain production clip")


def main(path, viewport):
    folder = Path(path)
    report = json.loads((folder / "summary.json").read_text())
    result = verify(report, viewport)
    for i in range(3):
        for suffix in ("double", "single", "double-repeat"):
            screenshot = folder / f"focus-{i}-{suffix}.png"
            assert screenshot.stat().st_size > 100
            with screenshot.open("rb") as stream:
                assert stream.read(8) == b"\x89PNG\r\n\x1a\n"
    print(viewport, result, json.dumps(report))


if __name__ == "__main__":
    main(*sys.argv[1:])
