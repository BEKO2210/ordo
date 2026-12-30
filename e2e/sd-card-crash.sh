#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# By hand, emulator with Android 7 to 10 and root (adb root) only (#619): Ordo dies in the middle of replacing, moving,
# "keep both", deleting a folder and restoring from the trash on an SD card it may only change through the system, by
# kill -9 and by force-stop, and the card goes away in the middle. After the next start every file is whole (MD5) under
# its own name or as "Name (2)", and no part, backup or travelling name is left.
# A kill only counts when the disk shows afterwards that the job was half done (MID); otherwise it is tried again, and a
# moment that is never hit FAILS. The watcher runs on the device: it looks for the moment without a break and kills at once;
# before a force-stop, which takes half a second to start, it freezes Ordo (SIGSTOP).
# WRITES: clears Ordo's data on the emulator, creates ordo-e2e-crash on the card and in the internal storage and one
# trash entry on the card, and removes them. The card needs 450 MB (see sd-card-old-android.sh).
#   ./sd-card-crash.sh emulator-5554
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
. "$(dirname "$0")/sd-card-common.bash"
BIG=$((200 * 1024 * 1024))
INNER=/storage/emulated/0/ordo-e2e-crash
WATCH=/data/local/tmp/ordo-e2e-watch.sh
ID=1700000000000-e2ecrash
TMP=$(mktemp -d)
W=
cleanup() {
    [ -z "$W" ] || a shell "rm -rf $W/ordo-e2e-crash $W/.OrdoTrash/files/$ID $W/.OrdoTrash/info/$ID.info"
    a shell "rm -rf $INNER $WATCH"
    remove_virtual_card
    rm -rf "$TMP"
}
trap cleanup EXIT

a root >/dev/null; sleep 2; a wait-for-device
[ "$(a shell id -u | tr -d '\r')" = 0 ] || { echo "ABORT: no root on this emulator"; exit 1; }
insert_card
VOLUME=$(a shell sm list-volumes public | tr -d '\r' | awk -v u="$UUID" '$3 == u { print $1 }')
W=/mnt/media_rw/$UUID
# Made and read through the view apps have as well: below it, the system would go on showing Ordo folders that are gone.
a shell "mkdir -p /storage/$UUID/ordo-e2e-crash && ls $W/ordo-e2e-crash >/dev/null" && W=/storage/$UUID
CARD=$W/ordo-e2e-crash
LOWER=/mnt/media_rw/$UUID/ordo-e2e-crash
echo "INFO Android API $SDK, card $UUID ($VOLUME), as $W"

