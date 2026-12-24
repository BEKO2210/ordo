#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=900
# Copy onto a storage without space (#446), WRITES: /storage/emulated/0/ordo-e2e-copyfull holds ordoe2e-src with a 2-MiB
# file of random bytes, an empty folder ordoe2e-dst and a folder ordoe2e-old with a small file of the same name. The
# storage is filled up to the last few KB (only on an emulator or with E2E_FILL_DISK=1, else SKIP; the fill is removed
# again in every case). First the file is pasted into ordoe2e-dst, then over the old file in ordoe2e-old with
# "Replace". Expected each time, once there is space again: the job's error dialog is in front (the proof that the
# write did fail), and after it is closed no file under the real name, no part file beside it, the old file still
# whole, the source unchanged, no crash; and with space the same copy gives the source's MD5.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-copyfull
SRC=$DIR/ordoe2e-src
DST=$DIR/ordoe2e-dst
OLDDIR=$DIR/ordoe2e-old
NAME=ordoe2e-big.bin
OLD=ORDO-OLD-TARGET
FILL=/data/local/tmp/ordo-e2e-fill-copy
if ! is_emulator && [ "${E2E_FILL_DISK:-}" != 1 ]; then
    echo "SKIP copy onto a full storage (fills the storage: only on an emulator or with E2E_FILL_DISK=1)"
    exit 0
fi
unfill() { a shell "rm -f $FILL $FILL.2 $FILL.3"; }
trap 'unfill; a shell am force-stop "$PKG"; a shell "rm -rf $DIR"' EXIT

free_kb() { a shell df -k /storage/emulated/0 | tail -1 | awk '{ print $4 }' | tr -d '\r'; }
# Fills the storage; 1 when it could not be filled (then nothing was proven and the test skips).
fill() {
    local free left
    free=$(free_kb)
    echo "INFO free before filling: ${free:-?} KB"
    a shell "fallocate -l $(( ${free:-0} > 256 ? free - 128 : 0 ))K $FILL 2>/dev/null || dd if=/dev/zero of=$FILL bs=1048576 count=$(( ${free:-0} / 1024 )) 2>/dev/null"
    a shell "dd if=/dev/zero of=$FILL.2 bs=4096 2>/dev/null; dd if=/dev/zero of=$FILL.3 bs=512 2>/dev/null"
    left=$(free_kb)
    echo "INFO free after filling: ${left:-?} KB"
    [ "${left:-999999}" -le 4 ]
}
# Everything in a folder, hidden files too: a part file left behind shows here.
all_files() { a shell "ls -A $1" | tr -d '\r' | sort | tr '\n' ' '; }
close_job_error() {
    local i
    for i in 1 2 3 4; do
        guard
        ui has "Abbrechen|Cancel" button2 && ui tap "Abbrechen|Cancel" button2 >/dev/null ||
            { ui has "Überspringen|Skip" && ui tap "Überspringen|Skip" >/dev/null; } || break
        sleep 1.5
    done
}
# The file copied in Ordo and the folder $1 open: the paste button is in front.
to_paste() {
    open_dir "$DIR"
    ui wait ordoe2e-src 10 >/dev/null || return 1
    ui tap ordoe2e-src >/dev/null; sleep 2; guard
    ui wait "$NAME" 10 >/dev/null || return 1
    ui longtap "$NAME" >/dev/null; sleep 1
    ui tap "Kopieren|Copy" >/dev/null; sleep 1
    back; sleep 1; guard
    ui tap "$1" >/dev/null; sleep 2; guard
    ui see action_paste
}

a shell "rm -rf $DIR; mkdir -p $SRC $DST $OLDDIR"
a shell "dd if=/dev/urandom of=$SRC/$NAME bs=1048576 count=2 2>/dev/null; printf '%s' $OLD > $OLDDIR/$NAME"
src_sum=$(mv_sum "$SRC/$NAME")
check_or_abort "the source file is there" eval '[ -n "$src_sum" ]'

export E2E_SEE=12
launch

# 1. Into an empty folder.
check_or_abort "the paste button is in front" to_paste ordoe2e-dst
# With the storage full even a screen read fails: read the button now, tap it blind.
read -r px1 py1 px2 py2 < <(ui bounds action_paste | head -1)
[ -n "${py2:-}" ] || { fail "the paste button has bounds"; finish; }
if ! fill; then
    unfill
    echo "SKIP the storage could not be filled (/data/local/tmp may not share it with $DIR)"
    finish
fi
guard
a shell input tap $(((px1 + px2) / 2)) $(((py1 + py2) / 2)); sleep 8
unfill; sleep 2
guard
# Without this a copy that only started after the fill was gone would pass as "nothing broken".
check "the copy stopped with an error dialog" job_error
close_job_error
guard
echo "INFO destination after the failed copy: $(all_files $DST)"
check "no file stands under the real name" eval '! mv_exists "$DST/$NAME"'
check "no part file is left beside it" eval '[ -z "$(all_files $DST | tr " " "\n" | grep -v "^$NAME\$" | grep .)" ]'
check "the source is unchanged" eval '[ "$(mv_sum "$SRC/$NAME")" = "$src_sum" ]'
check "Ordo is still in front" eval 'ordo_front'

# 2. Over an existing file.
a shell "rm -f $DST/$NAME"
check_or_abort "the paste button is in front again" to_paste ordoe2e-old
ui tap action_paste >/dev/null; sleep 1.5
check_or_abort "the replace dialog appears" eval 'ui wait targetNameText 5 >/dev/null && ui has "Ersetzen|Replace" button1'
read -r rx1 ry1 rx2 ry2 < <(ui bounds button1 | head -1)
[ -n "${ry2:-}" ] || { fail "the Replace button has bounds"; finish; }
if ! fill; then
    unfill
    echo "SKIP the storage could not be filled the second time"
    finish
fi
guard
a shell input tap $(((rx1 + rx2) / 2)) $(((ry1 + ry2) / 2)); sleep 8
unfill; sleep 2
guard
check "the replace stopped with an error dialog" job_error
close_job_error
guard
echo "INFO old folder after the failed replace: $(all_files $OLDDIR)"
check "the old file is still whole" eval '[ "$(a shell "cat $OLDDIR/$NAME" | tr -d "\r")" = "$OLD" ]'
check "no part or backup file is left beside it" eval '[ -z "$(all_files $OLDDIR | tr " " "\n" | grep -v "^$NAME\$" | grep .)" ]'
check "the source is unchanged" eval '[ "$(mv_sum "$SRC/$NAME")" = "$src_sum" ]'
check "Ordo is still in front" eval 'ordo_front'

# 3. Space again: the same copy arrives whole.
check_or_abort "the paste button is in front a third time" to_paste ordoe2e-dst
ui tap action_paste >/dev/null
check "with space the copy has the source's MD5" eventually 30 eval '[ "$(mv_sum "$DST/$NAME")" = "$src_sum" ]'
guard
finish
