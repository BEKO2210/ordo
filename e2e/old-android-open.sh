#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# By hand, emulator with Android 7 to 10 only: the parts with native code or a web view of their own start there. A PDF
# opens in Ordo's viewer and its page is really drawn, a text opens in Ordo Text, and Ordo does not crash.
# WRITES: clears Ordo's data on the emulator, creates and removes /storage/emulated/0/ordo-e2e-old.
#   ./old-android-open.sh emulator-5554
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
. "$(dirname "$0")/sd-card-common.bash"

DIR=/storage/emulated/0/ordo-e2e-old
trap 'a shell "rm -rf $DIR"' EXIT
tmp=$(mktemp -d)
python3 -I - "$tmp/square.pdf" <<'P'
import sys
ink = b"0 g 100 220 400 400 re f\n"
objects = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
           b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 840] /Resources << >> /Contents 4 0 R >>",
           b"<< /Length %d >>\nstream\n" % len(ink) + ink + b"endstream"]
out, places = b"%PDF-1.4\n", []
for i, o in enumerate(objects, 1):
    places.append(len(out)); out += b"%d 0 obj\n" % i + o + b"\nendobj\n"
xref = len(out)
out += b"xref\n0 5\n0000000000 65535 f \n" + b"".join(b"%010d 00000 n \n" % p for p in places)
open(sys.argv[1], "wb").write(out + b"trailer << /Size 5 /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % xref)
P
printf '# Hello\n\nordo-e2e-marker\n' > "$tmp/note.md"
a shell mkdir -p $DIR; a push "$tmp/square.pdf" $DIR/ >/dev/null; a push "$tmp/note.md" $DIR/ >/dev/null
fresh_ordo
a logcat -c
open_file() { a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null; ui wait "$1" 20 >/dev/null; tap "$1"; }

# The middle of the screen is the black square, and there is white paper on it as well.
drawn() {
    a exec-out screencap | python3 -I -c '
import struct, sys
d = sys.stdin.buffer.read(); w, h = struct.unpack("<II", d[:8]); p = d[len(d) - w * h * 4:]
at = lambda x, y: p[(y * w + x) * 4:(y * w + x) * 4 + 3]
white = sum(at(x, y) == b"\xff\xff\xff" for y in range(0, h, 16) for x in range(0, w, 16))
sys.exit(0 if max(at(w // 2, h // 2)) < 16 and white * 256 > w * h * 0.1 else 1)'
}
open_file square.pdf
check_or_abort "a PDF opens in Ordo's viewer" wait_on viewer.pdf.PdfViewerActivity 15
check "its page is drawn" eventually 20 drawn
back 1
open_file note.md
check_or_abort "a text opens in Ordo Text" wait_on viewer.text.TextEditorActivity 15
check "and shows its words" eventually 25 eval 'ui texts | grep -q ordo-e2e-marker'
check "Ordo has not crashed" eval '! a logcat -d -b crash | grep -q "$PKG"'
finish
