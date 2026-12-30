#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Real PDFs, WRITES, DEBUG ONLY, by hand: pdf-real.sh SERIAL FOLDER [ONLY]. Opens every *.pdf of the host's FOLDER (or those
# whose name contains ONLY) in Ordo and turns five pages. One line per file: pages, stops of the isolated process,
# unreadable pages, pages drawn, its memory peak, the time from the first request to the first drawn page, the slowest
# page. Never put memory bombs into FOLDER. Copies each file to /storage/emulated/0/ordo-e2e-pdfreal-PID and removes it.
# PDF_SHOTS=<host folder> also keeps a picture of the last page. Stops at 45 °C battery.
. "$(dirname "$0")/lib.sh" "$@"
FOLDER=${2:?usage: $0 SERIAL FOLDER [ONLY]}; ONLY=${3:-}
DIR=/storage/emulated/0/ordo-e2e-pdfreal-$$
is_debuggable || { echo "ABORT: a debug build is needed, only that one logs the measurements"; exit 3; }
trap 'a shell am force-stop "$PKG"; a shell "rm -rf $DIR"' EXIT
a shell mkdir -p "$DIR"; [ -z "${PDF_SHOTS:-}" ] || mkdir -p "$PDF_SHOTS"
wake; grant; a logcat -b crash -c
count=0
PAGE_LINE='(Seite|Page) [0-9]+ (von|of) [0-9]+'
page_line() { ui texts | grep -m1 -oE "$PAGE_LINE"; }
has_page_line() { [ -n "$(page_line)" ]; }

echo "file | pages | stops | unreadable | drawn | peak MiB | first page ms | slowest page ms"
for f in "$FOLDER"/*"$ONLY"*.pdf; do
    [ -f "$f" ] || continue
    heat=$(a shell dumpsys battery | tr -d '\r' | awk '/^  temperature:/ { print $2; exit }')
    [ "${heat:-0}" -lt 450 ] || { fail "battery at ${heat} tenths of a degree, stopped"; break; }
    n=$(basename "$f"); count=$((count + 1))
    a shell am force-stop "$PKG"
    push_checked "$f" "$DIR/$n" || { fail "$n: push"; continue; }
    a logcat -c
    a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    guard
    ui wait "$n" 10 >/dev/null && ui tap "$n" >/dev/null && wait_on viewer.pdf.PdfViewerActivity 8 ||
        { fail "$n: the viewer does not open"; a shell "rm -f '$DIR/$n'"; continue; }
    eventually 8 has_page_line || fail "$n: no page line ($(ui texts | grep -m1 errorText | cut -c1-90))"
    sleep 1.5; pages=$(page_line | grep -oE '[0-9]+$')
    read -r W H < <(screen_size)
    for _ in 1 2 3 4 5; do
        guard
        a shell input swipe $((W * 8 / 10)) $((H / 2)) $((W * 2 / 10)) $((H / 2)) 250; sleep 1.4
    done
    [ -z "${PDF_SHOTS:-}" ] || screenshot "$PDF_SHOTS/$n.png"
    read -r stops unreadable drawn peak first slowest < <(a logcat -d -v raw -s PdfGuard:I | tr -d '\r' | awk '
        /failure=PdfStopped/ { stops++ }
        match($0, / t=[0-9]+/) { t = substr($0, RSTART + 3, RLENGTH - 3) }
        /^start / && !start { start = t }
        /^sizeBegin / { asked++; begin = t }
        /^drawEnd / { drawn++; if (drawn == 1) first = t - start; if (t - begin > slowest) slowest = t - begin }
        match($0, /VmHWM=[0-9]+/) { kib = substr($0, RSTART + 6, RLENGTH - 6) + 0; if (kib > peak) peak = kib }
        END { print stops + 0, asked - drawn - stops, drawn + 0, int(peak / 1024), first + 0, slowest + 0 }')
    echo "$n | ${pages:--} | $stops | $unreadable | $drawn | $peak | $first | $slowest"
    [ "$stops" = 0 ] && [ "$unreadable" = 0 ] && [ "$drawn" -gt 0 ] || fail "$n: stopped, unreadable or not drawn"
    a shell "rm -f '$DIR/$n'"
done
[ "$count" -gt 0 ] || fail "no PDF in $FOLDER"
finish
