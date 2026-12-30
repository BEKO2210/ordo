#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Manual, DEBUG ONLY. Run on a dedicated, unlocked test device. No discovery, no connection setup.
set -eu
exec python3 -I - "$@" <<'PY'
import os, re, shutil, subprocess, sys, time, zlib
from collections import namedtuple

def fixture(stage):
    # A single A4 page. Pad a legal content stream with spaces, never build the expanded stream in memory.
    if stage not in (0, 64, 256):
        raise ValueError(stage)
    ink = b"0 g 180 300 235 242 re f\n"
    if stage:
        block = b" " * (1 << 20)
        compressor = zlib.compressobj()
        data = compressor.compress(ink) + compressor.compress(block[len(ink):])
        for _ in range(stage - 1):
            data += compressor.compress(block)
        data += compressor.flush()
    else:
        data = zlib.compress(ink)
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << >> /Contents 4 0 R >>",
        b"<< /Length %d /Filter /FlateDecode >>\nstream\n" % len(data) + data + b"\nendstream",
    ]
    pdf = b"%PDF-1.4\n"
    offsets = b"0000000000 65535 f \n"
    for i, body in enumerate(objects, 1):
        offsets += b"%010d 00000 n \n" % len(pdf)
        pdf += b"%d 0 obj\n" % i + body + b"\nendobj\n"
    return pdf + b"xref\n0 5\n" + offsets + b"trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % len(pdf)

if len(sys.argv) not in (2, 3) or sys.argv[2:] not in ([], ["--256"]) or not re.fullmatch(r"[a-zA-Z0-9._:-]+", sys.argv[1]):
    sys.exit("usage: e2e/pdf-guard.sh SERIAL [--256]")
pkg = os.getenv("PKG", "com.beko2210.ordo")
adb = os.getenv("ADB") or shutil.which("adb") or os.path.expanduser("~/Android/Sdk/platform-tools/adb")
run = time.time_ns() // 1000000

def device(*args, data=b""):
    return subprocess.run([adb, "-s", sys.argv[1], *args], input=data, timeout=12,
                          check=True, stdout=subprocess.PIPE).stdout.decode(errors="replace").strip()

def shell(command):
    return device("shell", command)

def check(test, why):
    if not test:
        sys.exit("STOP " + why)

# Growth from each cold service's own baseline, in KiB. See PdfLimits.kt.
MAX_RSS = 280 * 1024
MAX_AS = 344 * 1024
summary = []
Reading = namedtuple("Reading", "phase pid time vm vm_peak rss hwm")

def print_summary():
    print("\nStufe    Start-RSS  Höchst-RSS    Zuwachs   Zeit  Ergebnis  (KiB, ms)")
    for stage, start, peak, elapsed, result in summary:
        growth = peak - start if start is not None else "-"
        print(f"{stage:7} {start or '-':>10} {peak or '-':>11} {growth:>10} {elapsed:>6}  {result}")

def readings(log):
    pattern = r"(\S+) pid=(\d+) t=(\d+) VmSize=(\d+) VmPeak=(\d+) VmRSS=(\d+) VmHWM=(\d+)"
    return [Reading(phase, pid, *map(int, counters))
            for phase, pid, *counters in re.findall(pattern, log)]

def highest(rows, cold, now, mark):
    # The kernel's marks begin with the fork: at the baseline they already hold what Android had mapped and given back
    # before (A15: VmPeak 390 MiB above a flat VmSize). A mark only counts once it has risen after the baseline.
    marks = [getattr(r, mark) for r in rows if getattr(r, mark) > getattr(cold, mark)]
    return max([getattr(r, now) for r in rows] + marks)

