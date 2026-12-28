#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=420
# Moving a file from an FTP server that stops in the middle (426) must not cost the file: until 1.2.1 Ordo took the
# half for the whole and deleted the original on the server. The server is ftp_abort_server.py on this computer.
#   1. abort.bin: Ordo reports an error, the server still has the file, no half file and no part file is left here.
#   2. whole.bin: arrives byte for byte and is gone from the server.
# HOST is this computer as the device sees it: 10.0.2.2 on an emulator, else set it (SKIP without).
# WRITES: /storage/emulated/0/ordo-e2e-ftp-abort, and one storage "ordo-e2e-ftp" in Ordo's menu; removes both.
. "$(dirname "$0")/lib.sh" "$@"
DST=/storage/emulated/0/ordo-e2e-ftp-abort
NAME=ordo-e2e-ftp
PORT=${PORT:-2199}
HOST=${HOST:-$(is_emulator && echo 10.0.2.2)}
[ -n "$HOST" ] || { echo "SKIP ftp-aborted-move: set HOST to this computer's address"; exit 0; }
SERVED=$(mktemp -d)
head -c 3000000 /dev/urandom > "$SERVED/abort.bin"
head -c 3000000 /dev/urandom > "$SERVED/whole.bin"
SUM=$(md5sum < "$SERVED/whole.bin" | cut -d' ' -f1)
python3 "$HERE/ftp_abort_server.py" "$PORT" "$SERVED" & SERVER=$!
trap 'kill $SERVER 2>/dev/null; rm -r "$SERVED"; a shell rm -rf "$DST" >/dev/null 2>&1' EXIT
a shell "rm -rf $DST; mkdir -p $DST"

open_drawer() { ui visible navigationFragment || { ui tap menuButton >/dev/null 2>&1; sleep 1; }; }
# The entries of this test in the side menu, also those an ended run left behind.
remove_servers() {
    local _
    for _ in 1 2 3 4 5 6 7 8; do
        launch; open_drawer; scroll_to "$NAME" 8 navigationFragment >/dev/null 2>&1 || return 0
        ui longtap "$NAME" >/dev/null; ui wait removeOrAddButton 5 >/dev/null 2>&1 && ui tap removeOrAddButton >/dev/null; sleep 1
        [ "$(crashes)" = 0 ] || { fail "removing the server crashed Ordo"; crash_report; } # the next start empties the log
    done
}
field() { ui tap "$1" >/dev/null; sleep 0.5; a shell input text "$2"; ime_off; }
# move_from_server FILE: cuts FILE on the server and pastes it into DST.
move_from_server() {
    launch; open_drawer; scroll_to "$NAME" 8 navigationFragment >/dev/null 2>&1; ui tap "$NAME" >/dev/null; ui wait "$1" 10 || return 1
    mv_select "$1" || return 1
    mv_pick move; mv_open "$DST"; mv_paste_bar move 1 || return 1
    ui tap action_paste >/dev/null; sleep 4
}

remove_servers
launch
open_drawer
scroll_to "Speicher hinzufügen…|Add storage…" 8 navigationFragment >/dev/null 2>&1
ui tap "Speicher hinzufügen…|Add storage…" >/dev/null; sleep 1
ui tap "FTP-Server|FTP server" >/dev/null
check_or_abort "the form for an FTP server opens" ui wait hostEdit 6
field hostEdit "$HOST"
fill_place() {
    ui tap portEdit >/dev/null; a shell input keyevent KEYCODE_MOVE_END; for _ in 1 2 3 4 5; do a shell input keyevent KEYCODE_DEL; done
    a shell input text "$PORT"; ime_off
    scroll_to nameEdit 4 scrollView >/dev/null 2>&1; field nameEdit "$NAME"
}
fill_login() {
    scroll_to usernameEdit 4 scrollView >/dev/null 2>&1; field usernameEdit test
    scroll_to passwordEdit 4 scrollView >/dev/null 2>&1; field passwordEdit test
}
# The new design has port and name folded away below the login.
if ui visible portEdit; then
    fill_place; fill_login
else
    fill_login
    scroll_to serverFormMore 4 scrollView >/dev/null 2>&1; ui tap serverFormMore >/dev/null; sleep 1
    scroll_to portEdit 4 scrollView >/dev/null 2>&1; fill_place
fi
ui tap saveOrConnectAndAddButton >/dev/null
check_or_abort "the server is added" ui waitgone saveOrConnectAndAddButton 15
# Android may ask over Ordo whether to save the password (Pixel 9): Back says neither yes nor "never".
sleep 1; [[ $(focus_window) == *" android}"* ]] && a shell input keyevent BACK

check_or_abort "a file is cut on the server and pasted" move_from_server abort.bin
check "the aborted move is reported" ui has alertTitle
check "the server still has the file" test -s "$SERVED/abort.bin"
ui tap "Überspringen|Skip" >/dev/null 2>&1 || ui tap "Abbrechen|Cancel" >/dev/null 2>&1; sleep 1
check "no half file and no part file is left" test -z "$(a shell ls -A $DST | tr -d '\r')"

check_or_abort "a second file is cut and pasted" move_from_server whole.bin
check "it arrives byte for byte" eventually 8 eval '[ "$(mv_sum $DST/whole.bin)" = "$SUM" ]'
check "it is gone from the server" test ! -e "$SERVED/whole.bin"

# The storage goes again.
remove_servers
check "the server is out of the side menu again" eval 'ui visible navigationFragment && ! ui has "$NAME"'
finish
