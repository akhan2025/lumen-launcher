"""Summarize fixed Lumen synchronous Trace sections from text Android atrace.

This is an offline parser, not a trace collector; it does not invoke ADB or
emit raw markers, task names, thread/process IDs, or arbitrary trace labels.
"""
import argparse
import json
import math
import re
import statistics
from collections import defaultdict
from pathlib import Path

SECTIONS = (
    "lumen.ambient.legacyHeaders",
    "lumen.ambient.manifest",
    "lumen.ambient.headers",
    "lumen.ambient.verifyPreviewOriginal",
    "lumen.ambient.previewOriginalHeader",
    "lumen.ambient.verifyThumbnail",
    "lumen.ambient.decodeThumbnail",
    "lumen.ambient.decodePreviewOriginal",
    "lumen.ambient.verifyPhoto",
    "lumen.ambient.decodePhoto",
)
SECTION_BYTES = {label.encode("ascii"): label for label in SECTIONS}
MAX_TRACE_BYTES = 64 * 1024 * 1024
MAX_LINE_BYTES = 16384
MAX_THREADS = 8192
MAX_DEPTH = 256
MAX_SAMPLES = 100_000

# Typical ftrace lines have an optional parenthesized TGID and one flags
# field. The thread ID is the task suffix, NOT the process ID in B markers.
# Accept 1-9 decimal timestamp digits; convert to integer nanoseconds.
MARKER = re.compile(
    rb"^.*?-(?P<tid>[0-9]{1,10})\s+(?:\(\s*(?:[0-9]+|-+)\s*\)\s+)?"
    rb"\[[0-9]+\]\s+(?:\S+\s+)?(?P<sec>[0-9]{1,12})\.(?P<frac>[0-9]{1,9}):\s+"
    rb"tracing_mark_write:\s*(?P<body>[^\r\n]*)\s*$"
)
BUFFER_COUNTS = re.compile(rb"^#\s*entries-in-buffer/entries-written:\s*([0-9]+)/([0-9]+)")
LOST_EVENTS = re.compile(rb"\[LOST\s+([0-9]+)\s+EVENTS\]")
PID = re.compile(rb"[0-9]{1,10}")


def distribution(values):
    ordered = sorted(values)
    # Values are integer elapsed nanoseconds; preserve microsecond precision
    # in milliseconds without subtracting floating point absolute times.
    def ms(value):
        return round(value / 1_000_000, 3)
    return {
        "n": len(ordered),
        "median_ms": ms(statistics.median(ordered)),
        "p95_nearest_rank_ms": ms(ordered[math.ceil(len(ordered) * .95) - 1]),
        "min_ms": ms(ordered[0]),
        "max_ms": ms(ordered[-1]),
    }


