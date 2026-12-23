import unittest
from ambient_soak_report import review


def fixture():
    steps = [{"step": i, "index": i, "direction": "next", "elapsedMs": i * 15000 + 350,
              "requestToReadyMs": 350.0} for i in range(1, 5)]
    checkpoints = [
        {"phase": phase, "step": step, "elapsedMs": t, "totalPssKib": pss,
         "nativePssKib": 10000, "dalvikPssKib": 10000, "javaHeapUsedBytes": 4000000,
         "nativeHeapAllocatedBytes": 10000000, "processCpuMs": cpu}
        for phase, step, t, pss, cpu in [
            ("warmup", 0, 250, 80000, 1000),
            ("playback", 4, 60600, 82000, 3000),
            ("library", 4, 61600, 81000, 3100),
            ("gallery_closed", 4, 62600, 79000, 3200),
        ]]
    return {"version": 1, "status": "complete", "build": "debug-instrumented-emulator",
            "workload": "manual-directional-playback", "durationSeconds": 60,
            "stepIntervalSeconds": 15, "stepsExpected": 4,
            "fixture": {"photos": 49, "distinctEncodedVariants": 6,
                        "sourceWidth": 2560, "sourceHeight": 1440},
            "steps": steps, "checkpoints": checkpoints}


class SoakReviewTest(unittest.TestCase):
    def test_complete(self):
        r = review(fixture())
        self.assertEqual(r["status"], "complete")
        self.assertEqual(r["activePssKib"]["lastMinusWarmup"], 2000)
        self.assertEqual(r["returnPssKib"]["gallery_closed"], 79000)
        self.assertAlmostEqual(r["activeMeanProcessCpuCoreEquivalentPct"], 2000 / 60350 * 100)

    def test_partial_and_missing(self):
        for edit in (lambda x: x.update(status="partial"), lambda x: x["steps"].pop(),
                     lambda x: x["checkpoints"].pop()):
            value = fixture()
            edit(value)
            with self.assertRaises(ValueError):
                review(value)

    def test_wrong_route_and_timing(self):
        for key, value in [("index", 4), ("direction", "previous"),
                           ("elapsedMs", 1), ("requestToReadyMs", float("nan"))]:
            data = fixture()
            data["steps"][0][key] = value
            with self.assertRaises(ValueError):
                review(data)

    def test_cpu_and_checkpoint_integrity(self):
        for key, value in [("totalPssKib", 0), ("processCpuMs", 500), ("elapsedMs", 1)]:
            data = fixture()
            data["checkpoints"][1][key] = value
            with self.assertRaises(ValueError):
                review(data)

    def test_no_false_speed_claim(self):
        result = review(fixture())
        self.assertIn("instrumentation", " ".join(result["limits"]))
        self.assertIn("not actual TV performance", result["interpretation"])


if __name__ == "__main__":
    unittest.main()
