#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=900
# Restore a backup onto a storage without space (#446), WRITES: pushes ordo-e2e-restorefull.zip (a plain ZIP made on
# the host: one.txt, big.bin with 2 MiB of random bytes, two.txt, all under ordo-e2e-restorefull/) into Download,
# restores it through Ordo's backup screen and the system file picker while the storage is filled up to the last few
# KB (only on an emulator or with E2E_FILL_DISK=1, else SKIP; the fill is removed again in every case), and removes
# the ZIP and /storage/emulated/0/ordo-e2e-restorefull at the end. Expected, once there is space again: no cut-off
# file under a real name, no temporary file left in the folder, the screen says that files could not be written
# and never plain "Restore finished", no crash; and the same restore with space brings all three files back whole.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-restorefull
ZIP=/storage/emulated/0/Download/ordo-e2e-restorefull.zip
FILL=/data/local/tmp/ordo-e2e-fill-restore
if ! is_emulator && [ "${E2E_FILL_DISK:-}" != 1 ]; then
    echo "SKIP restore onto a full storage (fills the storage: only on an emulator or with E2E_FILL_DISK=1)"
    exit 0
fi
tmp=$(mktemp -d)
unfill() { a shell "rm -f $FILL $FILL.2 $FILL.3"; }
# pui: ui for the system picker, which this test opened itself (ui.py taps only into Ordo without E2E_TAP_ANY=1).
pui() { E2E_TAP_ANY=1 ui "$@"; }
close_picker() {
    local _; for _ in 1 2 3 4 5 6 7 8; do
        [[ $(top) == *documentsui/* ]] || return 0
        a shell input keyevent KEYCODE_BACK; sleep 1
        [[ $(top) == "$PKG"/* ]] && return 0
    done
}
trap 'unfill; close_picker; a shell am force-stop "$PKG"; a shell "rm -rf $DIR; rm -f $ZIP"; rm -rf "$tmp"' EXIT

python3 - "$tmp" <<'PY'
import os, sys, zipfile
d = sys.argv[1]
open(d + "/big.bin", "wb").write(os.urandom(2 * 1024 * 1024))
with zipfile.ZipFile(d + "/ordo-e2e-restorefull.zip", "w", zipfile.ZIP_STORED) as z:
    z.writestr("ordo-e2e-restorefull/one.txt", "eins\n")
    z.write(d + "/big.bin", "ordo-e2e-restorefull/big.bin")
    z.writestr("ordo-e2e-restorefull/two.txt", "zwei\n")
PY
big_sum=$(md5sum < "$tmp/big.bin" | cut -d' ' -f1)
# By checksum: a command substitution drops the last newline, so a cut-off "eins" would read like the whole file.
one_sum=$(printf 'eins\n' | md5sum | cut -d' ' -f1); two_sum=$(printf 'zwei\n' | md5sum | cut -d' ' -f1)
a shell "rm -rf $DIR; rm -f $ZIP"
a push "$tmp/ordo-e2e-restorefull.zip" "$ZIP" >/dev/null
# The system picker lists what the media store knows: without this the new ZIP is not under "Recent".
a shell "content call --uri content://media --method scan_file --arg $ZIP" >/dev/null 2>&1

free_kb() { a shell df -k /storage/emulated/0 | tail -1 | awk '{ print $4 }' | tr -d '\r'; }
all_files() { a shell "ls -A $DIR 2>/dev/null" | tr -d '\r' | sort | tr '\n' ' '; }
status() { ui texts | awk -F'|' '$2 == "statusTitle" || $2 == "statusMessage" || $2 == "statusDetail" { printf "%s / ", $1 }'; }
# The backup screen with the ZIP chosen: "Ready to restore" and its button are in front.
to_preview() {
    on backup.BackupActivity || open_backup >/dev/null
    wait_on backup.BackupActivity 5 || return 1
    ui tap "ZIP-Sicherung auswählen|Choose ZIP backup" >/dev/null
    local end=$((SECONDS + 6)); until [[ $(top) == *documentsui/* ]]; do [ $SECONDS -ge $end ] && return 1; sleep 0.3; done
    scroll_to "$(basename "$ZIP")" 4 >/dev/null; pui tap "$(basename "$ZIP")" title >/dev/null
    wait_on backup.BackupActivity 6 || { close_picker; return 1; }
    guard
    ui see "Bereit zum Wiederherstellen|Ready to restore" statusTitle
}

export E2E_SEE=12
launch
check_or_abort "the restore preview is in front" to_preview
# With the storage full even a screen read fails: read the button now, tap it blind.
read -r bx1 by1 bx2 by2 < <(ui bounds statusButton | head -1)
[ -n "${by2:-}" ] || { fail "the restore button has bounds"; finish; }
free=$(free_kb)
echo "INFO free before filling: ${free:-?} KB"
a shell "fallocate -l $(( ${free:-0} > 256 ? free - 128 : 0 ))K $FILL 2>/dev/null || dd if=/dev/zero of=$FILL bs=1048576 count=$(( ${free:-0} / 1024 )) 2>/dev/null"
a shell "dd if=/dev/zero of=$FILL.2 bs=4096 2>/dev/null; dd if=/dev/zero of=$FILL.3 bs=512 2>/dev/null"
left=$(free_kb)
echo "INFO free after filling: ${left:-?} KB"
if [ "${left:-999999}" -gt 4 ]; then
    unfill
    echo "SKIP the storage could not be filled (${left:-?} KB left; /data/local/tmp may not share it with $DIR)"
    finish
fi
guard
a shell input tap $(((bx1 + bx2) / 2)) $(((by1 + by2) / 2)); sleep 8
unfill; sleep 2
guard
said=$(status)
echo "INFO the screen after the restore without space: $said"
echo "INFO the folder after it: $(all_files)"
check "no cut-off file stands under the real name" eval '! mv_exists "$DIR/big.bin" || [ "$(mv_sum "$DIR/big.bin")" = "$big_sum" ]'
check "what is there of the small files is whole" eval '{ ! mv_exists "$DIR/one.txt" || [ "$(mv_sum "$DIR/one.txt")" = "$one_sum" ]; } && { ! mv_exists "$DIR/two.txt" || [ "$(mv_sum "$DIR/two.txt")" = "$two_sum" ]; }'
check "no temporary file is left in the folder" eval '[ -z "$(all_files | tr " " "\n" | grep -vE "^(one\.txt|big\.bin|two\.txt)\$" | grep .)" ]'
check "the screen says that files could not be written" eval 'echo "$said" | grep -qE "mit Problemen|with problems|gestoppt|stopped"'
check "Ordo is still in front" eval 'ordo_front'
# Regression: a restore that failed within the fade of the status before it ended without its button (24.12.2026).
check "the screen has its Done button" ui has statusButton

# Space again: the same backup comes back whole.
E2E_FAST=0 ui tap statusButton >/dev/null; sleep 1
check_or_abort "the restore preview is in front again" to_preview
E2E_FAST=0 ui tap statusButton >/dev/null
check "with space the restore finishes" ui see "Wiederherstellung fertig|Restore finished" statusTitle
guard
echo "INFO the folder after the restore with space: $(all_files)"
check "the big file has the backup's MD5" eval '[ "$(mv_sum "$DIR/big.bin")" = "$big_sum" ]'
check "the small files are back" eval '[ "$(mv_sum "$DIR/one.txt")" = "$one_sum" ] && [ "$(mv_sum "$DIR/two.txt")" = "$two_sum" ]'
check "still no temporary file in the folder" eval '[ -z "$(all_files | tr " " "\n" | grep -vE "^(one\.txt|big\.bin|two\.txt)\$" | grep .)" ]'
E2E_FAST=0 ui tap statusButton >/dev/null
finish
