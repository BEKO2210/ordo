#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=600
# An edit made in Ordo (NAME.ordo-edit.json beside the picture) goes with its picture: move, copy, replace, rename, trash
# and undo, on real shared storage and through the app's own menus. The picture's bytes never change.
# WRITES: creates /storage/emulated/0/ordo-e2e-edit and removes it at the end.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
DIR=/storage/emulated/0/ordo-e2e-edit; SRC=$DIR/src; DST=$DIR/dst; J=.ordo-edit.json
trap 'a shell rm -rf "$DIR" >/dev/null 2>&1' EXIT
edit() { a shell "printf '{\"version\":1,\"operations\":[{\"type\":\"crop\",\"left\":0.$2,\"top\":0,\"right\":1,\"bottom\":1}]}' > '$1$J'"; }
is_sum() { [ "$(mv_sum "$1")" = "$2" ]; }
gone() { ! mv_exists "$1"; }
clean() { [ "$(a shell "find $DIR -name '.ordo*' | wc -l" | tr -d '\r')" = 0 ]; }
png() { python3 - "$1" "$2" <<'P'
import struct, sys, zlib
r, n = int(sys.argv[2]), 64; row = b"\0" + bytes([r, 90, 160]) * n
c = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
open(sys.argv[1], "wb").write(b"\x89PNG\r\n\x1a\n" + c(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 2, 0, 0, 0)) + c(b"IDAT", zlib.compress(row * n)) + c(b"IEND", b""))
P
}
# The same folder twice: Android only brings the old task to the front for an equal intent, so the task is made new.
mv_open() {
    a shell am start -W -f 0x10008000 -a android.intent.action.VIEW -d "file://$1" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    sleep 2; guard
}
t=$(mktemp -d); a shell "rm -rf $DIR; mkdir -p $SRC $DST"
png $t/one.png 200; png $t/two.png 30; png $t/plain.png 120
"$ADB" -s "$SERIAL" push $t/one.png $t/two.png $t/plain.png $SRC/ >/dev/null; rm -r $t
edit $SRC/one.png 1; edit $SRC/two.png 2
P1=$(mv_sum $SRC/one.png); P2=$(mv_sum $SRC/two.png); P0=$(mv_sum $SRC/plain.png); E1=$(mv_sum $SRC/one.png$J); E2=$(mv_sum $SRC/two.png$J)
check_or_abort "the test files are in place" test -n "$P1" -a -n "$E1" -a -n "$E2" -a -n "$P0"
launch

mv_open $SRC; check_or_abort "two pictures are selected" mv_select one.png plain.png
mv_pick move; mv_open $DST; ui tap action_paste >/dev/null; sleep 3; guard
check "move: the picture arrives unchanged" eventually 15 is_sum $DST/one.png "$P1"
check "move: its edit arrives" eventually 10 is_sum $DST/one.png$J "$E1"
check "move: nothing stays behind" eval 'gone $SRC/one.png && gone $SRC/one.png$J'
check "move: a picture without an edit gets none" eval 'is_sum $DST/plain.png "$P0" && gone $DST/plain.png$J'

mv_open $DST; check_or_abort "the picture is selected to copy" mv_select one.png
mv_pick copy; mv_open $SRC; ui tap action_paste >/dev/null; sleep 3; guard
check "copy: picture and edit are in both folders" eventually 15 eval 'is_sum $SRC/one.png "$P1" && is_sum $SRC/one.png$J "$E1" && is_sum $DST/one.png$J "$E1"'

a shell "cp $SRC/two.png $SRC/tmp.png && mv $SRC/tmp.png $SRC/one.png"; edit $SRC/one.png 2
mv_open $SRC; check_or_abort "the other picture is selected" mv_select one.png
mv_pick move; mv_open $DST; ui tap action_paste >/dev/null; sleep 2
check_or_abort "the name clash dialog opens" mv_conflict one.png
ui tap "Ersetzen|Replace" button1 >/dev/null; sleep 3; guard
check "replace: the new picture with the new edit" eventually 15 eval 'is_sum $DST/one.png "$P2" && is_sum $DST/one.png$J "$E2"'
check "replace: nothing stays behind" eval 'gone $SRC/one.png && gone $SRC/one.png$J'

mv_open $DST; ui longtap one.png >/dev/null; sleep 1; ui tap selectionMoreButton >/dev/null; more_entry "Umbenennen|Rename"
ui tap "Umbenennen|Rename" >/dev/null; ui wait nameEdit 6 >/dev/null; sleep 1
a shell "input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; input text 'new.png'"; ime_off; ui tap button1 >/dev/null; sleep 2
check "rename: picture and edit have the new name" eventually 10 eval 'is_sum $DST/new.png "$P2" && is_sum $DST/new.png$J "$E2" && gone $DST/one.png$J'

mv_open $DST; check_or_abort "the picture is selected to delete" mv_select new.png
ui tap selectionDeleteButton >/dev/null; sleep 1.5; ui has button1 && ui tap button1 >/dev/null
check "trash: picture and edit leave the folder" eventually 10 eval 'gone $DST/new.png && gone $DST/new.png$J'
ui tap "Rückgängig|Undo" >/dev/null
check "undo: picture and edit are back" eventually 12 eval 'is_sum $DST/new.png "$P2" && is_sum $DST/new.png$J "$E2"'
check "no helper files are left" clean
finish
