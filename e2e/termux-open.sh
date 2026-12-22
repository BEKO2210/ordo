#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: "Open in terminal" with a real Termux. TERMUX_APK=<termux-app …apk from GitHub for the device's CPU>.
# Installs Termux fresh and removes it: Termux refuses other apps, then has no storage access, then opens the folder,
# then is gone. Each refusal must be explained by Ordo, and the command from the dialog, pasted into Termux, must
# lead to the next step. The terminal
# setting is reset to "ask every time" before and after (debug build).
. "$(dirname "$0")/lib.sh" "$@"
# A real phone may hold somebody's Termux: only an emulator or a test device marked with E2E_GRANT=1.
is_emulator || [ "${E2E_GRANT:-}" = 1 ] || { echo "SKIP: replaces Termux, needs an emulator or E2E_GRANT=1"; exit 0; }
[ -s "${TERMUX_APK:-}" ] || { echo "SKIP: set TERMUX_APK to Termux's APK"; exit 0; }
DIR=/storage/emulated/0/ordo-e2e-termux
MORE="Weitere Optionen|More options"
TERMINAL="Im Terminal öffnen|Open in terminal"
OPEN="Öffnen|Open"
COPY="Kopieren und Termux öffnen|Copy and open Termux"
BLOCKED="Termux blockiert Ordo|Termux is blocking Ordo"
NO_STORAGE="Termux kann diesen Ordner nicht öffnen|Termux can't open this folder"
MISSING="Termux nicht gefunden|Termux not found"
ALWAYS="Immer diese App verwenden|Always use this app"
ask_every_time() {
    a shell am force-stop "$PKG"
    a shell "run-as $PKG sed -i /key_terminal_app/d shared_prefs/${PKG}_preferences.xml"
}
trap 'ask_every_time; a uninstall com.termux >/dev/null 2>&1; a shell "rm -rf $DIR"' EXIT
is_debuggable || { echo "SKIP: needs a debug build to reset the terminal setting"; exit 0; }

# Back closes Android's 16 KB page size warning about Termux, which would lie over Ordo; without it, Termux goes back.
start_termux() { a shell am start -n com.termux/.app.TermuxActivity >/dev/null; sleep "$1"; a shell input keyevent BACK; sleep 1; }
in_termux() { [[ $(top) == com.termux/* ]]; }
asks_for_storage() { [[ $(top) == *GrantPermissionsActivity ]]; }
# Ctrl+Alt+V is Termux's paste; KEYCODE_PASTE does nothing there.
paste_and_run() { sleep 2; a shell input keycombination 113 57 50; sleep 1; a shell input keyevent 66; sleep 2; }
open_folder() {
    a shell am start -S -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    ui wait marker.txt 8 >/dev/null; ui tap "$MORE" >/dev/null; ui wait "$TERMINAL" 4 >/dev/null
    ui tap "$TERMINAL" >/dev/null
}

a uninstall com.termux >/dev/null 2>&1
ask_every_time
check_or_abort "Termux is installed" a install "$TERMUX_APK"
a shell pm grant "$PKG" com.termux.permission.RUN_COMMAND
a shell "rm -rf $DIR; mkdir -p $DIR && echo x > $DIR/marker.txt"
launch
start_termux 30 # unpacks its system on the first start

open_folder
check_or_abort "Ordo asks which terminal to use" ui wait "$OPEN" 4
ui tap "$OPEN" >/dev/null
check_or_abort "a Termux that refuses other apps is explained" ui wait "$BLOCKED" 5
ui tap "$COPY" >/dev/null
check_or_abort "Termux opens for the copied command" eventually 5 in_termux
paste_and_run

open_folder; ui wait "$OPEN" 4 >/dev/null; ui tap "$OPEN" >/dev/null
check_or_abort "after it, the missing storage access is explained" ui wait "$NO_STORAGE" 5
ui tap "$COPY" >/dev/null; eventually 5 in_termux; paste_and_run
check "the copied command makes Termux ask for storage access" eventually 5 asks_for_storage
a shell pm grant com.termux android.permission.READ_EXTERNAL_STORAGE
a shell pm grant com.termux android.permission.WRITE_EXTERNAL_STORAGE
a shell appops set com.termux MANAGE_EXTERNAL_STORAGE allow
a shell am force-stop com.termux; start_termux 6

open_folder; ui wait "$OPEN" 4 >/dev/null; ui tap "$ALWAYS" >/dev/null; ui tap "$OPEN" >/dev/null
check_or_abort "Termux comes to the front" eventually 6 in_termux
a shell input text "pwd%s\>%sfrom-termux"; a shell input keyevent 66; sleep 2
check "the session works in the folder" a shell "grep -q '^$DIR\$' $DIR/from-termux"

a uninstall com.termux >/dev/null; sleep 2 # Android ends Ordo here: it held a permission of Termux
open_folder
check "a missing Termux is explained" ui wait "$MISSING" 5
back
finish
