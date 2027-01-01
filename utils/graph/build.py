#!/usr/bin/env python3
# Copyright (c) 2027 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Turn Graphify's code graph into docs/graph/data.json for the website: one dot per source file.

Graphify matches some names across unrelated files, so a connection only counts if the source confirms it:
an import of the other file, or a name that file declares in the same package."""

import argparse
import json
import re
from collections import Counter
from datetime import date
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "docs/graph/data.json"
JAVA = "app/src/main/java/"
OWN = JAVA + "me/zhanghai/android/files/"
# The first matching folder decides; the order of the areas is the order of the legend.
AREAS = {
    "files": ("filelist", "filejob", "file", "fileproperties", "fileaction", "trash", "navigation"),
    "home": ("home", "launcher", "analysis", "apps"),
    "images": ("viewer/image", "gallery", "editor", "coil"),
    "music": ("viewer/audio", "player"),
    "video": ("viewer/video",),
    "documents": ("viewer",),
    "vault": ("vault", "backup"),
    "ai": ("ai",),
    "servers": ("provider", "storage", "ftpserver", "documents"),
    "base": ("",),
}
# Private declarations are left out: another file cannot use them.
DECLARED = re.compile(r"^(?:(?:@\S+|public|internal|abstract|open|sealed|data|enum|annotation|value|inline|"
                      r"final|static|suspend|operator|infix|const|lateinit|tailrec|expect|actual|external|fun(?= interface))\s+)*"
                      r"(?:class|interface|object|fun|val|var|typealias|enum)\s+(?:<[^>]*>\s*)?"
                      r"(?:[\w<>?*, ]+\.)?`?(\w+)", re.M)
# Strings are matched first, so that a URL in a string does not count as a comment.
COMMENT = re.compile(r'("""[\s\S]*?"""|"(?:\\.|[^"\\\n])*")|//[^\n]*|/\*[\s\S]*?\*/')
PACKAGE = re.compile(r"^package\s+([\w.]+)", re.M)
IMPORT = re.compile(r"^import\s+(?:static\s+)?([\w.]+?)(\.\*)?(?:\s+as\s+\w+)?\s*;?\s*$", re.M)


def area(path):
    if path.startswith(OWN):
        inner = path[len(OWN):]
        for name, folders in AREAS.items():
            if any(not f or inner.startswith(f + "/") for f in folders):
                return name
    return "base"


class Source:
    def __init__(self, text):
        text = COMMENT.sub(lambda match: match[1] or " ", text)
        found = PACKAGE.search(text)
        self.package = found[1] if found else ""
        self.declared = set(DECLARED.findall(text))
        imports = IMPORT.findall(text)
        self.imports = {name for name, star in imports if not star}
        self.stars = {name for name, star in imports if star}
        self.words = set(re.findall(r"\w+", text))

    def uses(self, other):
        if self.package == other.package:
            return bool(self.words & other.declared)
        names = {f"{other.package}.{name}" for name in other.declared}
        return (bool(names & self.imports) or
                any(i.startswith(n + ".") for i in self.imports if i.startswith(other.package + ".") for n in names) or
                (other.package in self.stars and bool(self.words & other.declared)))


def connections(graph, sources):
    """Pairs of files that Graphify connects and the source confirms."""
    origin = {node["id"]: node.get("source_file") for node in graph["nodes"]}
    pairs = set()
    for link in graph.get("links", graph.get("edges", ())):
        a, b = origin.get(link["source"]), origin.get(link["target"])
        if a in sources and b in sources and a != b:
            pairs.add((min(a, b), max(a, b)))
    return sorted((a, b) for a, b in pairs if sources[a].uses(sources[b]) or sources[b].uses(sources[a]))


def arrange(groups, edges, start, rounds=260):
    """Force layout: files repel, connections pull, and every area gathers around its own place on a ring."""
    groups = np.array(groups)
    n, rng = len(groups), np.random.default_rng(7)
    # The shared base, the last area, sits in the middle.
    home = np.zeros((n, 2))
    angle = groups / max(1, groups.max()) * 2 * np.pi
    ring = groups != groups.max()
    home[ring] = np.stack([np.cos(angle), np.sin(angle)], 1)[ring] * .68
    pos = home + rng.normal(0, .12, (n, 2))
    known = np.array([p is not None for p in start])
    if known.any():
        pos[known] = np.array([p for p in start if p is not None])
    a, b = np.array(edges).T
    degree = np.bincount(np.r_[a, b], minlength=n)
    k = .75 / np.sqrt(n)
    # Known files only settle a little, so the picture does not jump from one day to the next.
    for step in np.linspace(.01 if known.mean() > .8 else .06, .0008, rounds):
        delta = pos[:, None] - pos[None]
        square = (delta ** 2).sum(2) + 1e-6
        force = (delta * (k * k / square)[..., None]).sum(1)
        pull = pos[a] - pos[b]
        pull *= (np.linalg.norm(pull, axis=1) / k / np.sqrt(degree[a] * degree[b]))[:, None] * .5
        np.add.at(force, a, -pull)
        np.add.at(force, b, pull)
        force += (home - pos) * .4
        length = np.linalg.norm(force, axis=1, keepdims=True) + 1e-9
        pos += force / length * np.minimum(length, step)
    # A few loose files far outside would shrink everything else: bring them in to the rim.
    radius = np.linalg.norm(pos, axis=1)
    rim = np.quantile(radius, .985)
    return pos * (np.minimum(radius, rim) / radius / rim)[:, None]


def build(graph, root, old=None, today=None):
    paths = {node["source_file"] for node in graph["nodes"] if node.get("source_file", "").startswith(JAVA)}
    sources = {p: Source((root / p).read_text(encoding="utf-8")) for p in sorted(paths) if (root / p).is_file()}
    edges = connections(graph, sources)
    count = Counter(p for pair in edges for p in pair)
    files = sorted(count)
    index = {p: i for i, p in enumerate(files)}
    names = list(AREAS)
    groups = [names.index(area(p)) for p in files]
    edges = [[index[a], index[b]] for a, b in edges]
    short = [p[len(JAVA):] for p in files]
    old = old or {"files": [], "edges": []}
    if [f[0] for f in old["files"]] == short and old["edges"] == edges and [f[1] for f in old["files"]] == groups:
        return None
    places = {f[0]: [f[2] / 1000, f[3] / 1000] for f in old["files"]}
    pos = arrange(groups, edges, [places.get(s) for s in short])
    return {"changed": (today or date.today()).isoformat(), "areas": names, "total": len(sources),
            "files": [[s, g, round(x * 1000), round(y * 1000)] for s, g, (x, y) in zip(short, groups, pos.tolist())],
            "edges": edges}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("graph", type=Path, help="graph.json written by `graphify update`")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--out", type=Path, default=DATA)
    args = parser.parse_args()
    old = json.loads(args.out.read_text(encoding="utf-8")) if args.out.is_file() else None
    data = build(json.loads(args.graph.read_text(encoding="utf-8")), args.root, old)
    if data is None:
        print("Graph is current")
        return
    # A broken scan must not replace a good graph.
    shrunk = old and any(len(data[key]) < .7 * len(old[key]) for key in ("files", "edges"))
    if len(data["files"]) < 500 or shrunk:
        raise SystemExit(f"Only {len(data['files'])} files and {len(data['edges'])} connections: keeping the old graph. "
                         "If the code really shrank that much, delete the old file first.")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(data, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"{len(data['files'])} files, {len(data['edges'])} connections")


if __name__ == "__main__":
    main()
