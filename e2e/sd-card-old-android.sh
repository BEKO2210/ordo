#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# By hand, emulator with Android 7 to 10 only (#619): an SD card where the storage permission only reads. The card opens
# from the home screen without a word about root, a file can be copied from it without any question, the first change
# asks once (Ordo's dialog, then the system's), the next one does not, not even after a restart; cancelling leaves the
# card as it was, and replacing a file leaves no part file.
# WRITES: clears Ordo's data on the emulator (for a first question), creates ordo-e2e-card on the card and in the internal
# storage and removes both. Android 8 to 10 get a virtual card if none is there (removed again at the end); Android 7
# cannot make one: start that emulator with an SD card (avdmanager create avd ... -c 512M).
#   ./sd-card-old-android.sh emulator-5554
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
SDK=$(a shell getprop ro.build.version.sdk | tr -d '\r')
is_emulator && [ "${SDK:-0}" -ge 24 ] && [ "$SDK" -le 29 ] || { echo "SKIP needs an emulator with Android 7 to 10 (API ${SDK:-?})"; exit 0; }
# Before Android 10 dumpsys has another name for it, which ui.py does not know either: it taps after our own guard.
# Between two screens it names none for a moment.
top() {
    local t
    for _ in 1 2 3 4 5 6; do
        t=$(a shell "dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity'" | grep -o 'com[^ }]*') && break
        sleep 0.5
    done
    echo "$t"
}
export E2E_TAP_ANY=1
tap() { guard; ui tap "$@" >/dev/null; }

INNER=/storage/emulated/0/ordo-e2e-card
SD="SD-Karte|SD card|SDCARD" # SDCARD: the name of the card an emulator starts with
ROOT="Root-Zugriff|root access"
TITLE="Zugriff auf diesen Speicher erlauben|Allow access to this storage"
virtual=0
W=
cleanup() {
    [ -z "$W" ] || a shell "rm -rf $W/ordo-e2e-card"
    a shell "rm -rf $INNER"
    [ "$virtual" = 0 ] || a shell sm set-virtual-disk false
}
trap cleanup EXIT

# Below the folders the system makes on a new card it may be off the screen.
card_folder() { for _ in 1 2 3 4 5; do ui wait ordo-e2e-card 4 >/dev/null 2>&1 && return; swipe_up; done; return 1; }
card_id() { a shell sm list-volumes public | tr -d '\r' | awk '$2 == "mounted" { print $3; exit }'; }
if [ -z "$(card_id)" ] && [ "$SDK" -ge 26 ]; then
    virtual=1
    a shell sm set-virtual-disk true
    eventually 20 eval '[ -n "$(a shell sm list-disks | tr -d "\r")" ]' || { echo "ABORT: no virtual disk"; exit 1; }
    [ -n "$(card_id)" ] || a shell sm partition "$(a shell sm list-disks | tr -d '\r' | head -1)" public
    eventually 60 eval '[ -n "$(card_id)" ]'
fi
UUID=$(card_id)
[ -n "$UUID" ] || { echo "ABORT: no SD card (Android 7: give the emulator one)"; exit 1; }
echo "INFO Android API $SDK, card $UUID"
# The shell may write where apps may not: one of these, depending on the version and the image.
for dir in "/storage/$UUID" "/mnt/runtime/default/$UUID" "/mnt/media_rw/$UUID"; do
    a shell "mkdir -p $dir/ordo-e2e-card/sub 2>/dev/null && echo old > $dir/ordo-e2e-card/old.txt" 2>/dev/null &&
        [ "$(a shell "cat $dir/ordo-e2e-card/old.txt 2>/dev/null" | tr -d '\r')" = old ] && { W=$dir; break; }
done
[ -n "$W" ] || { echo "ABORT: the shell cannot prepare the card (try: adb -s $SERIAL root)"; exit 1; }
CARD=$W/ordo-e2e-card
a shell "echo delete > $CARD/delete.txt; echo second > $CARD/second.txt; mkdir -p $INNER; echo new > $INNER/old.txt"
on_card() { [ "$(a shell "cat $CARD/$1 2>/dev/null" | tr -d '\r')" = "$2" ]; }
gone() { ! a shell "ls -A $CARD" | tr -d '\r' | grep -Fxq "$1"; }

