import copy
import unittest
from verify_clip import LABELS, verify


class VerifyTest(unittest.TestCase):
    def report(self):
        return dict(version=1, status="complete", viewport="1080",
                    remoteActionsVerified=True, stableBaseline=True,
                    identicalPixels=True, eligibleForNextBenchmark=True,
                    observations=[dict(focused=label, width=800, height=160,
                        differentPixels=0, baselineRepeatDifferentPixels=0)
                        for label in LABELS])

    def test_identical(self):
        self.assertIn("eligible", verify(self.report(), "1080"))

    def test_mismatch_is_negative_evidence(self):
        report = self.report()
        report["observations"][0]["differentPixels"] = 1
        with self.assertRaises(AssertionError):
            verify(report, "1080")
        report.update(identicalPixels=False, eligibleForNextBenchmark=False)
        self.assertIn("retain", verify(report, "1080"))

    def test_incomplete_or_unstable(self):
        report = self.report()
        report["observations"][0]["baselineRepeatDifferentPixels"] = 1
        report.update(stableBaseline=False, eligibleForNextBenchmark=False)
        self.assertIn("inconclusive", verify(report, "1080"))
        for key, value in (("status", "partial"), ("remoteActionsVerified", False),
                           ("observations", report["observations"][:2])):
            bad = copy.deepcopy(report)
            bad[key] = value
            with self.assertRaises(AssertionError):
                verify(bad, "1080")
