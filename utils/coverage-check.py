#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""Lower bounds for the JVM line and branch coverage: the whole app, and the packages where a silent bug costs users data.

    ./gradlew :app:koverXmlReportDebug && python3 utils/coverage-check.py

Each package bound is the measured value (docs/TEST-ABDECKUNG.md) minus two percentage points, rounded down; the bounds
of the whole app are the measured value minus one. A package counts with its subpackages. Bounds only go up. Exit 1 when
a value falls below its bound or a package is missing from the report. Below the values: the files with the most lines
no test reaches, the next work. What Kover does not see at all is listed in docs/TEST-ABDECKUNG.md.
"""
import sys
import xml.etree.ElementTree as ET

ROOT = "me/zhanghai/android/files/"
# package (with subpackages) -> minimum line coverage in percent; measured 03.12.2026 on main after 1.0.1,
# trash, vault and backup on 09.12.2026 with the Robolectric screen tests, filejob with the Robolectric job runs,
# provider/common and provider/archive with the JVM provider tests; filejob and provider/archive raised 11.12.2026,
# viewer 17.12.2026 with the Robolectric player and library screen tests (raised the same day with the image, text,
# tag editor, extract and connected music session tests, and a third time with the subtitle, signal path, seeking,
# session, sheet and file tests), launcher 17.12.2026 with the Robolectric
# icon switch tests, player 17.12.2026 with the Robolectric playback service, cast and sound tests, ai 17.12.2026 with
# the Robolectric command sheet, download and debug entry tests; ai, player, trash, provider/common and filejob raised
# 22.12.2026 to what CI measured then; viewer raised 24.12.2026 (80.11 % in CI with the launcher, cast, seek,
# extract and upscaler sentence tests); ai and vault raised 27.12.2026 (CI run 52116386605)
BOUNDS = {
    "ai": 89, "player": 83, "launcher": 97, "trash": 92, "viewer": 78, "vault": 91, "documents": 91,
    "backup": 89, "provider/common": 84, "provider/archive": 91, "filejob": 82,
}


# The same for branches: an if whose other side no test takes is a covered line. Measured
# 27.12.2026 (CI run 52116386605): the whole app 67.60 % of the lines and 55.16 % of the branches.
BRANCH_BOUNDS = {
    "ai": 78, "player": 63, "launcher": 96, "trash": 83, "viewer": 56, "vault": 79, "documents": 80,
    "backup": 73, "provider/common": 76, "provider/archive": 88, "filejob": 66,
}
TOTAL_BOUNDS = {"LINE": 66, "BRANCH": 54}
UNCOVERED_FILES = 20


def percent(counters):
    covered, missed = map(sum, zip(*counters)) if counters else (0, 0)
    return 100 * covered / (covered + missed) if covered + missed else None


def counters(element, kind):
    return [(int(c.get("covered")), int(c.get("missed"))) for c in element.findall("counter") if c.get("type") == kind]


def measure(packages, key, kind):
    """The coverage of a package with its subpackages, None when it is not in the report."""
    inside = [p for p in packages if (p.get("name") + "/").startswith(ROOT + key + "/")]
    return percent([c for p in inside for c in counters(p, kind)])


def uncovered(packages):
    """(missed lines, lines, file) of every source file, the most missed first."""
    files = [
        (missed, covered + missed, (p.get("name") + "/" + f.get("name")).removeprefix(ROOT))
        for p in packages for f in p.findall("sourcefile") for covered, missed in counters(f, "LINE")
    ]
    return sorted(files, key=lambda file: (-file[0], file[2]))


def main():
    report = sys.argv[1] if len(sys.argv) > 1 else "app/build/reports/kover/debug/report.xml"
    packages = ET.parse(report).getroot().findall("package")
    checks = [("whole app", kind, percent([c for p in packages for c in counters(p, kind)]), bound)
              for kind, bound in TOTAL_BOUNDS.items()]
    for kind, bounds in (("LINE", BOUNDS), ("BRANCH", BRANCH_BOUNDS)):
        checks += [(key, kind, measure(packages, key, kind), bound) for key, bound in sorted(bounds.items())]
    failed = False
    for name, kind, value, bound in checks:
        below = value is None or value < bound
        failed |= below
        print(f"{name:20} {kind.lower():6} {'missing' if value is None else f'{value:6.2f} %'}   "
              f"{'BELOW the bound of' if below else 'bound'} {bound} %")
    files = uncovered(packages)
    print(f"\nThe {UNCOVERED_FILES} files with the most lines no test reaches "
          f"({sum(file[0] for file in files)} in {len(files)} files):")
    for missed, lines, name in files[:UNCOVERED_FILES]:
        print(f"{missed:6} of {lines:5}   {name}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
