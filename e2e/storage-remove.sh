#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: a made-up FTP server is added from the side menu (saved without connecting), removed there with a long press
# and brought back with Undo, then removed for good from the ⋮ of its row in Settings > Storage. Nothing else is touched.
# Regression (#620): the only way to remove a server was a button inside its edit form.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
# A new name each run. .invalid never resolves (RFC 2606), so no real server is ever asked.
NAME=e2e$$.invalid
ADD="Speicher hinzufügen…|Add storage…"
FTP="FTP-Server|FTP server"
SAVE="Ohne Prüfung speichern|Save without checking|Hinzufügen|Add"
EDIT="Bearbeiten|Edit"
REMOVE="Entfernen|Remove"
UNDO="Rückgängig|Undo"
STORAGE="Speicher|Storage"
SECTION="Speicherorte und Lesezeichen|Locations and bookmarks|Speicher & Ordner|Storage & folders"
KEPT="Auf dem Server wird nichts gelöscht|Nothing is deleted on the server"

entry() { ui texts | cut -d'|' -f1 | grep -m1 -F "$NAME"; }
gone() { ! entry >/dev/null; }
# The Undo message names it too.
gone_from_list() { ! ui texts | awk -F"|" '$2 == "nameText"' | grep -qF "$NAME"; }
# scroll_menu TARGET: the side menu is a list of its own beside the page behind it.
scroll_menu() {
    local w h i; read -r w h < <(screen_size)
    for i in 1 2 3 4 5 6 7 8; do
        ui has "$1" titleText && return 0
        a shell input swipe $((w / 6)) $((h * 65 / 100)) $((w / 6)) $((h * 45 / 100)) 400; sleep 0.7
    done
    return 1
}
confirm() {
    check "the question says that nothing is deleted on the server" eval 'ui texts | grep -qE "$KEPT"'
    ui tap "$REMOVE" button1 >/dev/null
}

launch
ui tap menuButton >/dev/null; sleep 1
check_or_abort "the side menu offers to add a storage" scroll_menu "$ADD"
ui tap "$ADD" titleText >/dev/null; ui wait "$FTP" 6 >/dev/null
ui tap "$FTP" >/dev/null
check_or_abort "the FTP form opens" wait_on storage.EditFtpServerActivity 6
# On a phone the keyboard covers the field below: closed after each one.
keyboard_off() { sleep 0.5; ime_window_hidden || a shell input keyevent KEYCODE_BACK; sleep 1; }
ui tap hostEdit >/dev/null; a shell input text "$NAME"; keyboard_off
check_or_abort "the user name can be filled in" ui tap usernameEdit
a shell input text e2e; keyboard_off
ui tap "$SAVE" >/dev/null
check_or_abort "the server is saved" eventually 8 eval 'on home.HomeActivity'

ui visible navigationFragment || { ui tap menuButton >/dev/null; sleep 1; }
shown=""; for _ in 1 2 3 4; do shown=$(entry) && break; scroll_menu "$ADD" >/dev/null; done
check_or_abort "the server is in the side menu" test -n "$shown"
ui longtap "$shown" >/dev/null; sleep 1
check "a long press offers to edit it" ui wait "$EDIT" 5
check_or_abort "and to remove it" ui has "$REMOVE"
ui tap "$REMOVE" >/dev/null; ui wait button1 5 >/dev/null
confirm
check "undo is offered above the side menu" ui tap "$UNDO"
check_or_abort "undo brings it back" eventually 6 entry

a shell am force-stop "$PKG"
a shell am start -W -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null; sleep 2; guard
scroll_to "$SECTION" 8 >/dev/null; ui tap "$SECTION" >/dev/null; sleep 1.5
ui tap "$STORAGE" title >/dev/null
check_or_abort "Settings > Storage lists the storages" wait_on storage.StorageListActivity 6
for _ in 1 2 3 4; do entry >/dev/null && break; swipe_up; done
mv_row_menu "$(entry)"
check_or_abort "the menu of its row offers to remove it" ui wait "$REMOVE" 5
ui tap "$REMOVE" >/dev/null; ui wait button1 5 >/dev/null
confirm
check "the server leaves the list" eventually 6 gone_from_list
ui waitgone "$UNDO" 12 >/dev/null
a shell am force-stop "$PKG"; launch
ui tap menuButton >/dev/null; sleep 1; scroll_menu "$ADD" >/dev/null
check "and is still gone after a restart" gone
finish
