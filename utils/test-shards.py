#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""Splits the unit tests over the parallel CI jobs and proves that together they ran every test exactly once.

  test-shards.py plan <results> <n> <plan>   from the result files of a Gradle --test-dry-run (every test Gradle finds
                                             in the compiled classes, none executed): <plan>/<1..n>.txt, the classes
                                             of each part, and <plan>/all.json, every test
  test-shards.py check <plan> <results>      the results of all parts against all.json: exit 1 when a test is
                                             missing, ran twice or was not planned
  test-shards.py --self-test
"""
import collections
import contextlib
import glob
import json
import os
import sys
import xml.etree.ElementTree as ET


def tests(directory):
    """How often each (class, test) is in Gradle's result files."""
    return collections.Counter(
        (case.get("classname"), case.get("name"))
        for path in glob.glob(os.path.join(directory, "**", "TEST-*.xml"), recursive=True)
        for case in ET.parse(path).getroot().iter("testcase"))


def split(sizes, n):
    """The largest class first, each to the part with the least so far."""
    parts = [[] for _ in range(n)]
    load = [0] * n
    for name in sorted(sizes, key=lambda c: (-sizes[c], c)):
        i = load.index(min(load))
        parts[i].append(name)
        load[i] += sizes[name]
    return parts


def plan(results, n, out):
    found = tests(results)
    if not found:
        sys.exit(f"no tests in {results}")
    sizes = collections.Counter()
    for (name, _), count in found.items():
        sizes[name] += count
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "all.json"), "w") as f:
        json.dump(sorted([*test, count] for test, count in found.items()), f)
    for i, part in enumerate(split(sizes, n), 1):
        with open(os.path.join(out, f"{i}.txt"), "w") as f:
            f.writelines(name + "\n" for name in part)
        print(f"part {i}: {len(part)} classes, {sum(sizes[c] for c in part)} tests")


def check(directory, results):
    with open(os.path.join(directory, "all.json")) as f:
        planned = collections.Counter({(name, test): count for name, test, count in json.load(f)})
    ran = tests(results)
    missing, extra = planned - ran, ran - planned
    for title, difference in (("did not run", missing), ("ran twice or was not planned", extra)):
        for (name, test), count in sorted(difference.items())[:50]:
            print(f"::error::{name} > {test} {title}")
    print(f"{planned.total()} tests planned, {ran.total()} ran, {missing.total()} missing, {extra.total()} too many")
    return 1 if missing or extra or not planned else 0


def self_test():
    import tempfile

    def write(folder, name, cases):
        os.makedirs(folder, exist_ok=True)
        body = "".join(f'<testcase classname="{name}" name="{case}"/>' for case in cases)
        with open(os.path.join(folder, f"TEST-{name}.xml"), "w") as f:
            f.write(f"<testsuite>{body}</testsuite>")

    classes = {f"a.C{i}": [f"t{k}" for k in range(i)] for i in range(1, 8)}
    with tempfile.TemporaryDirectory() as d:
        dry, out, ran = (os.path.join(d, x) for x in ("dry", "plan", "ran"))
        for name, cases in classes.items():
            write(dry, name, cases)
        plan(dry, 3, out)
        parts = [open(os.path.join(out, f"{i}.txt")).read().split() for i in (1, 2, 3)]
        assert sorted(sum(parts, [])) == sorted(classes), parts
        assert all(sum(len(classes[c]) for c in part) in (9, 10) for part in parts), parts
        for i, part in enumerate(parts):
            for name in part:
                write(os.path.join(ran, str(i)), name, classes[name])
        assert check(out, ran) == 0
        write(os.path.join(ran, "1"), "a.C7", classes["a.C7"])
        write(os.path.join(ran, "2"), "a.C7", classes["a.C7"])
        assert check(out, ran) == 1, "a class that ran twice passed"
        for path in glob.glob(os.path.join(ran, "*", "TEST-a.C7.xml")):
            os.remove(path)
        assert check(out, ran) == 1, "a class that never ran passed"
        write(os.path.join(ran, "0"), "a.C7", classes["a.C7"][:-1])
        assert check(out, ran) == 1, "a test that never ran passed"
        write(os.path.join(ran, "0"), "a.C7", classes["a.C7"])
        assert check(out, ran) == 0
        write(os.path.join(ran, "0"), "a.New", ["t"])
        assert check(out, ran) == 1, "an unplanned class passed"


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        with contextlib.redirect_stdout(None):  # its "::error::" lines would show up as errors of the CI run
            self_test()
        print("ok")
    elif len(sys.argv) == 5 and sys.argv[1] == "plan":
        plan(sys.argv[2], int(sys.argv[3]), sys.argv[4])
    elif len(sys.argv) == 4 and sys.argv[1] == "check":
        sys.exit(check(sys.argv[2], sys.argv[3]))
    else:
        sys.exit(__doc__)
