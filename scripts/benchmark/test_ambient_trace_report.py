import io
import json
import unittest
from unittest.mock import patch

from ambient_trace_report import summarize_trace

MANIFEST = "lumen.ambient.manifest"
HEADERS = "lumen.ambient.headers"
DECODE = "lumen.ambient.decodePhoto"


def marker(tid, timestamp, payload, tgid=123, name="Render-worker"):
    # Realistic atrace task-TID, parenthesized TGID, CPU, flags and clock.
    return f"{name}-{tid} ({tgid:5d}) [003] ...1 {timestamp}: tracing_mark_write: {payload}\n"


def report(*lines):
    return summarize_trace(io.BytesIO("".join(lines).encode()))


class AmbientTraceTest(unittest.TestCase):
    def test_nested_unknown_and_interleaved_same_pid_different_threads(self):
        result = report(
            "TRACE:\n# tracer: nop\n",
            marker(101, "2.001000", f"B|123|{MANIFEST}", name="private-task"),
            marker(102, "2.002000", f"B|123|{HEADERS}"),
            marker(101, "2.003000", "B|123|private/path/or/secret"),
            marker(102, "2.005000", "E|123"),
            marker(101, "2.006000", "E"),
            marker(101, "2.009000", "E|123"),
        )
        self.assertEqual(result["sections"][MANIFEST]["median_ms"], 8.0)
        self.assertEqual(result["sections"][HEADERS]["median_ms"], 3.0)
        self.assertEqual(result["diagnostics"]["complete_known_spans"], 2)
        self.assertNotIn("private-task", json.dumps(result))
        self.assertNotIn("private/path", json.dumps(result))
        self.assertNotIn(DECODE, result["sections"])
        self.assertIn(DECODE, result["unobserved_sections"])

    def test_nearest_rank_stats_and_timestamp_precision(self):
        lines = []
        for i, duration_ns in enumerate((1_000_000, 2_000_000, 3_000_000, 4_000_000, 20_000_000)):
            lines.extend([
                marker(321, f"{100 + i}.000000001", f"B|123|{DECODE}"),
                marker(321, f"{100 + i}.{duration_ns + 1:09d}", "E"),
            ])
        self.assertEqual(report(*lines)["sections"][DECODE],
                         {"n": 5, "median_ms": 3.0, "p95_nearest_rank_ms": 20.0,
                          "min_ms": 1.0, "max_ms": 20.0})

    def test_plain_header_without_tgid_async_and_counter_events_ignored(self):
        result = report(
            f"main-42 [001] .... 1.001: tracing_mark_write: B|42|{MANIFEST}\n",
            "main-42 [001] .... 1.002: tracing_mark_write: S|42|private async|1\n",
            "main-42 [001] .... 1.003: tracing_mark_write: C|42|private counter|1\n",
            "main-42 [001] .... 1.004: tracing_mark_write: F|42|private async|1\n",
            "main-42 [001] .... 1.005: tracing_mark_write: E\n",
        )
        self.assertEqual(result["sections"][MANIFEST]["median_ms"], 4.0)

    def test_incomplete_mismatched_and_lost_events_are_not_paired(self):
        result = report(
            "# entries-in-buffer/entries-written: 10/20   #P:2\n",
            marker(11, "1.000", "E"),
            marker(11, "1.001", f"B|123|{MANIFEST}"),
            marker(11, "1.002", "E|999"),
            marker(11, "1.003", f"B|123|{MANIFEST}"),
            "CPU:0 [LOST 3 EVENTS]\n",
            marker(11, "1.004", "E"),
            marker(11, "1.005", f"B|123|{MANIFEST}"),
            marker(11, "1.006", "B|not-a-number|anonymous"),
            marker(11, "1.007", "E"),
            marker(12, "2.001", f"B|123|{HEADERS}"),
            marker(12, "2.004", "E"),
            marker(11, "3.001", f"B|123|{MANIFEST}"),  # incomplete at EOF
        )
        self.assertEqual(set(result["sections"]), {HEADERS})
        self.assertEqual(result["diagnostics"]["incomplete_known_spans"], 4)
        self.assertEqual(result["diagnostics"]["unmatched_end_markers"], 3)
        self.assertEqual(result["diagnostics"]["mismatched_process_markers"], 1)
        self.assertEqual(result["diagnostics"]["malformed_synchronous_markers"], 1)
        self.assertEqual(result["diagnostics"]["reported_lost_events"], 3)
        self.assertTrue(result["diagnostics"]["trace_buffer_overwrite_reported"])

    def test_no_known_complete_span_is_error_and_fixed_exact_labels_only(self):
        for lines in (
            [],
            [marker(1, "1.001", f"B|123|{DECODE}")],
            [marker(1, "1.001", f"B|123|{DECODE}-private"), marker(1, "1.002", "E")],
            [marker(1, "1.001", f"B|123|{DECODE} "), marker(1, "1.002", "E")],
            [marker(1, "1.002", f"B|123|{DECODE}"), marker(1, "1.001", "E")],
            [marker(1, "1.001", f"B|123|{DECODE}"), marker(1, "1.002", "B|123|anonymous"),
             marker(1, "1.004", "E"), marker(1, "1.003", "E")],
        ):
            with self.subTest(lines=len(lines)), self.assertRaises(ValueError):
                report(*lines)

    def test_input_depth_size_and_sample_limits(self):
        with patch("ambient_trace_report.MAX_LINE_BYTES", 10), self.assertRaises(ValueError):
            report("x" * 11)
        with patch("ambient_trace_report.MAX_TRACE_BYTES", 4), self.assertRaises(ValueError):
            report("123\n", "5\n")
        with patch("ambient_trace_report.MAX_THREADS", 1), self.assertRaises(ValueError):
            report(marker(1, "1.001", "B|123|anonymous"), marker(2, "1.002", "B|123|anonymous"))
        with patch("ambient_trace_report.MAX_DEPTH", 1), self.assertRaises(ValueError):
            report(marker(1, "1.001", "B|123|anonymous"), marker(1, "1.002", "B|123|anonymous"))
        with patch("ambient_trace_report.MAX_SAMPLES", 0), self.assertRaises(ValueError):
            report(marker(1, "1.001", f"B|123|{DECODE}"), marker(1, "1.002", "E"))


if __name__ == "__main__":
    unittest.main()
