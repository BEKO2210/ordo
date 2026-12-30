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
            motion.check_trace("gallery", trace)

    def test_one_swipe_passes_the_photo_and_stops_playback(self):
        def frame(t, y, top, playing):
            return [t, y, 0, 0, [[0, 0, 300, 400, 1]], [top, top+400, 0, playing, 0]]

        frames = [frame(0, 0, 100, True), frame(50, 400, -300, True),
                  frame(100, 800, -700, False)]
        trace = dict(names=["frame"], frames=frames)
        motion.summary(trace)
        motion.check_trace("pass", trace)
        frames[-1][-1][3] = True
        with self.assertRaisesRegex(AssertionError, "still running"):
            motion.check_trace("pass", trace)
        frames[1] = frame(50, 400, 100, True)
        with self.assertRaisesRegex(AssertionError, "stuck"):
            motion.check_trace("pass", trace)