def summarize_trace(source):
    """Read a binary stream containing uncompressed ftrace/atrace text."""
    stacks = {}
    last_timestamp = {}  # only active stacks, bounded alongside stacks
    samples = defaultdict(list)
    diagnostics = {
        "complete_known_spans": 0,
        "incomplete_known_spans": 0,
        "unmatched_end_markers": 0,
        "malformed_synchronous_markers": 0,
        "mismatched_process_markers": 0,
        "nonmonotonic_markers": 0,
        "reported_lost_events": 0,
        "trace_buffer_overwrite_reported": False,
    }

    def discard(tid):
        last_timestamp.pop(tid, None)
        for _, label, _ in stacks.pop(tid, []):
            if label is not None:
                diagnostics["incomplete_known_spans"] += 1

    def discard_all():
        for tid in list(stacks):
            discard(tid)

    byte_count = 0
    while True:
        raw = source.readline(MAX_LINE_BYTES + 1)
        if not raw:
            break
        byte_count += len(raw)
        if len(raw) > MAX_LINE_BYTES or byte_count > MAX_TRACE_BYTES:
            raise ValueError("Trace exceeds configured input bounds")
        if raw.startswith(b"#"):
            counts = BUFFER_COUNTS.match(raw)
            if counts and int(counts[2]) > int(counts[1]):
                diagnostics["trace_buffer_overwrite_reported"] = True
            continue
        lost = LOST_EVENTS.search(raw)
        if lost:
            # Event loss can hide an intermediate synchronous begin/end.
            # Conservatively invalidate every pending stack across this gap.
            diagnostics["reported_lost_events"] += int(lost[1])
            discard_all()
            continue
        event = MARKER.match(raw)
        if event is None:
            continue  # unrelated ftrace records and atrace headers
        body = event["body"]
        if body != b"E" and not body.startswith((b"B|", b"E|")):
            continue  # async/counter/instant events are not synchronous
        tid = int(event["tid"])
        timestamp = int(event["sec"]) * 1_000_000_000 + int(event["frac"].ljust(9, b"0"))
        if tid in last_timestamp and timestamp < last_timestamp[tid]:
            diagnostics["nonmonotonic_markers"] += 1
            discard(tid)
            continue
        if body.startswith(b"B|"):
            fields = body.split(b"|", 2)
            if len(fields) != 3 or not PID.fullmatch(fields[1]) or not fields[2]:
                diagnostics["malformed_synchronous_markers"] += 1
                discard(tid)
                continue
            if tid not in stacks:
                if len(stacks) >= MAX_THREADS:
                    raise ValueError("Trace exceeds active-thread bound")
                stacks[tid] = []
            stack = stacks[tid]
            if len(stack) >= MAX_DEPTH:
                raise ValueError("Trace exceeds synchronous nesting bound")
            # Unknown labels remain anonymous stack entries so their ends
            # cannot close a known outer span prematurely.
            stack.append((int(fields[1]), SECTION_BYTES.get(fields[2]), timestamp))
            last_timestamp[tid] = timestamp
            continue

        end_pid = None
        if body != b"E":
            field = body[2:]
            if not PID.fullmatch(field):
                diagnostics["malformed_synchronous_markers"] += 1
                discard(tid)
                continue
            end_pid = int(field)
        if tid not in stacks:
            diagnostics["unmatched_end_markers"] += 1
            continue
        stack = stacks[tid]
        begin_pid, label, begin_timestamp = stack[-1]
        if end_pid is not None and end_pid != begin_pid:
            diagnostics["mismatched_process_markers"] += 1
            discard(tid)
            continue
        stack.pop()
        if not stack:
            del stacks[tid]
            del last_timestamp[tid]
        else:
            last_timestamp[tid] = timestamp
        if label is not None:
            diagnostics["complete_known_spans"] += 1
            if diagnostics["complete_known_spans"] > MAX_SAMPLES:
                raise ValueError("Trace exceeds known-span sample bound")
            samples[label].append(timestamp - begin_timestamp)
    discard_all()
    if not samples:
        raise ValueError("No complete known Lumen ambient trace sections observed")
    return {
        "version": 1,
        "measurement": (
            "Elapsed synchronous begin/end span on one traced thread. Includes "
            "I/O and scheduling wait within the scope; not exclusive CPU time "
            "or end-to-end/pixel presentation. Missing or overwritten events "
            "can bias evidence; only completed spans are summarized."
        ),
        "sections": {section: distribution(samples[section]) for section in SECTIONS if section in samples},
        "unobserved_sections": [section for section in SECTIONS if section not in samples],
        "diagnostics": diagnostics,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path, help="plain-text, uncompressed atrace output")
    args = parser.parse_args()
    try:
        if args.trace.stat().st_size > MAX_TRACE_BYTES:
            raise ValueError("Trace exceeds configured input bounds")
        with args.trace.open("rb") as source:
            report = summarize_trace(source)
    except OSError:
        # Do not print possibly sensitive input paths or raw records.
        parser.exit(1, "Unable to read ambient trace\n")
    except ValueError as exc:
        parser.exit(1, f"Invalid ambient trace: {exc}\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
