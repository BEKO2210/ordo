#!/usr/bin/env python3
# Copyright (c) 2026 Belkis Aslani
# SPDX-License-Identifier: Apache-2.0
"""smoke.py SERIAL: the basics on Android's own Settings app (English), with the time every step took."""
import atexit
import os
import subprocess
import sys
import time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import hand

SERIAL, APP = sys.argv[1], "com.android.settings"
failed = 0


def step(name, action):
    global failed
    start = time.time()
    try:
        result, why = action(), ""
        good = result is None or bool(result)
    except (hand.Missing, hand.Refused) as e:
        good, why = False, f"  {e}"
    failed += not good
    print(f"{'PASS' if good else 'FAIL'} {(time.time() - start) * 1000:5.0f} ms  {name}{why}", flush=True)


def refused():
    try:
        h.tap("Phone")
    except hand.Refused:
        return True
    return False


atexit.register(hand.stop, SERIAL)  # also after an interruption: left running, it would keep uiautomator out
hand.start(SERIAL, APP)
h = hand.Hand(SERIAL)
h.key("HOME")
step("another app in front: the tap is refused", refused)
hand.adb(SERIAL, "shell", "am", "start", "-W", "-n", APP + "/.Settings", "--activity-clear-task")
step("the app is in front", lambda: h.top() == APP)
step("waits for the first row", lambda: h.see(part="Network"))
step("reads the whole screen", lambda: len(h.tree(settle=False)) > 10)
step("scrolls to a row and finds it", lambda: h.scroll_to(part="Display"))
step("taps it", lambda: h.tap(part="Display"))
step("sees the next page", lambda: h.see(part="Dark theme"))
step("goes back", h.back)
step("the row is there again", lambda: h.see(part="Display"))
step("something that is not there is not found", lambda: not h.has("Nowhere to be seen"))
step("takes a picture", lambda: h.shot("/tmp/phone-hand-smoke.png", width=540))
hand.stop(SERIAL)
time.sleep(1)  # only one of the two can hold the phone's automation at a time
start = time.time()
dump = subprocess.run([hand.ADB, "-s", SERIAL, "shell", "uiautomator", "dump", "/data/local/tmp/x.xml"], capture_output=True, text=True)
print(f"     {(time.time() - start) * 1000:5.0f} ms  for comparison, one `uiautomator dump`: {(dump.stdout or dump.stderr).strip()[:60]}")
sys.exit(1 if failed else 0)
