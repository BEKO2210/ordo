#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""The checkable quality report of a release (#449): docs/quality/<version>.md.

A green aggregate check does not prove what ran for a release. This writes down, for the commit of the tag
v<version>: the CI workflows and their jobs with what each concluded (ran, skipped, failed), how many unit tests
actually ran, the upload to Google Play with its install check, and a section kept by hand: which devices and
Android versions the release was looked at on, what was done there and what was not.

Usage:
  quality-report.py <version>            write or refresh docs/quality/<version>.md (needs gh, logged in)
  quality-report.py --count-tests <dir>  print "Unit tests: N ran, F failed, S skipped" from Gradle's result files
  quality-report.py --self-test
"""
import glob
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

REPO = "BEKO2210/ordo"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
HAND = "<!-- HAND: devices and checks, kept when the report is regenerated -->"
TESTS_LINE = re.compile(r"Unit tests: (\d+) ran, (\d+) failed, (\d+) skipped")


def count_tests(directory):
    ran = failed = skipped = 0
    for path in glob.glob(os.path.join(directory, "**", "TEST-*.xml"), recursive=True):
        suite = ET.parse(path).getroot()
        ran += int(suite.get("tests", 0))
        failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
        skipped += int(suite.get("skipped", 0))
    return f"Unit tests: {ran - skipped} ran, {failed} failed, {skipped} skipped"


def gh(*args):
    return subprocess.run(["gh", *args], capture_output=True, text=True, check=True).stdout


def runs_of(sha):
    """The latest run of each workflow for the commit, with its jobs."""
    data = json.loads(gh("api", f"repos/{REPO}/actions/runs?head_sha={sha}&per_page=100"))
    latest = {}
    for run in data["workflow_runs"]:
        if run["name"] not in latest or run["run_attempt"] >= latest[run["name"]]["run_attempt"]:
            latest[run["name"]] = run
    out = []
    for name in sorted(latest):
        run = latest[name]
        jobs = json.loads(gh("api", f"repos/{REPO}/actions/runs/{run['id']}/jobs?per_page=100"))["jobs"]
        out.append((name, run, [(j["name"], j["conclusion"] or j["status"]) for j in jobs]))
    return out


def tests_line(run_id):
    log = subprocess.run(["gh", "run", "view", str(run_id), "-R", REPO, "--log"], capture_output=True, text=True).stdout
    found = TESTS_LINE.search(log)
    return found.group(0) if found else None


def generated(version, sha, date, runs):
    lines = [f"# Ordo {version}: quality report", "",
             f"Commit [`{sha[:9]}`](https://github.com/{REPO}/commit/{sha}) of {date}, tag `v{version}`. "
             "Written by `utils/quality-report.py`; the section on devices is kept by hand.", "",
             "## What the CI ran for this commit", "",
             "| Workflow | Result | Jobs |", "|---|---|---|"]
    counted = build = None
    for name, run, jobs in runs:
        shown = ", ".join(f"{job}: {result}" for job, result in jobs) or "none"
        lines.append(f"| [{name}]({run['html_url']}) | {run['conclusion'] or run['status']} | {shown} |")
        if name == "Android CI":
            counted = tests_line(run["id"])
        if name == "Play closed testing":
            # The upload numbers its bundle by its run, see docs/PLAY-AUTO-UPLOAD.md.
            build = 100000 + run["run_number"]
    lines += ["", "A job that reads `skipped` did not run: the change did not need it, or its condition was not met."]
    if build:
        lines += ["", f"Google Play build of this commit: {build}. The job `install` downloaded the package Play generated "
                      "from it and installed it on an emulator."]
    lines += ["",
              "## Unit tests", "",
              counted or "The log of this commit's CI run holds no count: it ran before the count was printed, or the "
                         "log has expired.", ""]
    return "\n".join(lines)


def write(version):
    sha = gh("api", f"repos/{REPO}/commits/v{version}", "--jq", ".sha").strip()
    date = gh("api", f"repos/{REPO}/commits/{sha}", "--jq", ".commit.committer.date").strip()[:10]
    path = os.path.join(ROOT, "docs", "quality", f"{version}.md")
    hand = ("## Devices and what was done on them\n\n"
            "_Not filled in yet: which devices and Android versions, which scripts or steps, the result, and what was "
            "not checked._\n")
    if os.path.exists(path):
        old = open(path).read()
        if HAND in old:
            hand = old.split(HAND, 1)[1].lstrip("\n")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "w").write(generated(version, sha, date, runs_of(sha)) + "\n" + HAND + "\n\n" + hand)
    print(path)


def self_test():
    import tempfile
    with tempfile.TemporaryDirectory() as d:
        os.makedirs(os.path.join(d, "testDebugUnitTest"))
        for name, attrs in (("A", 'tests="3" failures="1" errors="0" skipped="1"'), ("B", 'tests="2" failures="0" errors="1" skipped="0"')):
            open(os.path.join(d, "testDebugUnitTest", f"TEST-{name}.xml"), "w").write(f"<testsuite {attrs}/>")
        line = count_tests(d)
    assert line == "Unit tests: 5 ran, 2 failed, 1 skipped", line
    assert TESTS_LINE.search("x " + line + " y").group(1) == "5"
    print("ok")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3 and sys.argv[1] == "--count-tests":
        print(count_tests(sys.argv[2]))
    elif len(sys.argv) == 2:
        write(sys.argv[1])
    else:
        sys.exit(__doc__)
