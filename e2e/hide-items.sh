#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: hide a visible folder from the list, undo, show via "Show hidden files", unhide; cleans the folder.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
# A new name each run: Ordo remembers what was hidden, also for a folder deleted and made again.
DIR=/storage/emulated/0/ordo-e2e-hide-$$
HIDDEN="Versteckte Dateien anzeigen|Show hidden files"
HIDE="Ausblenden|Hide from list"
UNHIDE="Wieder einblenden|Show in list again"
UNDO="Rückgängig|Undo"
hidden0=
# The setting goes back to what it was, also when the test stops half-way.
trap '[ -n "$hidden0" ] && hidden_files "$hidden0"; a shell "rm -rf $DIR"; a shell am force-stop "$PKG"' EXIT

not() { ! "$@"; }
open_list() { open_dir "$DIR"; ui see nameText; }
bar_menu() { ui tap "Weitere Optionen|More options" >/dev/null; sleep 0.7; }
set_hidden_files() {
    local want=$1 is=off
    bar_menu
    ui wait "$HIDDEN" 5 >/dev/null || return 1
    ui checked "$HIDDEN" && is=on
    back
    [ "$is" = "$want" ] || { bar_menu; ui tap "$HIDDEN" >/dev/null; sleep 1; }
}
folder_menu() { mv_row_menu "$1"; sleep 0.7; }

a shell "rm -rf '$DIR'; mkdir -p '$DIR/visible' '$DIR/junk' && echo ok > '$DIR/visible/keep.txt'"
check_or_abort "test folders exist" test "$(a shell "ls -A '$DIR' | wc -l" | tr -d '\r ')" = 2

launch
hidden0=$(hidden_files) || { hidden0=; check_or_abort "whether hidden files are shown can be read" false; }
open_list "$DIR"
check_or_abort "folder opens" ui see junk nameText
guard
set_hidden_files off

folder_menu junk
check "hide is offered" ui wait "$HIDE" 6
ui tap "$HIDE" >/dev/null
check "junk disappears from the list" eventually 8 not ui has junk nameText
check "visible folder stays" ui has visible nameText
check "nothing changed on the storage" test "$(a shell "ls -A '$DIR'" | tr -d '\r' | tr '\n' ' ')" = "junk visible "

# Looking at the screen takes seconds on a slow device: hide again and press Undo at once.
a shell "am force-stop $PKG"; a shell "mkdir -p '$DIR/soon'"; open_list; folder_menu soon
ui tap "$HIDE" >/dev/null
check "undo is offered beside the round button" ui tap "$UNDO"
check "undo brings the folder back" ui see soon nameText
set_hidden_files on; folder_menu junk; ui tap "$UNHIDE" >/dev/null; sleep 1; set_hidden_files off
check "junk is back" ui see junk nameText

folder_menu junk
ui tap "$HIDE" >/dev/null
ui waitgone "$UNDO" 12 >/dev/null
check "after dismiss junk stays hidden" not ui has junk nameText
sleep 1; open_list
check "and still after a restart" ui see visible nameText
check "junk is not in the list then" not ui has junk nameText

set_hidden_files on
check "hidden files on: junk is visible faded" ui see junk nameText
folder_menu junk
check "unhide is offered" ui wait "$UNHIDE" 6
ui tap "$UNHIDE" >/dev/null
set_hidden_files off
check "junk is listed normally again" ui see junk nameText

finish
