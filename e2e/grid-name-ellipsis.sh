#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=600
# --write: "Display long file name" also holds in the grid (#677): a long name on two lines loses its beginning, its
# middle or its end as chosen, a short one stays whole. The grid is set "Only for this folder"; the setting is put back.
# WRITES: creates /storage/emulated/0/ordo-e2e-grid and removes it at the end.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
DIR=/storage/emulated/0/ordo-e2e-grid
TITLE="Langen Dateinamen anzeigen|Display long file name"
OPTS=("Den Anfang kürzen|Ellipsize the beginning" "Die Mitte kürzen|Ellipsize the middle" "Das Ende kürzen|Ellipsize the end" "Laufschrift|Marquee")
ONLY="Nur für diesen Ordner|Only for this folder"
before=

open_choice() {
    a shell am force-stop "$PKG"
    a shell am start -W -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null
    sleep 2; guard
    scroll_to "Dateien & Ansicht|Files & view" 8 >/dev/null && ui tap "Dateien & Ansicht|Files & view" >/dev/null
    ui wait "Beim Start Startseite zeigen|Show home screen at startup" 8 >/dev/null || return 1
    scroll_to "$TITLE" 8 >/dev/null && ui tap "$TITLE" >/dev/null && ui wait choice_root 6 >/dev/null
}
current() { local o; for o in "${OPTS[@]}"; do scroll_choice "$o" && ui checked "$o" && { echo "$o"; return 0; }; done; return 1; }
choose() {
    open_choice && scroll_choice "$1" || return 1
    ui tap "$1" choice_root >/dev/null 2>&1 || ui tap "$1" choice_label >/dev/null || return 1
    ui waitgone choice_root 8 >/dev/null
}
trap '[ -n "$before" ] && choose "$before"; a shell "rm -rf $DIR"' EXIT

a shell "mkdir -p $DIR; : > \"$DIR/If You Dont Understand This You Will Never Get Rich.txt\"; : > $DIR/short.txt"
check_or_abort "the setting can be read" open_choice
before=$(current); back
check_or_abort "the setting has a value" test -n "$before"

menu_open() {
    ui tap "sortChip|action_view_sort" >/dev/null 2>&1 || {
        ui tap "Weitere Optionen|More options" >/dev/null; ui tap "Anzeigen und Sortieren|View and sort" >/dev/null; }
    ui wait "Liste|List" 5 >/dev/null
}
menu_close() { local _; for _ in 1 2 3; do ui has sheetView || break; back; done; }
open_dir $DIR; ui wait short.txt 8 >/dev/null
menu_open; scroll_to "$ONLY" 6 >/dev/null
ui checked "$ONLY" || ui tap "$ONLY" >/dev/null; sleep 1; menu_close
menu_open; scroll_to "Raster|Grid" 6 >/dev/null; ui tap "Raster|Grid" >/dev/null; sleep 1; menu_close

shot() { [ -n "${SHOTS:-}" ] && screenshot "$SHOTS/grid-$1.png"; }
for i in 0 1 2; do
    check_or_abort "chosen: ${OPTS[$i]#*|}" choose "${OPTS[$i]}"
    open_dir $DIR; ui wait short.txt 8 >/dev/null; sleep 1
    names=$(screen_names); echo "$names"; shot $i
    check "the short name stays whole" grep -qx "short.txt" <<<"$names"
    long=$(grep -v '^short' <<<"$names" | head -1)
    # Android shortens the end while drawing, so the text itself stays whole there.
    case $i in
        0) check "the beginning is cut" grep -q '^….*txt$' <<<"$long" ;;
        1) check "the middle is cut" grep -q '^If.*….*txt$' <<<"$long" ;;
        2) check "the end is left to Android" grep -q '^If[^…]*$' <<<"$long" ;;
    esac
done
finish