def probe(stage, base=None, normal_growth=None):
    summary.append([f"{stage} MiB" if stage else "A4", None, None, "-", "FEHLER"])
    name = f"cache/probe-{run}-{stage}.pdf"
    payload = fixture(stage)
    files.append(name)
    device("shell", "-T", f"run-as {pkg} sh -c 'cat > {name}'", data=payload)
    check(int(shell(f"run-as {pkg} sh -c 'wc -c < {name}'")) == len(payload), "incomplete PDF")
    shell(f"am start --activity-clear-top -n {pkg}/me.zhanghai.android.files.viewer.pdf.PdfGuardActivity --ei stage {stage} --el run {run}")
    start = f"appStart-{run}-{stage}"
    done = f"done-{run}-{stage}"
    until = time.monotonic() + 40
    gone = {}
    while True:
        check(time.monotonic() < until, "missing result or isolated process still present")
        time.sleep(.2)
        log = device("logcat", "-d", "-v", "raw", "-s", "PdfGuard:I")
        if start not in log:
            continue
        log = start + log.split(start, 1)[1]
        rows = readings(log)
        app = [r for r in rows if r.phase.startswith("app")]
        service = [r for r in rows if not r.phase.startswith("app")]
        check(app, "missing app readings")
        pid = app[0].pid
        check((base is None or pid == base) and all(r.pid == pid for r in app), "app restarted")
        check(pid in shell(f"pidof {pkg}").split(), "app died")
        # Use the device's elapsed clock, like SystemClock.elapsedRealtime. Include poll latency.
        processes = shell("ps -A 2>/dev/null || ps")
        ids = {fields[1] for line in processes.splitlines() if len(fields := line.split()) >= 2}
        check(pid in ids, "cannot inspect processes")
        for r in service:
            if r.pid not in ids and r.pid not in gone:
                gone[r.pid] = int(float(shell("cat /proc/uptime").split()[0]) * 1000)
        if done in log and all(r.pid in gone for r in service):
            break
    if os.getenv("PDF_GUARD_RAW"):
        print(log, flush=True)
    # Only the probe contributes to the table. Check every process, including recovery, below.
    first, _, recovery = log.partition("appAfter pid=")
    probe_rows = [r for r in readings(first) if not r.phase.startswith("app")]
    initial = next((r for r in probe_rows if r.phase == "start"), None)
    check(initial and any(r.phase == "openBegin" and r.pid == initial.pid for r in probe_rows),
          "first input did not reach a cold service")
    check(all(r.pid == initial.pid for r in probe_rows), "ambiguous first service")
    after = next((r for r in app if r.phase == "appAfter"), None)
    check(after and "appEnd pid=" in recovery, "incomplete app measurements")
    peak = highest(probe_rows, initial, "rss", "hwm")
    elapsed = after.time - app[0].time
    summary[-1][1:4] = initial.rss, peak, elapsed
    check(all(r.pid != pid for r in service), "renderer in app process")
    for child in gone:
        samples = [r for r in service if r.pid == child]
        cold = next((r for r in samples if r.phase == "start"), None)
        check(cold and cold.vm > 0 and cold.rss > 0, "missing service baseline")
        print(f"pid={child} start VmSize={cold.vm} VmPeak={cold.vm_peak} VmRSS={cold.rss} VmHWM={cold.hwm}, "
              f"end VmPeak={samples[-1].vm_peak} VmHWM={samples[-1].hwm} KiB")
        high = highest(samples, cold, "rss", "hwm")
        virtual = highest(samples, cold, "vm", "vm_peak")
        check(high - cold.rss <= MAX_RSS, "service RSS growth exceeds ceiling")
        check(virtual - cold.vm <= MAX_AS, "service address growth exceeds ceiling")
        print(f"pid={child} start to disappearance <= {gone[child] - cold.time} ms (includes idle unbind)")
    result = re.search(rf"{done} first=(true|false) recovered=true preview=true\b", recovery)
    check(result, "good file or preview missing")
    success = result[1] == "true"
    if not success:
        check(stage != 0, "normal page failed")
        rebound = any(r.phase == "start" and r.pid != initial.pid for r in readings(recovery))
        check("failure=PdfStopped" in first and rebound, "no confirmed service stop")
    check(stage != 256 or not success, "256 MiB stage must stop")
    check(device("get-state") == "device", "device lost")
    growth = max(r.rss for r in app) - app[0].rss
    if normal_growth is not None:
        check(growth <= normal_growth + 16 * 1024, "app RSS grew beyond normal plus 16 MiB")
    summary[-1][-1] = "gezeichnet" if success else "gestoppt"
    return pid, growth

check("DEBUGGABLE" in shell(f"dumpsys package {pkg} | grep pkgFlags"), "install debug build")
check("uid=" in shell(f"run-as {pkg} id"), "run-as unavailable")
print(shell("date; getprop ro.product.model; getprop ro.build.version.sdk"))
files = []
try:
    shell(f"run-as {pkg} mkdir -p cache")
    base, growth = probe(0)
    for stage in ([64, 256] if sys.argv[2:] else [64]):
        probe(stage, base, growth)
finally:
    print_summary()
    if files:
        shell(f"run-as {pkg} rm -f " + " ".join(files))
PY