# watch.sh CONDITION kill|stop|unmount: CONDITION is tested in the test's folder on the card, with the shell's own means
# (a new process per look would miss a moment of a few milliseconds).
cat > "$TMP/watch.sh" <<'W'
cd "$1" || exit 1
pid=$(pidof "$4")
big() { set -- $1; [ -f "$1" ] && s=$(stat -c %s "$1" 2>/dev/null) && [ "${s:-0}" -ge "$MIN" ]; }
there() { set -- $1; [ -e "$1" ]; }
fewer() { set -- del/*/*; [ $# -lt 120 ]; }
state() { ls -lA . a b del ../.OrdoTrash/files 2>/dev/null | grep -v '^total' | head -40; }
echo "READY $pid"
i=0
until eval "$2"; do
    i=$((i + 1))
    [ $((i % 500)) != 0 ] || [ -d "/proc/$pid" ] || { echo "GONE before the moment"; exit 1; }
    [ $((i % 2000)) != 0 ] || [ "$(date +%s)" -lt "$5" ] || { echo "NEVER"; exit 1; }
done
case $3 in
    kill) kill -9 "$pid" ;;
    stop) kill -STOP "$pid"; am force-stop "$4" ;;
    unmount)
        # Slowed down, or the copy is over before the volume is out.
        kill -STOP "$pid"
        cd /
        sm unmount "$6" &
        while grep -q "$7" /proc/mounts; do
            kill -CONT "$pid" 2>/dev/null; sleep 0.01; kill -STOP "$pid" 2>/dev/null; sleep 0.2
            [ "$(date +%s)" -lt "$5" ] || break
        done
        kill -CONT "$pid" 2>/dev/null
        wait
        grep -q "$7" /proc/mounts && echo "STILL MOUNTED"
        [ -d "/proc/$pid" ] && echo "ALIVE after the card went" || echo "KILLED by the system"
        exit 0 ;;
esac
sleep 0.3 # a call the system had begun for Ordo ends by itself
[ -d "/proc/$pid" ] && echo "NOT DEAD"
eval "$2" && echo MID
state
W
push_checked "$TMP/watch.sh" "$WATCH" || exit 1

# The files: one big new one, a smaller old one, 240 small ones in 8 folders.
a shell "rm -rf $INNER $CARD; mkdir -p $INNER/src $CARD/a $CARD/b"
# dd: head knows no -c before Android 9.
a shell "dd if=/dev/urandom of=$INNER/src/x.bin bs=1048576 count=$((BIG / 1048576)); dd if=/dev/urandom of=$INNER/old.bin bs=1048576 count=30; echo bystander > $INNER/by.txt" >/dev/null 2>&1
NEW=$(mv_sum $INNER/src/x.bin); OLD=$(mv_sum $INNER/old.bin); BY=$(mv_sum $INNER/by.txt)
[ "$(a shell "stat -c %s $INNER/src/x.bin" | tr -d '\r')" = "$BIG" ] || { echo "ABORT: no room for the big file"; a shell "df /data; ls -l $INNER $INNER/src"; exit 1; }
[ -n "$OLD" ] && [ -n "$BY" ] || { echo "ABORT: the files could not be made"; exit 1; }

# tree: "md5 path" of every file and "dir path" of every folder of the test, the trash entry included.
tree() {
    a shell "cd $CARD && { find . -type d | sed 's/^/dir /'; find . -type f -exec md5sum {} \;; cd $INNER/src && find . -type f -exec md5sum {} \; | sed 's,\./,inner/,'
        cd $W/.OrdoTrash/files 2>/dev/null && find . -type f -exec md5sum {} \; | sed 's,\./,trash/,'; true; }" | tr -d '\r' | tr -s ' ' | sed 's/ $//' | sort
}
# prepare: the card as before every single case.
prepare() {
    a shell am force-stop "$PKG"
    a shell "rm -rf $CARD $W/.OrdoTrash/files/$ID $W/.OrdoTrash/info/$ID.info; mkdir -p $CARD/a $CARD/b
        [ -e $INNER/src/x.bin ] || mv $INNER/spare.bin $INNER/src/x.bin; rm -f $INNER/spare.bin; cp $INNER/by.txt $CARD/b/by.txt"
}
leftovers() { local all; all=$(tree); [ -z "$all" ] || grep -E '\.ordo-' <<<"$all"; } # nothing at all is no good sign
is_dead_quiet() { [ "$(crashes)" = 0 ]; }

# The five jobs, up to the last tap, which $LAST does.
paste_inner() { # copy|move
    open_dir "$INNER/src"; ui wait x.bin 10 >/dev/null || return 1
    mv_select x.bin && mv_pick "$1" || return 1
    mv_open "/storage/$UUID/ordo-e2e-crash/b"; ui wait action_paste 10 >/dev/null || return 1
    LAST=action_paste
}
job_replace() {
    a shell "cp $INNER/old.bin $CARD/b/x.bin"
    paste_inner copy && tap action_paste && ui wait targetNameText 15 >/dev/null || return 1
    LAST=button1
}
job_move() { a shell "cp $INNER/src/x.bin $INNER/spare.bin"; paste_inner move; }
job_both() {
    a shell "cp $INNER/src/x.bin $CARD/a/x.bin; cp $INNER/old.bin $CARD/b/x.bin; cp $INNER/by.txt $CARD/a/keep-x.bin"
    open_dir "/storage/$UUID/ordo-e2e-crash/a"; ui wait x.bin 10 >/dev/null || return 1
    mv_select x.bin && mv_pick move || return 1
    mv_open "/storage/$UUID/ordo-e2e-crash/b"; ui wait action_paste 10 >/dev/null || return 1
    tap action_paste; ui wait targetNameText 15 >/dev/null && mv_keep_both || return 1
    LAST=button1
}
job_delete() {
    a shell "for d in 1 2 3 4 5 6 7 8; do mkdir -p $CARD/del/d\$d; i=0; while [ \$i -lt 30 ]; do echo \$d-\$i > $CARD/del/d\$d/f\$i.txt; i=\$((i + 1)); done; done"
    open_dir "/storage/$UUID/ordo-e2e-crash"; ui wait del 10 >/dev/null || return 1
    ui longtap del >/dev/null; sleep 1
    tap selectionDeleteButton; ui wait button1 8 >/dev/null || return 1
    LAST=button1
}
job_restore() {
    a shell "mkdir -p $W/.OrdoTrash/files $W/.OrdoTrash/info; cp $INNER/src/x.bin $W/.OrdoTrash/files/$ID
        printf 'path=/storage/$UUID/ordo-e2e-crash/b/back.bin\\ndeletedAt=1700000000000\\n' > $W/.OrdoTrash/info/$ID.info"
    a shell am start -W -n "$PKG/me.zhanghai.android.files.trash.TrashActivity" >/dev/null
    ui wait back.bin 15 >/dev/null || return 1
    ui longtap back.bin >/dev/null; sleep 1
    ui wait restoreButton 6 >/dev/null || return 1
    LAST=restoreButton
}
# What may be there after the next start, whole lines, and what must be (one line each).
allowed() {
    printf '%s\n' "dir \.(/[ab])?" "$BY ./b/by\.txt"
    case $1 in
        replace) printf '%s\n' "$NEW inner/x\.bin" "($OLD|$NEW) ./b/x( \(2\))?\.bin" ;;
        move) printf '%s\n' "$NEW inner/x\.bin" "$NEW ./b/x\.bin" ;;
        both) printf '%s\n' "$NEW inner/x\.bin" "$BY ./a/keep-x\.bin" "$OLD ./b/x\.bin" "$NEW ./a/x\.bin" "$NEW ./b/keep-x\.bin" ;;
        delete) printf '%s\n' "$NEW inner/x\.bin"; sed 's/[.]/\\./g' "$TMP/before" ;;
        restore) printf '%s\n' "$NEW inner/x\.bin" "$NEW trash/$ID" "$NEW ./b/back\.bin" ;;
    esac
}
required() {
    case $1 in
        replace) printf '%s\n' "$NEW inner/x\.bin" "($OLD|$NEW) ./b/x\.bin" ;;
        move) echo "$NEW (inner|./b)/x\.bin" ;;
        both) printf '%s\n' "$BY ./a/keep-x\.bin" "$OLD ./b/x\.bin" "$NEW ./(a/x|b/keep-x)\.bin" ;;
        restore) echo "$NEW (trash/$ID|./b/back\.bin)" ;;
    esac
    echo "$BY ./b/by\.txt"
}
whole() { # JOB
    local line; tree > "$TMP/after"; allowed "$1" > "$TMP/allowed"
    ! grep -vxEf "$TMP/allowed" "$TMP/after" || return 1
    while read -r line; do grep -qxE "$line" "$TMP/after" || { echo "missing: $line"; return 1; }; done < <(required "$1")
}
start_ordo() { check "$1: Ordo did not crash by itself" is_dead_quiet; open_app; }
settle() { # NAME JOB
    check "$1: no part, backup or travelling name is left" eventually 90 eval '! leftovers'
    local problem; if problem=$(whole "$2"); then pass "$1: every file is whole under its name"; else
        fail "$1: every file is whole under its name"; echo "$problem" | head -5; sed 's/^/    /' "$TMP/after" | head -20; fi
}
# strike NAME JOB CONDITION kill|stop [out]: with "out" the card is away at the next start and back at the one after.
strike() {
    local name="$1, $4${5:+, card out at the next start}" job=$2 when=$3 how=$4 out=${5:-} try
    for try in 1 2 3 4 5; do
        prepare
        "job_$job" || { echo "INFO $name: the job did not get to its last tap"; ui texts | head -8; continue; }
        tree > "$TMP/before"
        a shell "MIN=${MIN:-1} sh $WATCH $LOWER '$when' $how $PKG $(($(a shell date +%s | tr -d '\r') + 30))" > "$TMP/watch" &
        until grep -q READY "$TMP/watch"; do sleep 0.1; done
        tap "$LAST"
        wait $!
        if grep -q '^MID' "$TMP/watch" && ! grep -q 'NOT DEAD' "$TMP/watch"; then
            pass "$name: killed in the middle (try $try)"
            tr -d '\r' < "$TMP/watch" | grep -E 'ordo-|x\.bin|back|1700' | sed 's/^/    on the card: /' | head -6
            [ "$job" != delete ] || echo "    $(a shell "ls $CARD/del/* | grep -c txt" | tr -d '\r') of 240 files left, $(a shell "find $CARD -name '.ordo-bak*'" | tr -d '\r')"
            sleep 3 # a part file younger than the process stays for the start after
            if [ -n "$out" ]; then
                a shell sm unmount "$VOLUME"
                check "$name: the card is out" eval '[ -z "$(card_id)" ]'
                start_ordo "$name"; sleep 8
                a shell am force-stop "$PKG"
                a shell sm mount "$VOLUME"
                check_or_abort "$name: the card is back" eventually 30 eval '[ -n "$(card_id)" ]'
                sleep 2
            fi
            start_ordo "$name"
            settle "$name" "$job"
            return
        fi
        echo "INFO $name: try $try did not hit the middle: $(head -3 "$TMP/watch" | tr -d '\r' | tr '\n' ' ')"
    done
    fail "$name: never killed in the middle"
}
# The card goes while Ordo writes.
pull_card() {
    local name="the card goes away while a file is replaced" try
    for try in 1 2 3; do
        prepare
        job_replace || continue
        a shell "MIN=20000000 sh $WATCH $LOWER 'big \"b/.*ordo-part*\"' unmount $PKG $(($(a shell date +%s | tr -d '\r') + 30)) $VOLUME /mnt/media_rw/$UUID" > "$TMP/watch" &
        until grep -q READY "$TMP/watch"; do sleep 0.1; done
        tap "$LAST"
        wait $!
        sed 's/^/    /' "$TMP/watch"
        a shell am force-stop "$PKG"
        a shell sm mount "$VOLUME"
        check_or_abort "$name: the card is back" eventually 30 eval '[ -n "$(card_id)" ]'
        a shell "ls -lA $CARD/b" | tr -d '\r' | sed 's/^/    on the card: /'
        if tree | grep -E '\.ordo-' >/dev/null; then
            pass "$name: it was in the middle (try $try)"
            sleep 3; start_ordo "$name"; settle "$name" replace
            return
        fi
        echo "INFO $name: try $try did not hit the middle"
    done
    fail "$name: never in the middle"
}

fresh_ordo
# The system's question, once.
a shell "echo x > $CARD/b/ask.txt"
open_dir "/storage/$UUID/ordo-e2e-crash/b"
check_or_abort "the card opens" ui wait ask.txt 15
ui longtap ask.txt >/dev/null; sleep 1; tap selectionDeleteButton; ui wait button1 6 >/dev/null; tap button1
check_or_abort "Ordo asks for the card" ui wait "Zugriff auf diesen Speicher erlauben|Allow access to this storage" 10
allow_card
check_or_abort "the card may be changed" eventually 15 eval '! mv_exists $CARD/b/ask.txt'

PART='"b/.*ordo-part*"'
BACK='"b/.ordo-bak*"'
for how in kill stop; do
    MIN=$((BIG / 10)) strike "replace, a tenth written" replace "big $PART" $how
    MIN=$((BIG * 3 / 4)) strike "replace, three quarters written" replace "big $PART" $how
    strike "replace, the old file has stepped aside" replace "there $BACK" $how
    MIN=$((BIG / 4)) strike "move onto the card, a quarter written" move "big $PART" $how
    MIN=$((BIG * 9 / 10)) strike "move onto the card, nearly done" move "big $PART" $how
    strike "keep both, renamed in the old folder" both 'there "a/.ordo-bak*"' $how
    strike "keep both, moved but without its name" both 'there "b/.ordo-bak*"' $how
    strike "folder, half of it deleted" delete 'fewer' $how
    strike "folder, an empty one has stepped aside" delete 'there "del/.ordo-bak*" || there ".ordo-bak*"' $how
    strike "trash, on its way in the trash" restore "there \"../.OrdoTrash/files/.ordo-bak*\"" $how
    strike "trash, restored but without its name" restore "there $BACK" $how
done
strike "replace, the old file has stepped aside" replace "there $BACK" kill out
strike "keep both, moved but without its name" both 'there "b/.ordo-bak*"' kill out
pull_card
finish
