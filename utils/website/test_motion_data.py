# SPDX-License-Identifier: GPL-3.0-or-later
"""The 50 ms grid must not hide a one-frame jump or count document travel."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import motion


class MotionTest(unittest.TestCase):
    def test_irregular_frames_and_a_stationary_origin(self):
        def frame(t, width):
            return [t, t * 7, 100 - t * 7, 300 - t * 7,
                    [[10, 0, 10 + width, 40, 1], [t * 10, 0, t * 10 + 5, 5, 0]]]

        trace = dict(names=["photo", "invisible"],
                     frames=[frame(0, 30), frame(40, 30), frame(60, 50), frame(100, 50)])
        report = motion.summary(trace)
        self.assertEqual([0, 50, 100], [row[0] for row in trace["samples"]])
        self.assertEqual(350, trace["samples"][1][1])
        self.assertEqual("photo", report["part"])
        self.assertEqual(10, report["delta50"])
        self.assertEqual(20, report["deltaFrame"])
        self.assertEqual(200, report["speed"])
        self.assertEqual(1000, report["frameSpeed"])
        with self.assertRaisesRegex(AssertionError, "exceeds 900"):
            motion.check_trace(390, "gallery", trace)

    def test_face_must_be_lit_before_exit_and_the_third_flick_must_pass(self):
        def frame(t, width, top, light):
            return [t, 0, 0, 0, [[0, 0, width, width, 1]],
                    [top, top+width, round(light*1.6, 1), top+.30*width, light]]

        frames = [frame(0, 200, 600, 0), frame(50, 201, 500, 0),
                  frame(1250, 300, 30, .02), frame(2550, 300, 30, .72),
                  frame(2600, 300, -80, .75), frame(2620, 300, -110, .76),
                  frame(3850, 300, -350, 1), frame(4900, 300, -1500, 1)]
        trace = dict(names=["frame"], frames=frames)
        motion.summary(trace)
        motion.check_trace(390, "pass", trace)
        frames[3] = frame(2550, 300, 30, .599)
        with self.assertRaisesRegex(AssertionError, "after two flicks"):
            motion.check_trace(390, "pass", trace)
        frames[4] = frame(2600, 300, -80, .599)
        with self.assertRaisesRegex(AssertionError, "Face still dark"):
            motion.check_trace(390, "pass", trace)
        frames[3] = frame(2550, 300, 30, .72)
        frames[4] = frame(2600, 300, -80, .75)
        frames[6] = frame(3850, 300, -290, 1)
        with self.assertRaisesRegex(AssertionError, "Third flick"):
            motion.check_trace(390, "pass", trace)
        frames[1][0] = 100
        with self.assertRaisesRegex(AssertionError, "Late first movement"):
            motion.check_trace(390, "pass", trace)
