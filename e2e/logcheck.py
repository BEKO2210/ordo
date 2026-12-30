# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Reads a logcat dump (stdin) and prints one finding per line for what debug builds report without crashing:
#   - a StrictMode policy violation whose stack contains Ordo code, and
#   - a LeakCanary heap analysis with application leaks (a count above 0).
# lib.sh's finish() runs it, so a violation or a leak turns the run red. Exception (Belkis, 25.11.2026): a disk read or
# write whose ~duration is below SLOW_MS is printed as "INFO ..." and does not fail the run. StrictMode's ~duration is
# how long the main thread stayed busy after the violation, so a read early in a long onCreate still counts as slow.
import re
import sys

OURS = ("me.zhanghai.android.files", "com.beko2210.ordo")
HEADER = re.compile(r"StrictMode: StrictMode policy violation")
DUMPING = re.compile(r"LeakCanary: .*Dumping the heap")
RESULT = re.compile(r"LeakCanary: .*\d+ APPLICATION LEAKS?")
LEAKS = re.compile(r"LeakCanary: .*?(\d+) APPLICATION LEAKS?")
# Android 7 and 8 name it android.os.StrictMode$StrictModeDiskReadViolation.
DISK = re.compile(r"~duration=(\d+) ms: android\.os\.(?:strictmode\.|StrictMode\$StrictMode)Disk(Read|Write)Violation")
SLOW_MS = 100
# On an emulator only (--emulator, lib.sh): the same for a disk read or write of any length while the process starts,
# before a screen is there: in the app's own provider, and in the first load of the home screen. ~duration then is the
# time of the whole start, which a machine without a GPU makes several times longer than a phone. Everything after that
# (opening a folder, a dialog, a file job) keeps the limit, and every other kind of violation still fails at once.
START = ("android.app.ActivityThread.installContentProviders(", "me.zhanghai.android.files.home.HomeViewModel.<init>(")
# A socket without a TrafficStats tag only lacks a label in Android's per-app network statistics; every connection to
# the user's own servers has it. Nothing is wrong on screen or on disk, so it is shown and does not fail the run.
UNTAGGED = "android.os.strictmode.UntaggedSocketViolation"
# The WebView looks at the screen's configuration with the app's own context, which is no screen, whatever context it was made with
# (S9 Ultra, 30.12.2026; also without any call of ours: Application.onConfigurationChanged, emulator API 33). Not ours to change.
CONTEXT = "android.os.strictmode.IncorrectContextUseViolation"
FRAME = re.compile(r"StrictMode:\s+at (\S+)")


def webviews_own(block):
    """True when the WebView itself is the one that uses a context it should not."""
    callers = [line for line in block if FRAME.search(line) and not FRAME.search(line).group(1).startswith(("android.os.", "android.view."))]
    return CONTEXT in block[0] and bool(callers) and "(chromium-" in callers[0]


def findings(text, emulator=False):
    """Every finding that fails the run."""
    return [f for f in report(text, emulator) if not f.startswith("INFO ")]


def report(text, emulator=False):
    """Findings that fail the run, plus "INFO ..." lines for short disk reads/writes. Each StrictMode line names the
    first Ordo frame, so the farm log says where the violation comes from."""
    found = []
    block = []

    def flush():
        if block and any(o in line for line in block for o in OURS):
            where = [line.split(" StrictMode: ", 1)[-1].strip() for line in block[1:] if any(o in line for o in OURS)]
            what = " ".join(["StrictMode: " + block[0].split("policy violation", 1)[-1].lstrip(";: ").strip()] + where[:1])
            disk = DISK.search(block[0])
            harmless = UNTAGGED in block[0] or webviews_own(block) or disk and (
                int(disk.group(1)) < SLOW_MS or emulator and any(s in line for line in block for s in START))
            found.append("INFO " + what if harmless else what)
        block.clear()

    for line in text.splitlines():
        if HEADER.search(line):
            flush()
            block.append(line)
        elif block and " StrictMode: " in line:
            block.append(line)
        else:
            flush()
            leaks = LEAKS.search(line)
            if leaks and int(leaks.group(1)) > 0:
                found.append("LeakCanary: " + leaks.group(0).split("LeakCanary: ", 1)[-1].strip())
    flush()
    if pending(text):
        found.append("LeakCanary: heap analysis started but never finished")
    return found


def pending(text):
    """True when the last heap dump has no analysis result after it."""
    state = False
    for line in text.splitlines():
        if DUMPING.search(line):
            state = True
        elif RESULT.search(line):
            state = False
    return state


if __name__ == "__main__":
    if "--pending" in sys.argv:
        sys.exit(0 if pending(sys.stdin.read()) else 1)
    for finding in report(sys.stdin.read(), "--emulator" in sys.argv):
        print(finding)
