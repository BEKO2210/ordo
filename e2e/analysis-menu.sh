#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=900
# --write: the overflow menu of the storage analysis (the entries analysis.sh does not press): "Select all but newest" on
# the Duplicates page selects every copy but the newest one (3 copies: 2 selected; Back clears the selection first and
# stays on the page), "Select all" is not offered there, "Scan again" really scans again (a fourth copy planted after
# the first scan shows up: 3 selected afterwards), "Choose storage" lists the storages, Back closes it without
# a new scan, a tap on a storage starts a new scan. The scan of the first part is limited to the test folder.
# WRITES: creates /storage/emulated/0/ordo-e2e-analysis and removes it at the end; nothing is deleted by the app.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
DIR=/storage/emulated/0/ordo-e2e-analysis
MORE="Weitere Optionen|More options"
ALL_BUT_NEWEST="Alle außer der neuesten auswählen|Select all but newest"
SELECT_ALL="Alles auswählen|Select all"
RESCAN="Neu analysieren|Scan again"
STORAGE="Speicher wählen|Choose storage"
DUPES="Duplikate|Duplicates"
trap 'a shell am force-stop "$PKG"; a shell "rm -rf $DIR"' EXIT

# selected N: the bar of the page says "N ausgewählt · size" / "N selected · size".
selected() { ui texts | grep -qE "^($1 ausgewählt|$1 selected) · "; }
nothing_selected() { ! ui has deleteButton; }
menu_open() { ui tap "$MORE" >/dev/null; ui wait "$RESCAN" 5 >/dev/null; }
menu_pick() { menu_open && ui tap "$1" >/dev/null; sleep 1; }
not() { ! "$@"; }

# Three equal copies of 100 KiB (more than the 64 KiB the app hashes first), times 2020-01-01..03, and one unique file.
a shell "rm -rf '$DIR'; mkdir -p '$DIR' && head -c 102400 /dev/urandom > '$DIR/dup-a.bin' && cp '$DIR/dup-a.bin' '$DIR/dup-b.bin' && cp '$DIR/dup-a.bin' '$DIR/dup-c.bin' && head -c 4096 /dev/urandom > '$DIR/single.bin'"
a shell "touch -t 202001010000 '$DIR/dup-a.bin'; touch -t 202001020000 '$DIR/dup-b.bin'; touch -t 202001030000 '$DIR/dup-c.bin'"
check_or_abort "three copies and one other file are on disk" test "$(a shell "ls '$DIR' | wc -l" | tr -d '\r ')" = 4

launch
a shell am start -W -n "$PKG/me.zhanghai.android.files.analysis.AnalysisActivity" --es root "$DIR" --es page duplicates >/dev/null
sleep 2
guard
check_or_abort "the Duplicates page lists the copies" ui wait dup-c.bin 60
check "all three copies are listed" eval 'ui has dup-a.bin && ui has dup-b.bin'
check "the other file is not listed as a duplicate" not ui has single.bin
check "nothing is selected at the start" nothing_selected

# --- the menu on the Duplicates page
menu_open
check "the menu offers 'Select all but newest'" ui has "$ALL_BUT_NEWEST"
check "the menu offers 'Scan again'" ui has "$RESCAN"
check "the menu offers 'Choose storage'" ui has "$STORAGE"
check "the menu does not offer 'Select all' on the Duplicates page" not ui has "$SELECT_ALL"
back
check "Back closes the menu and stays on the page" eval 'ui see dup-a.bin && on analysis.AnalysisActivity'

# --- Select all but newest
menu_pick "$ALL_BUT_NEWEST"
check "'Select all but newest' selects two of the three copies" eventually 5 selected 2
check "the delete button shows with the selection" ui has deleteButton
back
check "Back clears the selection first" eventually 5 nothing_selected
check "and stays on the page" eval 'ui has dup-a.bin && on analysis.AnalysisActivity'
check "the files are untouched" test "$(a shell "ls '$DIR' | wc -l" | tr -d '\r ')" = 4

# --- Choose storage: closed with Back, nothing is scanned again
menu_pick "$STORAGE"
check "'Choose storage' opens a list of storages" ui see "$STORAGE" alertTitle
check "the list names at least one storage" ui has text1
back
check "Back closes the list" ui waitgone alertTitle 5
check "no new scan was started: the page is still there" ui has dup-a.bin

# --- Scan again: a new copy planted now is found
a shell "cp '$DIR/dup-a.bin' '$DIR/dup-d.bin' && touch -t 202001040000 '$DIR/dup-d.bin'"
menu_pick "$RESCAN"
check "'Scan again' ends in the overview, not on the page" eventually 90 eval 'ui has usageHero && ! ui has dup-a.bin'
guard
check_or_abort "the overview offers the Duplicates list" scroll_to "$DUPES" 8
ui tap "$DUPES" >/dev/null; sleep 1.5
check "the new scan found the fourth copy" ui see dup-d.bin
menu_pick "$ALL_BUT_NEWEST"
check "'Select all but newest' now selects three of the four" eventually 5 selected 3
back

# --- Choose storage: a tap starts a new scan (of the whole storage; the test leaves it running and stops the app)
menu_pick "$STORAGE"
check_or_abort "the storage list is open" ui see "$STORAGE" alertTitle
ui tap text1 >/dev/null; sleep 1
check "a tap on a storage starts a new scan: the page is gone" ui waitgone dup-d.bin 15
guard
finish
