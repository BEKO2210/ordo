#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Manual, DEBUG ONLY. Run on a dedicated, unlocked test device. No discovery, no connection setup.
set -eu
exec python3 -I - "$@" <<'PY'
import os, re, shutil, subprocess, sys, time, zlib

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

if len(sys.argv) not in (2, 3) or sys.argv[2:] not in ([], ["--256"]) or not re.fullmatch(r"[a-zA-Z0-9._:-]+", sys.argv[1]) or "_tcp" in sys.argv[1]:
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

def probe(stage):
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
        rows = re.findall(r"(\S+) pid=(\d+) t=(\d+) VmSize=(\d+) VmPeak=(\d+) VmRSS=(\d+) VmHWM=(\d+)", log)
        app = [r for r in rows if r[0].startswith("app")]
        service = [r for r in rows if not r[0].startswith("app")]
        check(app, "missing app readings")
        pid = app[0][1]
        check(pid in shell(f"pidof {pkg}").split(), "app died")
        # Use the device's elapsed clock, like SystemClock.elapsedRealtime. Include poll latency.
        processes = shell("ps -A 2>/dev/null || ps")
        ids = {fields[1] for line in processes.splitlines() if len(fields := line.split()) >= 2}
        check(pid in ids, "cannot inspect processes")
        for r in service:
            if r[1] not in ids and r[1] not in gone:
                gone[r[1]] = int(float(shell("cat /proc/uptime").split()[0]) * 1000)
        if done in log and all(r[1] in gone for r in service):
            break
    print(f"\n{stage or 'A4'} (KiB, ms)\n{log}", flush=True)
    # Do not mistake telemetry from the recovery PDF for telemetry from the probe.
    first = log.split("appAfter pid=", 1)[0]
    check("start pid=" in first and "openBegin pid=" in first, "first input did not reach a cold service")
    check(all(r[1] != pid for r in service), "renderer in app process")
    check("appAfter pid=" in log and "appEnd pid=" in log, "incomplete app measurements")
    for child in gone:
        initial = next(r for r in service if r[1] == child)
        print(f"pid={child} start to disappearance <= {gone[child] - int(initial[2])} ms (includes idle unbind)")
    check("recovered=true preview=true" in log, "good file or preview missing")
    if stage and "first=false" in log:
        check("drawBegin pid=" in first or "failure=PdfStopped" in first, "input failed before drawing")
    if not stage:
        check("first=true" in log, "normal page failed")
    check(device("get-state") == "device", "device lost")
    rss = max(int(r[6]) for r in service)
    growth = max(int(r[5]) for r in app) - int(app[0][5])
    print(f"app pid={pid}, max RSS increase {growth} KiB, service high water {rss} KiB")
    return pid, rss, growth

check("DEBUGGABLE" in shell(f"dumpsys package {pkg} | grep pkgFlags"), "install debug build")
check("uid=" in shell(f"run-as {pkg} id"), "run-as unavailable")
print(shell("date; getprop ro.product.model; getprop ro.build.version.sdk"))
files = []
try:
    shell(f"run-as {pkg} mkdir -p cache")
    base, normal, growth = probe(0)
    ceiling = min(4 * normal, 256 * 1024)
    check(0 < normal <= ceiling, "normal memory exceeds ceiling")
    for stage in ([64, 256] if sys.argv[2:] else [64]):
        pid, peak, delta = probe(stage)
        check(pid == base, "app restarted")
        check(0 < peak <= ceiling, "service RSS exceeds test ceiling")
        check(delta <= growth + 16 * 1024, "app RSS grew beyond normal plus 16 MiB")
finally:
    if files:
        shell(f"run-as {pkg} rm -f " + " ".join(files))
PY
