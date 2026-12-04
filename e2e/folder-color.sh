#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: global default, one-folder override, persistence and rename; resets colours and removes its own folders.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
DIR=/sdcard/ordo-e2e-foldercolor
SETTINGS=me.zhanghai.android.files.settings.SettingsActivity
TITLE="Ordnerfarbe|Folder colour"
BLUE="Ordnerfarbe: Blau|Folder colour: Blue"
RED="Ordnerfarbe: Rot|Folder colour: Red"
THEME="Ordnerfarbe: Designfarbe|Folder colour: Theme colour"
DEFAULT="Ordnerfarbe: Standard|Folder colour: Default"
created=0
changed=0

open_list() {
    a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    ui see b nameText
}
open_appearance() {
    a shell am start -W -n "$PKG/$SETTINGS" >/dev/null
    ui tap "Aussehen|Appearance" >/dev/null || return 1
    scroll_to "$TITLE"
}
choose_global() {
    scroll_to "$1" && ui tap "$1" >/dev/null && ui checked "$1"
}
folder_menu() {
    ui longtap "$1" nameText >/dev/null || return 1
    ui tap selectionMoreButton >/dev/null || return 1
    scroll_to "$TITLE" && ui tap "$TITLE" >/dev/null || return 1
    ui see "$DEFAULT"
}
row_color() { ui see "$1, Ordnerfarbe: $2|$1, Folder colour: $3" nameText; }
cleanup() {
    # Only the directory this run created; refuse to remove someone else's pre-existing folder.
    if [ "$created" = 1 ]; then
        open_list >/dev/null 2>&1
        for name in renamed-a a b; do
            if ui has "$name" nameText; then
                folder_menu "$name" >/dev/null 2>&1 && ui tap "$DEFAULT" >/dev/null 2>&1
            fi
        done
        a shell "rm -rf '$DIR'"
    fi
    if [ "$changed" = 1 ]; then
        open_appearance >/dev/null 2>&1 && choose_global "$THEME" >/dev/null 2>&1
    fi
}
trap cleanup EXIT

if a shell "test -e '$DIR'"; then echo "ABORT: $DIR already exists"; exit 2; fi
a shell "mkdir -p '$DIR/a' '$DIR/b'" || exit 1
created=1
launch
check_or_abort "test folder opens" open_list
check_or_abort "appearance opens with folder colour" open_appearance
changed=1
check_or_abort "global blue is checked" choose_global "$BLUE"
back; back
check_or_abort "back returns to the folder list" ui see b nameText
check "a immediately uses global blue" row_color a Blau Blue
check "b immediately uses global blue" row_color b Blau Blue
check_or_abort "folder colour survives reopening settings" open_appearance
scroll_to "$BLUE"
check "global blue remains checked" ui checked "$BLUE"
back; back
check_or_abort "a has the colour action" folder_menu a
check "a starts with Default selected" ui checked "$DEFAULT"
check_or_abort "red swatch is reachable" ui tap "$RED"
check "a reports its own red" row_color a Rot Red
check "b keeps global blue" row_color b Blau Blue
check_or_abort "reopening a's picker works" folder_menu a
check "a's red is selected" ui checked "$RED"
back; back # cancel picker, then clear the selection

ui longtap a nameText >/dev/null
ui tap selectionMoreButton >/dev/null
check_or_abort "rename is reachable" scroll_to "Umbenennen|Rename"
ui tap "Umbenennen|Rename" >/dev/null
check_or_abort "Ordo rename dialog opened" ui see nameEdit
# The existing rename dialog selects the complete folder name.
a shell input text renamed-a
ui tap button1 >/dev/null
check_or_abort "renamed folder appears" ui see renamed-a nameText
check "red follows the rename" row_color renamed-a Rot Red
check "b is still blue" row_color b Blau Blue

# A cold start also proves persistence rather than only an in-memory update.
launch
check_or_abort "folder list reopens after process restart" open_list
check "own red survives process restart" row_color renamed-a Rot Red
check "default blue survives process restart" row_color b Blau Blue
check_or_abort "renamed folder can be reset" folder_menu renamed-a
ui tap "$DEFAULT" >/dev/null
check "reset folder follows global blue" row_color renamed-a Blau Blue
check_or_abort "global setting can be reset" open_appearance
check "theme colour is checked again" choose_global "$THEME"
back; back
check "reset folder reports theme colour" row_color renamed-a Designfarbe "Theme colour"
check "b reports theme colour" row_color b Designfarbe "Theme colour"
cleanup
created=0
changed=0
trap - EXIT
finish
