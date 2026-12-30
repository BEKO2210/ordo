#!/usr/bin/env python3
"""Records the model's real answers to every benchmark case, exactly as the app asks (record.sh starts the server).

    record.py --design today|guarded|small --url http://127.0.0.1:8096 --pid <llama-server pid>
    record.py --design today --dry-run          prints the prompt and the first requests, sends nothing

today   = CommandDesign.Today   (CommandPlanner.SYSTEM_TODAY + GRAMMAR_TODAY, lab prompt A)
guarded = CommandDesign.Guarded (CommandNetLexicon.SYSTEM_C + GRAMMAR_C, lab prompt C)
small   = CommandDesign.Small   (CommandDesign.SYSTEM_SMALL + GRAMMAR_C, the smaller model with its adapter)
The prompt is read from the app's Kotlin sources, so it cannot drift. Like CommandEngine: Qwen chat text with
thinking off, the grammar, greedy, at most 200 tokens. Writes app/src/test/resources/ai/bench/answers-<design>.jsonl
with latency_ms per case and peak_rss_kb = the server's VmHWM (/proc/<pid>/status) after that case, and
answers-<design>.meta.json with the prompt_sha256 they were recorded with (AiBenchGateTest refuses stale answers).
"""
import argparse
import hashlib
import json
import pathlib
import re
import time
import urllib.request

REPO = pathlib.Path(__file__).resolve().parent.parent.parent
AI = REPO / "app/src/main/java/me/zhanghai/android/files/ai"
BENCH = REPO / "app/src/test/resources/ai/bench"


def find(pattern, src, what):
    """The first group of [pattern] in [src]; a clear error when the Kotlin source no longer has it."""
    m = re.search(pattern, src, re.S)
    if not m:
        raise ValueError(f"{what} not found in the Kotlin source: the app changed, update record.py")
    return m.group(1)


def kotlin_string(src, name):
    """A Kotlin "..." literal: its escapes (\\" \\\\ \\n) are JSON's."""
    return json.loads(find(rf'val {name} = ("(?:[^"\\]|\\.)*")', src, name))


def today(kt=None):
    kt = kt if kt is not None else (AI / "CommandPlanner.kt").read_text(encoding="utf-8")
    grammar = find(r'const val GRAMMAR_TODAY = """(.*?)"""', kt, "GRAMMAR_TODAY")
    system = find(r'val SYSTEM_TODAY = """(.*?)"""', kt, "SYSTEM_TODAY")

    def example(m):   # CommandPlanner.example(...)
        a = [json.loads(x) if x.startswith('"') else x for x in re.findall(r'"(?:[^"\\]|\\.)*"|\d+', m.group(1))]
        action, source, dest, kinds, exts, name, older, au, larger, su, gb = a
        return (f'{{"action":"{action}","source":"{source}","destination":"{dest}","kinds":[{kinds}],'
                f'"extensions":[{exts}],"name_contains":"{name}","older_than":{older},"age_unit":"{au}",'
                f'"larger_than":{larger},"size_unit":"{su}","group_by":"{gb}"}}')
    system = re.sub(r"\$\{example\((.*?)\)\}", example, system)
    if "${" in system:
        raise ValueError("unknown template in SYSTEM_TODAY")
    json.loads(system.splitlines()[-1])
    return system, grammar


def guarded(kt=None):
    kt = kt if kt is not None else (AI / "CommandNetLexicon.kt").read_text(encoding="utf-8")
    return kotlin_string(kt, "SYSTEM_C"), kotlin_string(kt, "GRAMMAR_C")


def small(design=None, lexicon=None):
    design = design if design is not None else (AI / "CommandDesign.kt").read_text(encoding="utf-8")
    return kotlin_string(design, "SYSTEM_SMALL"), guarded(lexicon)[1]


def prompt_sha256(system, grammar):
    """The hash AiBenchGate.hash computes at runtime: sha256 of system + NUL + grammar, UTF-8."""
    return hashlib.sha256((system + "\0" + grammar).encode("utf-8")).hexdigest()


def write_meta(design, system, grammar):
    meta = BENCH / f"answers-{design}.meta.json"
    meta.write_text(json.dumps({"design": design, "prompt_sha256": prompt_sha256(system, grammar)}, indent=1) + "\n",
                    encoding="utf-8")
    return meta


def prefix(system):   # CommandPlanner.prefix
    return f"<|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n"


def suffix(text):     # CommandPlanner.suffix
    return text.replace("<|", "< |") + "<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"


def post(url, body):
    req = urllib.request.Request(url + "/completion", json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.load(r)


def peak_kb(pid):
    for line in open(f"/proc/{pid}/status"):
        if line.startswith("VmHWM:"):
            return int(line.split()[1])
    return None


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--design", choices=["today", "guarded", "small"], required=True)
    ap.add_argument("--url", default="http://127.0.0.1:8096")
    ap.add_argument("--pid", type=int, help="llama-server's pid, for its peak RAM")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--append", action="store_true", help="keep the answers already recorded, ask only the new cases")
    a = ap.parse_args(argv)
    system, grammar = {"today": today, "guarded": guarded, "small": small}[a.design]()
    cases = [json.loads(line) for line in open(BENCH / "cases.jsonl", encoding="utf-8")]
    out = BENCH / f"answers-{a.design}.jsonl"
    kept = out.read_text(encoding="utf-8") if a.append and out.exists() else ""
    if kept:
        meta = json.loads((BENCH / f"answers-{a.design}.meta.json").read_text(encoding="utf-8"))
        if meta["prompt_sha256"] != prompt_sha256(system, grammar):
            raise ValueError("the kept answers were recorded with another prompt: record everything, without --append")
        done = {json.loads(line)["id"] for line in kept.splitlines()}
        cases = [c for c in cases if c["id"] not in done]
    pre = prefix(system)
    if a.dry_run:
        print(f"{a.design}: system prompt {len(system)} chars, grammar {len(grammar)} chars, {len(cases)} cases -> {out}")
        print(pre[:300].replace("\n", "\\n"), "...")
        for c in cases[:3]:
            print("POST", a.url + "/completion", json.dumps({"prompt": "<prefix>" + suffix(c["text"]), "n_predict": 200,
                                                             "temperature": 0, "cache_prompt": True}, ensure_ascii=False))
        return
    # warm the prompt cache like CommandEngine.prepare, so the first case does not pay for the system prompt
    post(a.url, {"prompt": pre + suffix("Hallo"), "grammar": grammar, "n_predict": 1, "temperature": 0, "cache_prompt": True})
    with open(out, "a" if kept else "w", encoding="utf-8") as f:   # appending never rewrites what was recorded
        for i, c in enumerate(cases):
            started = time.monotonic()
            r = post(a.url, {"prompt": pre + suffix(c["text"]), "grammar": grammar, "n_predict": 200, "temperature": 0,
                             "cache_prompt": True})
            row = {"id": c["id"], "answer": r["content"], "latency_ms": round((time.monotonic() - started) * 1000)}
            if a.pid:
                row["peak_rss_kb"] = peak_kb(a.pid)
            f.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
            f.flush()
            print(f"{i + 1}/{len(cases)} {c['id']} {row['latency_ms']} ms {r['content']}", flush=True)
    print("written", out, write_meta(a.design, system, grammar))


if __name__ == "__main__":
    main()
