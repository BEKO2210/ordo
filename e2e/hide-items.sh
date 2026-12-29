#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: hide a visible folder from the list, undo, show via "Show hidden files", unhide; cleans the folder.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
DIR=/storage/emulated/0/ordo-e2e-hide
HIDDEN="Versteckte Dateien anzeigen|Show hidden files"
HIDE="Ausblenden|Hide from list"
UNHIDE="Wieder einblenden|Show in list again"
UNDO="Rückgängig|Undo"
hidden0=
trap 'a shell "rm -rf $DIR"; a shell am force-stop "$PKG"' EXIT

not() { ! "$@"; }
open_list() {
    a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    ui see nameText
}
bar_menu() { ui tap "Weitere Optionen|More options" >/dev/null; sleep 0.7; }
set_hidden_files() {
    local want=$1 is=off
    bar_menu
    ui wait "$HIDDEN" 5 >/dev/null || return 1
    ui checked "$HIDDEN" && is=on
    back
    [ "$is" = "$want" ] || { bar_menu; ui tap "$HIDDEN" >/dev/null; sleep 1; back; }
}
folder_menu() {
    ui long_press "$1" nameText >/dev/null
    sleep 0.5
    ui tap "Weitere Optionen|More options" nameText >/dev/null 2>&1 || ui tap "⋮" >/dev/null 2>&1 || true
    sleep 0.7
}

a shell "rm -rf '$DIR'; mkdir -p '$DIR/visible' '$DIR/junk' && echo ok > '$DIR/visible/keep.txt'"
check_or_abort "test folders exist" test "$(a shell "ls -A '$DIR' | wc -l" | tr -d '\r ')" = 2

launch
open_list "$DIR"
check_or_abort "folder opens" ui wait junk nameText 8
guard
hidden_is_on() { bar_menu; ui wait "$HIDDEN" 5 >/dev/null; ui checked "$HIDDEN"; local r=$?; back; return $r; }
hidden_is_on && hidden0=on || hidden0=off
set_hidden_files off

folder_menu junk
check "hide is offered" ui wait "$HIDE" 6
ui tap "$HIDE" >/dev/null
check "snackbar offers undo" ui wait "$UNDO" 8
check "junk disappears from the list" eventually 8 not ui has junk nameText
check "visible folder stays" ui has visible nameText

ui tap "$UNDO" >/dev/null
check "undo brings junk back" ui see junk nameText

folder_menu junk
ui tap "$HIDE" >/dev/null
ui waitgone "$UNDO" 12 >/dev/null
check "after dismiss junk stays hidden" not ui has junk nameText

set_hidden_files on
check "hidden files on: junk is visible faded" ui see junk nameText
folder_menu junk
check "unhide is offered" ui wait "$UNHIDE" 6
ui tap "$UNHIDE" >/dev/null
set_hidden_files off
check "junk is listed normally again" ui see junk nameText

[ "$hidden0" = on ] && set_hidden_files on || set_hidden_files off
ok hide-items