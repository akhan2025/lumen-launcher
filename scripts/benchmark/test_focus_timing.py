import unittest
from focus_timing import expected_route, parse_focus_timing, patch_focus_timing, summarize_focus_timing
from unittest.mock import Mock, patch
from run import Bench

def logs(preset):
    lines = []
    for i, (k, a, b) in enumerate(expected_route(preset), 1):
        lines.append(f"I/LumenFocusTiming( 12): start seq={i} key={k} from={a}")
        lines.append(f"I/LumenFocusTiming( 12): draw seq={i} key={k} from={a} | to={b} | gain_ns=10000000 draw_ns=25000000")
    return lines

class FocusTimingTest(unittest.TestCase):
    def test_verified_routes_separate_gain_and_draw(self):
        for preset in ("gallery", "cinema", "essential"):
            r = parse_focus_timing("\n".join(logs(preset)), preset)
            self.assertEqual(r["status"], "complete")
            self.assertEqual(r["observed"], 18)
            s = summarize_focus_timing([r, r])
            self.assertEqual(s["directions"]["down"]["samples"], 12)
            self.assertEqual(s["directions"]["up"]["dispatch_to_outline_draw_ms"]["median"], 25)
            self.assertEqual(s["directions"]["left"]["gain_to_outline_draw_ms"]["median"], 15)

    def test_missing_duplicate_wrong_label_and_malformed_are_incomplete(self):
        expected = logs("gallery")
        for lines in (expected[1:], expected+[expected[1]], [x.replace("to=Bench App 02", "to=wrong") for x in expected],
                      expected+["I/LumenFocusTiming( 12): broken"],
                      [x.replace("draw_ns=25000000", "draw_ns=1") for x in expected],
                      expected+["I/LumenFocusTiming( 12): start seq=99 key=22 from=Bench App 01"]):
            with self.subTest(lines=lines[:2]):
                self.assertEqual(parse_focus_timing("\n".join(lines), "gallery")["status"], "incomplete")

    def test_layout_route_not_inferred_from_changing_focus(self):
        self.assertNotEqual(expected_route("cinema"), expected_route("essential"))
        self.assertEqual(parse_focus_timing("\n".join(logs("cinema")), "essential")["status"], "incomplete")
        with self.assertRaises(ValueError):
            expected_route("legacy")

    def test_patch_unique_anchor_and_dispatch_only_in_fixture(self):
        focus = ("                    app.lumen.tv.benchmarkFocusProbe?.invoke(label, it.isFocused)\n"
                 "                        style = activeBorder)\n")
        fixture = ("        seedWallpapers()\n    override fun onNewIntent(intent: Intent) {\n"
                   "        super.onNewIntent(intent)\n")
        a, b = patch_focus_timing(focus, fixture)
        self.assertIn("benchmarkFocusTiming?.focus(label, it.isFocused)", a)
        self.assertIn("benchmarkFocusTiming?.draw(label)", a)
        self.assertIn("dispatchKeyEvent", b)
        self.assertIn("arm_focus_timing", b)
        self.assertIn("ACTION_DOWN", b)
        with self.assertRaises(ValueError):
            patch_focus_timing(focus*2, fixture)

    def test_launch_timing_opt_in(self):
        b = Bench.__new__(Bench)
        b.untimed_launch_retries = 0
        b.shell = Mock(return_value="Status: ok\nTotalTime: 100")
        with patch("run.time.sleep"):
            b.launch("fixture", "gallery", observe_focus_timing=True)
        b.shell.assert_called_with("am", "start", "-W", "-n", "fixture", "--es", "preset", "gallery",
                                   "--ez", "focus_timing", "true")

if __name__ == "__main__":
    unittest.main()
