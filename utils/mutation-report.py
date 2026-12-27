#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""Prints what ./gradlew :app:mutationTest found: the score of each source file, and every change no test noticed.

    python3 utils/mutation-report.py [app/build/reports/mutation/mutations.xml]

The score counts every change PIT made, also those in lines no test runs and those that cannot be told from outside (a
missing printStackTrace(), a stream that is not closed): 100 % is not the goal, a surviving change that would cost a user
a file is work. Left out are only the null checks the Kotlin compiler adds to calls of Java code, which are not in the source.
"""
import collections
import pathlib
import sys
import xml.etree.ElementTree as ET

SOURCES = "app/src/main/java/"
COMPILER_CHECK = "removed call to kotlin/jvm/internal/Intrinsics::checkNotNull"


def main(report):
    files = collections.defaultdict(list)
    for m in ET.parse(report).getroot().findall("mutation"):
        if m.findtext("description").startswith(COMPILER_CHECK):
            continue
        package = m.findtext("mutatedClass").rpartition(".")[0].replace(".", "/")
        files[f"{package}/{m.findtext('sourceFile')}"].append(m)
    for file, mutations in sorted(files.items()):
        found = sum(m.get("detected") == "true" for m in mutations)
        print(f"\n{file.rpartition('/')[2]}: {found} of {len(mutations)} changes noticed, {100 * found / len(mutations):.0f} %")
        # Without a file of ours: a function of Kotlin's own that was inlined.
        path = pathlib.Path(SOURCES + file)
        lines = path.read_text(encoding="utf-8").split("\n") if path.exists() else []
        for m in sorted(mutations, key=lambda m: int(m.findtext("lineNumber"))):
            if m.get("detected") != "true":
                nr = int(m.findtext("lineNumber"))
                code = lines[nr - 1].strip() if nr <= len(lines) else "(inlined)"
                what = m.findtext("description").replace("me/zhanghai/android/files/", "")
                print(f"  {'no test' if m.get('status') == 'NO_COVERAGE' else 'survived':8} {nr:5} {what}\n{'':17}{code}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "app/build/reports/mutation/mutations.xml")
