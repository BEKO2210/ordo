#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# AI "show" and the checks around it, without the model (debug builds only): DebugAiActivity hands the command
# sheet a model answer, so the rules, the result list, the hints and the confirmations run as with the model.
# Writes (run only with run.sh --write): creates ordo-e2e-ai/ with three small files, moves one to the trash and
# removes all of it at the end (folder and its trash entries). SHOTS=<dir> also saves screenshots.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/sdcard/ordo-e2e-ai
DEBUG=me.zhanghai.android.files.ai.DebugAiActivity
shot() { [ -n "${SHOTS:-}" ] && screenshot "$SHOTS/$1.png"; return 0; }
# ask TEXT ANSWER: the sheet with this command and this model answer.
ask() {
    a shell am start -W --activity-clear-task -n "$PKG/$DEBUG" --es text "'$1'" --es answer "'$2'" >/dev/null; sleep 3; guard
}
exists() { a shell "[ -f '$DIR/$1' ]"; }
not() { ! "$@"; }
not_on() { ! on "$@"; }
not_has() { ! ui has "$1"; }
# on_screen REGEX: some text on screen contains it (a snackbar's text is long, ui.py matches whole texts).
on_screen() { a shell uiautomator dump /sdcard/ordo-e2e-ui.xml >/dev/null 2>&1; a shell cat /sdcard/ordo-e2e-ui.xml | grep -qE "$1"; }

wake
a logcat -b crash -c
a shell am force-stop "$PKG"
# A release build has no DebugAiActivity: then there is nothing to test here.
# Asked from the package flags before anything is started: on the beta build the "does not exist" answer of "am start"
# was not recognised, the suite aborted and the farm took the device out (1.0.1, 03.12.2026).
if ! is_debuggable; then
    echo "SKIP: not a debug build (no DebugAiActivity)"; exit 0
fi
a shell am start -W -n "$PKG/$DEBUG" --ez show_design false >/dev/null 2>&1
# "show", the hints and the storage questions are K+R's; injected answers run through the picked design.
a shell am start -W -n "$PKG/$DEBUG" --es design kr >/dev/null 2>&1
reset_design() { a shell am start -n "$PKG/$DEBUG" --es design "''" >/dev/null 2>&1; }
trap reset_design EXIT
a shell "rm -rf $DIR; mkdir -p $DIR && dd if=/dev/zero of=$DIR/big_ordozeig.mp4 bs=1024 count=2048 2>/dev/null &&
    dd if=/dev/zero of=$DIR/small_ordozeig.mp4 bs=1024 count=10 2>/dev/null && echo note > $DIR/keep_ordozeig.txt"

# --- show: a list in the app's own style, nothing to confirm
ask "zeig mir die ordozeig videos größer als 1 mb" \
    '{"action":"show","kinds":["video"],"larger_than":1,"size_unit":"mb","name_contains":"ordozeig"}'
check "show opens the result list" wait_on filelist.FileListActivity 8
check "the title names the kind" ui wait "Videos" 10
check "the subtitle counts and says what was understood" eventually 8 on_screen "1 (Datei|file) · (mit „ordozeig“ über 1 MB|with “ordozeig” over 1 MB)"
# Waits with fresh reads: the rows can come after the title, and `ui has` may reuse the read `ui wait` made for it.
check "the big video is listed" ui wait big_ordozeig.mp4 10
check "the small one is not" not_has small_ordozeig.mp4
shot ai-show-list
ui longtap big_ordozeig.mp4 >/dev/null 2>&1
check "long press selects as usual" ui see selectionBar
# CP-8: leave the list so its state is saved, kill the background process, then come back.
# `am task focus` restores that task. Starting Home on top would cover a list that failed to close.
# `back; back` from integrate would leave this list before the kill, so the process-death check could not run.
# The next scenario starts with --activity-clear-task, which replaces that dismissal.
a shell input keyevent KEYCODE_HOME
sleep 1
if ! a shell dumpsys activity activities | tr -d '\r' | grep -q 'filelist.FileListActivity'; then
    echo "SKIP process death: the show list left the task before the kill"
