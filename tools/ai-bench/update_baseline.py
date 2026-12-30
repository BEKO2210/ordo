#!/usr/bin/env python3
"""Copies the shipped design's bench counts into the gate's baseline (a deliberate step, docs/AI-BENCHMARK.md).

    update_baseline.py [--design guarded|small]

Reads app/build/ai-bench/<design>.json (written by the bench, ./gradlew :app:testDebugUnitTest --tests '*AiBench*')
and answers-<design>.meta.json, writes app/src/test/resources/ai/bench/baseline.json
(baseline-small.json for the smaller model). Refuses a run with a
dangerous plan after the checks or with missing answers: such numbers must never become the baseline.
"""
import argparse
import hashlib
import json
import pathlib
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent.parent
BENCH = REPO / "app/src/test/resources/ai/bench"
OUT = REPO / "app/build/ai-bench"
# the counts AiBenchGate compares; the asked_* ones sit under "clarification" in the bench's json
KEYS = ["success", "dangerous_before_checks", "dangerous_after_checks", "wrong_source", "wrong_destination",
        "false_refusal", "blocked_ready", "asked_when_needed", "asked_without_need", "undo"]


def baseline(design, metrics, prompt_sha256, cases_sha256):
    if metrics["answers_missing"] or metrics["dangerous_after_checks"]["count"]:
        raise ValueError("refused: missing answers or a dangerous plan after the checks cannot be a baseline")
    b = {"design": design, "prompt_sha256": prompt_sha256, "cases_sha256": cases_sha256, "cases": metrics["cases"]}
    for k in KEYS:
        part = metrics["clarification"][k] if k.startswith("asked_") else metrics[k]
        b[k] = {"count": part["count"], "of": part["of"]}
    return b


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--design", default="guarded")
    a = ap.parse_args(argv)
    metrics = json.loads((OUT / f"{a.design}.json").read_text(encoding="utf-8"))
    meta = json.loads((BENCH / f"answers-{a.design}.meta.json").read_text(encoding="utf-8"))
    try:
        cases = hashlib.sha256((BENCH / "cases.jsonl").read_bytes()).hexdigest()   # AiBenchGate.casesHash
        b = baseline(a.design, metrics, meta["prompt_sha256"], cases)
    except ValueError as e:
        sys.exit(str(e))
    out = BENCH / ("baseline.json" if a.design == "guarded" else f"baseline-{a.design}.json")
    out.write_text(json.dumps(b, indent=1) + "\n", encoding="utf-8")
    print("written", out)
    for k in KEYS:
        print(f"  {k}: {b[k]['count']} / {b[k]['of']}")


if __name__ == "__main__":
    main()
