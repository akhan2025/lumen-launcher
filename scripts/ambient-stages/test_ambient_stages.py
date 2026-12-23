import unittest
from ambient_stages import parse_trace, patch_sources, patch_archive
from pathlib import Path
import tempfile

def trace():
    rows = []
    for rep in range(6):
        for idx, phase in enumerate(("library_open", "return_library")):
            start = (rep * 2 + idx + 1) * 10_000_000
            end = start + 8_000_000
            rows.append(f"I/LumenAmbientStages(   42): rep={rep} phase={phase} start_ns={start} focus_ns={start+100_000} end_ns={end}")
            for j, stage in enumerate(("legacy_headers", "catalog_manifest", "catalog_headers")):
                rows.append(f"I/LumenAmbientStages(   42): stage={stage} start_ns={start+j*100_000} end_ns={start+(j+1)*100_000}")
            for j in range(5):
                t = start + 1_000_000 + j * 1_000_000
                for k, stage in enumerate(("original_verify", "original_header", "preview_verify", "preview_decode")):
                    rows.append(f"I/LumenAmbientStages(   42): stage={stage} start_ns={t+k*100_000} end_ns={t+(k+1)*100_000}")
    return rows

class TraceTests(unittest.TestCase):
    def test_complete_and_warmup(self):
        report = parse_trace("\n".join(trace()))
        self.assertEqual(len(report["warmup"]), 2)
        self.assertEqual(len(report["samples"]), 10)
        self.assertEqual(report["summary"]["library_open"]["readiness_ms"]["median"], 8)
        self.assertEqual(report["samples"][0]["stages"]["preview_decode"]["count"], 5)

    def test_missing_phase_fails(self):
        with self.assertRaises(ValueError):
            parse_trace("\n".join(trace()[1:]))

    def test_missing_preview_fails(self):
        rows = trace()
        del rows[next(i for i, line in enumerate(rows) if "stage=preview_decode" in line)]
        with self.assertRaises(ValueError):
            parse_trace("\n".join(rows))

    def test_unknown_or_bad_event_fails(self):
        for bad in ("stage=bogus start_ns=3 end_ns=4", "stage=preview_decode start_ns=4 end_ns=3", "rep=0 garbage"):
            with self.assertRaises(ValueError):
                parse_trace("\n".join(trace() + ["I/LumenAmbientStages( 42): "+bad]))

    def test_overlapping_stage_is_separate_not_subtracted(self):
        rows = trace()
        rows.append("I/LumenAmbientStages( 42): stage=catalog_headers start_ns=17500000 end_ns=18500000")
        result = parse_trace("\n".join(rows))
        stage = result["warmup"][0]["stages"]["catalog_headers"]
        self.assertEqual(stage["count"], 2)
        self.assertEqual(stage["crosses_ready"], 1)

    def test_patch_rejects_changed_anchor(self):
        with self.assertRaises(ValueError):
            patch_sources("not the catalog source", "", "")

    def test_patch_refuses_checkout(self):
        with tempfile.TemporaryDirectory() as root:
            (Path(root) / ".git").mkdir()
            with self.assertRaisesRegex(ValueError, "checkout"):
                patch_archive(Path(root))

    def test_multiple_processes_rejected(self):
        with self.assertRaises(ValueError):
            parse_trace("\n".join(trace() + ["I/LumenAmbientStages( 69): stage=preview_decode start_ns=4 end_ns=5"]))

if __name__ == "__main__":
    unittest.main()