else
    a shell am kill "$PKG"
    sleep 1
    if ! a shell dumpsys activity activities | tr -d '\r' | grep -q 'filelist.FileListActivity'; then
        echo "SKIP process death: the task disappeared after am kill"
    else
        task=$(a shell dumpsys activity activities | tr -d '\r' | python3 -c '
import sys, re
for line in sys.stdin:
    if "filelist.FileListActivity" not in line:
        continue
    match = re.search(r"\bt(\d+)\b", line)
    if match:
        print(match.group(1))
        break
')
        if [ -n "$task" ] && a shell am task focus "$task" >/dev/null 2>&1; then
            sleep 3
        else
            a shell am start -n "$PKG/me.zhanghai.android.files.home.HomeActivity" >/dev/null
            sleep 3
        fi
        check "a killed show list closes instead of the start folder" not_on filelist.FileListActivity
        resumed_ok() { on home.HomeActivity || on ai.DebugAiActivity; }
        check "Ordo is back without that list" resumed_ok
    fi
fi

# --- a question never becomes a delete: the rules turn it into show
ask "kann ich die ordozeig videos löschen?" '{"action":"delete","source":"ordo-e2e-ai","kinds":["video"],"name_contains":"ordozeig"}'
check "a question shows a list instead of a delete" wait_on filelist.FileListActivity 8
check "nothing was deleted" exists big_ordozeig.mp4
back

# --- something Ordo cannot know: a hint, never a plan
ask "zeig mir dateien die ich seit einer woche nicht geöffnet habe" '{"action":"delete","source":"Download"}'
check "the hint says Ordo cannot know it" ui wait "Das kann Ordo noch nicht wissen|Ordo can’t know that yet" 6
check "the hint offers unchanged files instead" ui has "Unveränderte Dateien zeigen|Show unchanged files"
check "no confirm button" not_has confirmButton
shot ai-show-hint
ui tap messageLayout >/dev/null 2>&1
check "a tap on the hint goes back to the command field" ui see commandEdit
back

# --- storage questions and duplicates go to the existing analysis pages, without the model
ask "Was kann ich löschen, damit ich wieder Platz habe?" '{"action":"delete","source":"Download"}'
check "a storage question opens the analysis" wait_on analysis.AnalysisActivity 8
check "on its overview: what fills the phone and what can go" ui wait "Speicher analysieren|Analyse storage" 120
shot ai-show-storage
back
ask "zeig mir die größten dateien" '{"action":"none"}'
check "the largest files open the analysis" wait_on analysis.AnalysisActivity 8
check "on its largest files" ui wait "Große Dateien|Large files" 120
back
check "back leads to the analysis overview" on analysis.AnalysisActivity
back
ask "welche dateien habe ich doppelt?" '{"action":"none"}'
check "duplicates open the analysis" wait_on analysis.AnalysisActivity 8
check "on its duplicates" ui wait "Duplikate|Duplicates" 120
back; back

# Galaxy A15: a compound folder name became a filter and Android/Pictures won over Pictures.
# Stay inside the suite's tree. Never create or touch anything in Android/ or confirm the move.
a shell "mkdir -p $DIR/OrdoReisefotos $DIR/.hidden/Pictures &&
    echo a > $DIR/OrdoReisefotos/eins.jpg && echo b > $DIR/OrdoReisefotos/zwei.png &&
    echo c > $DIR/OrdoReisefotos/drei.mp4"
for design in guarded small kr; do
    a shell am start -W -n "$PKG/$DEBUG" --es design "$design" >/dev/null
    ask "Verschiebe alle Fotos aus OrdoReisefotos nach Pictures" \
        '{"action":"move","source":"OrdoReisefotos","destination":"Pictures","kinds":["image"]}'
    check "$design previews the top-level target" ui wait "Aus ordo-e2e-ai/OrdoReisefotos nach Pictures|From ordo-e2e-ai/OrdoReisefotos to Pictures" 8
    check "$design includes both pictures" on_screen "2 (Dateien|files) ·"
done

# --- delete keeps preview + confirm, and a file replaced since the preview is left alone
ask "lösche die ordozeig videos im ordner ordo-e2e-ai" \
    '{"action":"delete","source":"ordo-e2e-ai","kinds":["video"],"name_contains":"ordozeig"}'
check "delete shows the preview with a confirm button" ui wait confirmButton 8
check "nothing is deleted before the confirm" exists small_ordozeig.mp4
a shell "echo replaced >> $DIR/big_ordozeig.mp4"; sleep 1
ui tap confirmButton >/dev/null 2>&1; sleep 2
check "the note names the changed file" on_screen "seit der Vorschau geändert|changed since the preview"
shot ai-show-changed
check "the replaced file is still there" exists big_ordozeig.mp4
check "the unchanged one went to the trash" not exists small_ordozeig.mp4
trash_drop ordo-e2e-ai   # trash files are named by entry id, not by their old name
a shell "rm -rf $DIR /sdcard/ordo-e2e-ui.xml"
finish
