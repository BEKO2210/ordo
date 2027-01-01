#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: timeout=900
# Ordo Text as an app of its own, WRITES: creates /storage/emulated/0/Documents/ordo-e2e-textapp with a note, a program, a log and
# a hidden note, and removes it again.
# Starts Ordo Text through its icon: every text of the folder is listed, the hidden one is not; the kinds and the folders sort them;
# the search finds a word inside a text; a text opens on a card of its own, a second one beside it, and the first one again on the
# card it has; unsaved text stays under "Not saved" when its card is closed, comes back with the text and is thrown away; what was
# saved is listed as last edited with its line; the plus asks for folder and name; Back and Home lead to Ordo Text, Open Ordo to Ordo.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/Documents/ordo-e2e-textapp
WORD=5318008
EDITOR=viewer.text.TextEditorActivity
tmp=$(mktemp -d)
FILES="e2e-notiz.md e2e-programm.kt e2e-geraet.log .e2e-geheim.txt e2e-neu.txt e2e-long.txt"
scan() { a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$1" >/dev/null 2>&1; }
cleanup() {
    [ "${hidden0:-off}" = on ] && hidden_files on
    a shell am force-stop "$PKG"
    # Only if it is on by now: the switch turns to the other side.
    [ -n "${SWITCHED_ON:-}" ] && [ -n "$(text_alias)" ] && text_switch
    a shell "rm -rf $DIR"; local f; for f in $FILES; do scan "$DIR/$f"; done
    rm -rf "$tmp"
}
trap cleanup EXIT
printf 'eins\nzwei ordoE2Einnen\ndrei\n' > "$tmp/e2e-notiz.md"
printf 'fun main() = println(1)\n' > "$tmp/e2e-programm.kt"
printf 'ok\n' > "$tmp/e2e-geraet.log"
printf 'geheim ordoE2Einnen\n' > "$tmp/.e2e-geheim.txt"
a shell "rm -rf $DIR; mkdir -p $DIR"
for f in e2e-notiz.md e2e-programm.kt e2e-geraet.log .e2e-geheim.txt; do push_checked "$tmp/$f" "$DIR/$f" || exit 3; scan "$DIR/$f"; done
wake; grant; a logcat -b crash -c
hidden0=$(hidden_files) || { fail "whether hidden files are shown can be read"; exit 1; }
hidden_files off
a shell am force-stop "$PKG"

# The first page is not exported: it is started through its launcher alias, which exists only while the icon is on.
text_alias() {
    a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" |
        tr -d '\r' | grep -o "[^ ]*launcher\.Text[A-Za-z]*" | head -1
}
text_switch() {
    a shell am start -W -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null; guard
    ui tap "Eingebaute Apps|Built-in apps" >/dev/null; ui wait "Ordo Musik|Ordo Music" 8 >/dev/null; guard
    local before; before=$(text_alias)
    for _ in 1 2 3 4; do ui has "Ordo Text" title && break; swipe_up; done
    ui tap "Ordo Text" title >/dev/null
    local end=$((SECONDS + 8)); while [ "$(text_alias)" = "$before" ] && [ $SECONDS -lt $end ]; do sleep 0.5; done
    a shell am force-stop "$PKG"
}
TEXT=$(text_alias)
if [ -z "$TEXT" ]; then
    SWITCHED_ON=1; text_switch; TEXT=$(text_alias)
    check_or_abort "Ordo Text is switched on in Settings" test -n "$TEXT"
fi
HOME_PAGE=launcher.${TEXT##*launcher.}
start() { a shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$TEXT" >/dev/null; }
on_home() { on "$HOME_PAGE" || on viewer.text.home.TextLauncherActivity; }
begin=$(date +%s%3N); start
check_or_abort "Ordo Text opens its first page" eventually 8 on_home
guard
# In a full phone the new files are the newest texts: they stand at the top.
eventually 15 ui has "Alle Texte.*|All texts.*|e2e-notiz.md" >/dev/null
check_or_abort "the note is listed" scroll_to e2e-notiz.md 6
echo "INFO the texts of this phone were listed after $(($(date +%s%3N) - begin)) ms, screen reading included"
not_listed() { ! ui has "$1"; }
check "a hidden text is not" not_listed .e2e-geheim.txt

kind() { ui tap "$1" >/dev/null; sleep 1; guard; }
swipe_up
check "folders stay in sight after scrolling" ui has "Ordner|Folders"
check "so does the first filter" ui has "Alle|All"
check "Code stays in sight" ui has Code
check "Notes stays in sight" ui has "Notizen|Notes"
check "no separate filter for logs" not_listed "Protokolle|Logs"
ui tap pdf_more >/dev/null; sleep 1
check "the library has appearance and sort" eval 'ui has "Aussehen|Appearance" && ui has "Sortieren|Sort"'
check_or_abort "switch to list" ui tap "Liste|List"
sleep 1
ui tap pdf_more >/dev/null; sleep 1
check_or_abort "switch to grid" ui tap "Raster|Grid"
sleep 1
kind Code
check "Code includes logs" ui has e2e-geraet.log
check "and programs" ui has e2e-programm.kt
check "but no notes" not_listed e2e-notiz.md
kind "Notizen|Notes"
check "Notes includes Markdown" ui has e2e-notiz.md
check "but no logs" not_listed e2e-geraet.log
kind "Alle|All"

ui tap action_search >/dev/null; sleep 1
type_text ordoE2Einnen; sleep 1
check "a word inside a text finds it" eventually 60 ui has e2e-notiz.md
check "the others are not found" not_listed e2e-programm.kt
check "nor the hidden one that has the word" not_listed .e2e-geheim.txt
ime_off
# Back closes the search, unless it only took the keyboard away. Without the search it would leave the app (Tab S9 Ultra, 30.12.2026).
for _ in 1 2 3; do ui has search_src_text || break; back; sleep 1; done
# Unsaved texts of earlier runs stand above it.
check_or_abort "the list is back after the search" scroll_to e2e-programm.kt 6

open_row() {
    scroll_to "$1" 4 && ui tap "$1" nameText >/dev/null
    check_or_abort "$1 opens" eventually 8 on $EDITOR
    ui wait textEdit 15 >/dev/null
    guard
}
open_row e2e-notiz.md
ui tap textEdit >/dev/null; sleep 1.5; type_text "$WORD"; sleep 1
unsaved() { ui has "Nicht gespeichert|Not saved|*e2e-notiz.md"; }
check "typed text is unsaved" unsaved
ime_off
ui tap "pdf_more|pdfMoreButton" >/dev/null; sleep 0.7
if ! ui has "Ordo öffnen|Open Ordo"; then swipe_up; fi
check "the editor offers Open Ordo too" ui has "Ordo öffnen|Open Ordo"
check_or_abort "the editor has Home" ui tap "Text-Start|Text home"
check "Home leads to Ordo Text while the document stays open" eventually 6 on_home
check "it says that the text is not saved" eventually 8 ui has "Nicht gespeichert|Not saved"
open_row e2e-programm.kt
check "a second text is open beside it" ui has "e2e-programm.kt|*e2e-programm.kt"
back; sleep 1.5
check "back leads to the first page" eventually 6 on_home
open_row e2e-notiz.md
check "the first one is on its card as it was left" unsaved
# Its card and its process end: the text is kept.
start; sleep 1.5; a shell am force-stop "$PKG"; start
check "unsaved text is listed after everything was closed" eventually 10 ui has "Nicht gespeichert|Not saved"
open_row e2e-notiz.md
check "and comes back with its file" unsaved
on_disk() { [ "$(a shell "grep -c '$1' $DIR/$2" | tr -d '\r')" = "$3" ]; }
check "the file itself has not changed" on_disk "$WORD" e2e-notiz.md 0
ui tap action_save >/dev/null
check "saved, it is in the file" eventually 8 on_disk "$WORD" e2e-notiz.md 1
back; sleep 1.5
check "the text is listed as last edited" eventually 8 ui has "Weiterschreiben|Continue writing"
# Texts that this phone keeps from elsewhere may stand under "Not saved": only this one must not.
kept_as_unsaved() {
    ui texts | cut -d'|' -f1 | awk '/^(Nicht gespeichert|Not saved)$/ { on = 1; next } /^(Zuletzt bearbeitet|Last edited|Alle Texte|All texts)/ { on = 0 } on' |
        grep -Fxq "$1"
}
check "and not as unsaved" eval '! kept_as_unsaved e2e-notiz.md'

ui tap newButton >/dev/null; sleep 1; guard
check "new offers a list and code" eval 'ui has "Liste|List" && ui has Code'
check_or_abort "start a note" ui tap "Notiz|Note"
sleep 1.5; guard
check_or_abort "a new text asks for folder and name" ui wait action_create 8
# There back goes up folder by folder first (Tab S9 Ultra, 30.12.2026).
for _ in 1 2 3 4 5 6; do back; sleep 1; on_home && break; done
check "leaving that leads back" eventually 6 on_home
ui tap "pdf_more|pdfMoreButton" >/dev/null; sleep 0.7
if ! ui has "Ordo öffnen|Open Ordo"; then swipe_up; fi
check "the first page has no ambiguous Home item" not_listed "Startseite|Home"
check_or_abort "the menu leads to Ordo" ui tap "Ordo öffnen|Open Ordo"
check "and Ordo opens" eventually 8 on home.HomeActivity

# One 16 MiB line. The final marker must be reachable without exposing an editable field.
python3 - "$tmp/e2e-long.txt" <<'PYTEXT'
import sys
with open(sys.argv[1], "wb") as stream:
    for _ in range(2047):
        stream.write(b"a" * 8192)
    stream.write(b"a" * 8184 + b"END24186")
PYTEXT
push_checked "$tmp/e2e-long.txt" "$DIR/e2e-long.txt" || exit 3
scan "$DIR/e2e-long.txt"
before=$(a shell md5sum "$DIR/e2e-long.txt")
a shell am force-stop "$PKG"; start
eventually 15 ui has "Alle Texte.*|All texts.*" >/dev/null
check_or_abort "large text appears in Ordo Text" scroll_to e2e-long.txt 6
ui tap e2e-long.txt nameText >/dev/null
check_or_abort "16 MiB opens read-only" ui wait readOnlyHint 20
check "no save action or editor" eval '! ui has action_save && ! ui has textEdit'
ui tap action_find >/dev/null
check_or_abort "find opens in reader" ui wait findEdit 5
type_text 24186
ime_off
check "one hit in the last block" eventually 20 ui has "1/1"
at_end() { ui texts | grep -q END24186; }
check "search scrolls to the end of the line" eventually 8 at_end
ui tap findCloseButton >/dev/null; back; sleep 1
check "large text unchanged" test "$before" = "$(a shell md5sum "$DIR/e2e-long.txt")"
finish
