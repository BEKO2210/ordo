#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: "Extract" in the chooser when another app opens a ZIP (issue #241). Makes /storage/emulated/0/ordo-e2e-extract
# with its own zip (two files, one nested, and an entry named ../ordo-e2e-evil.txt), fires the VIEW intent at
# ExtractActivity as a browser's "Open with" does, takes the folder picker's default (Download) and checks that the
# files are in Download/ordo-e2e-open, that the "../" entry did not leave that folder, that the picker comes back
# after a rotation, and that a non-archive type is refused with no picker. Only its own files are removed at the end.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-extract
DL=/storage/emulated/0/Download
OUT=$DL/ordo-e2e-open
EVIL=$DL/ordo-e2e-evil.txt
COMP="$PKG/me.zhanghai.android.files.viewer.extract.ExtractActivity"
trap 'a shell "rm -rf $DIR $OUT $EVIL"; a shell settings put system accelerometer_rotation 1 >/dev/null 2>&1' EXIT
wake; grant
a shell "rm -rf $DIR $OUT $EVIL; mkdir -p $DIR"
python3 - <<'PY' | a shell "cat > $DIR/ordo-e2e-open.zip"
import io, sys, zipfile
buf = io.BytesIO()
with zipfile.ZipFile(buf, "w") as z:
    z.writestr("hello.txt", "ordo-e2e-extract hello\n")
    z.writestr("sub/deep.txt", "ordo-e2e-extract deep\n")
    z.writestr("../ordo-e2e-evil.txt", "must not be written\n")
sys.stdout.buffer.write(buf.getvalue())
PY
view() { a shell am start -W -a android.intent.action.VIEW -t "$1" -d "file://$DIR/$2" -n "$COMP" >/dev/null; }
launch
a logcat -c

view application/zip ordo-e2e-open.zip
check_or_abort "the folder picker opens" eventually 8 eval 'ui has "Ordner wählen|Select a folder"'
guard

# Rotation while the picker is open: it stays, and one pick still extracts once.
a shell settings put system accelerometer_rotation 0
a shell settings put system user_rotation 1
sleep 2
check "the picker is still there after a rotation" ui has "Ordner wählen|Select a folder"
a shell settings put system user_rotation 0
sleep 2
check_or_abort "the picker is there in portrait again" ui has "Ordner wählen|Select a folder"

ui tap action_open >/dev/null
check "hello.txt is extracted" eventually 20 eval '[ "$(a shell "cat $OUT/hello.txt" | tr -d "\r")" = "ordo-e2e-extract hello" ]'
check "the nested file is extracted" eventually 5 eval '[ "$(a shell "cat $OUT/sub/deep.txt" | tr -d "\r")" = "ordo-e2e-extract deep" ]'
check "the ../ entry did not leave the folder" eval '! a shell "test -e $EVIL"'
check "Ordo shows the target folder" eventually 8 eval 'ui has "ordo-e2e-open"'
a shell am force-stop "$PKG"

# Not an archive: refused, no picker.
view text/plain ordo-e2e-open.zip
sleep 2
check "a non-archive type opens no picker" eval '! ui has "Ordner wählen|Select a folder"'
finish