a shell pm clear "$PKG" >/dev/null
a shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE
a shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE
# After cleared data the welcome pages come a moment after the home screen.
open_app; eventually 15 on home.OnboardingActivity; ui wait skipButton 20 >/dev/null; skip_onboarding || exit 1; guard

# 1. Opening and reading: no root, no question.
# The storage card names it in one line with its size: "of 536 MB · SD card".
row=
for _ in 1 2 3 4 5 6; do row=$(ui texts | grep -E "($SD)\|storageOf" | head -1 | cut -d'|' -f1); [ -n "$row" ] && break; swipe_up; done
check_or_abort "the home screen shows the card" test -n "$row"
above_search "$row" storageOf || fail "the card's row is above the search bar"
tap "$row"
# The home screen is still filling after the first start: a row that moves away under the finger is tapped again.
wait_on filelist.FileListActivity 6 || { echo "INFO the first tap opened nothing"; tap "$row"; }
check_or_abort "the card opens from the home screen" card_folder
check "nothing about root" eval '! ui texts | grep -qE "$ROOT"'
tap ordo-e2e-card
check_or_abort "its folder opens" ui wait old.txt 10

delete_row() {
    ui longtap "$1" >/dev/null; sleep 1
    tap selectionDeleteButton || return 1
    ui wait button1 6 >/dev/null || return 1
    tap button1
}
# 2. The first change asks; Cancel changes nothing.
check_or_abort "delete is asked for" delete_row delete.txt
check_or_abort "Ordo says what comes next" ui wait "$TITLE" 10
tap button2; sleep 2
check "cancelled: the file is still there" on_card delete.txt delete
check "cancelled: and it is still listed" ui wait delete.txt 10

# 3. Allowed: Android 7 to 9 have a dialog for the whole card, Android 10 the file picker opened on the card.
check_or_abort "delete again" delete_row delete.txt
check_or_abort "it asks again" ui wait "$TITLE" 10
tap button1; sleep 3
# Outside of Ordo from here on: only the system's own question, which this test opened itself.
if [ "$SDK" -ge 29 ]; then
    ui tap "Zugriff auf .* erlauben|Allow access to .*|Diesen Ordner verwenden|Use this folder|USE THIS FOLDER|SELECT|Select" >/dev/null 2>&1 ||
        ui tap action_menu_select >/dev/null 2>&1 || ui tap button1 >/dev/null
    sleep 2
fi
ui tap "Zulassen|ZULASSEN|Allow|ALLOW" button1 >/dev/null || { echo "INFO the system screen:"; ui texts; }
check "allowed: the file goes at once" eventually 15 gone delete.txt
check "the list follows by itself" ui waitgone delete.txt 10

# 4. For good: no second question, also after a restart.
check "delete a second file" delete_row second.txt
check "no second question" eventually 15 gone second.txt
open_dir "$INNER"
check_or_abort "the internal folder opens" ui wait old.txt 10
ui longtap old.txt >/dev/null; sleep 1
tap selectionCopyButton; sleep 1
# By its label: menuButton is the "more" button of every row here.
tap "Navigationsmenü öffnen|Open navigation drawer"; sleep 1
check_or_abort "the side menu lists the card" ui tap "$SD" titleText
check_or_abort "the card opens for pasting" card_folder
tap ordo-e2e-card; ui wait action_paste 10 >/dev/null
tap action_paste
check_or_abort "a file of that name is there: Ordo asks" ui wait targetNameText 15
tap button1
check "the old file is replaced by the new one" eventually 20 on_card old.txt new
# The backup goes right after the new file is there: a moment, not never.
check "no part or backup file is left" eventually 10 eval '! a shell "ls -A $CARD" | grep -q ordo-'
[ "$FAILS" = 0 ] || { echo "INFO left on the card:"; a shell "cd $CARD && ls -lA && for f in .[!.]* *; do [ -f \"\$f\" ] && echo \"\$f: \$(cat \"\$f\")\"; done"; }
check "the source is still there" eval '[ "$(a shell "cat $INNER/old.txt" | tr -d "\r")" = new ]'
finish
