#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Ordo Text on its page (viewer/text/TextEditorPage.kt), WRITES: creates and removes /storage/emulated/0/ordo-e2e-text.
# What is typed with the device's keyboard arrives in the file and nothing else changes, byte for byte: mixed line endings, a
# byte order mark, umlauts, no last line break. Then find and replace, undo, going to a line, a new line in a file with CRLF,
# line numbers and wrapping, the phone turned and the process ended with unsaved text, HTML in a file, a file of nearly 1 MB, and
# the preview of a Markdown file.
. "$(dirname "$0")/lib.sh" "$@"
# A name of its own per run: Ordo keeps unsaved text of an aborted run and would rightly ask about it.
DIR=/storage/emulated/0/ordo-e2e-text-$$
EDITOR=viewer.text.TextEditorActivity
MORE="pdf_more|pdfMoreButton"
FIND="Suchen|Find"
# Digits: a keyboard corrects words, "ordoE2Eword" became "OrdoE2E wird" (Samsung, 29.12.2026).
WORD=7351946
tmp=$(mktemp -d)
trap 'rot_restore; a shell am force-stop "$PKG"; a shell "rm -rf $DIR"; rm -rf "$tmp"' EXIT

python3 - "$tmp" <<'PY'
import sys
def write(name, data): open(f"{sys.argv[1]}/{name}", "wb").write(data)
write("Kartenspiel.kt", b"fun main() = println(1)\n")
write("mixed.txt", "﻿eins\r\nzwei Grüße\ndrei\rvier foo foo\r\nEnde ohne Umbruch".encode())
write("crlf.txt", b"one\r\ntwo\r\nthree\r\n" + b"more\r\n" * 40)
write("html.txt", b"<h1>big</h1><img src=x onerror=alert(1)><script>document.title='owned'</script>\r\n</pre>ordoE2Emarker\r\n")
write("notes.md", b"# ordoE2E Titel\r\n\r\n![ordoE2Efern](https://example.org/a.png)\r\n\r\n[ordoE2Elink](https://example.org/ordo-e2e)\r\n\r\n"
    b"- [ ] ordoE2Eaufgabe\r\n- [x] fertig\r\n" + b"\r\nAbsatz\r\n" * 60)
write("large.txt", "".join(f"Zeile {i:05d} mit etwas Text äöü\r\n" for i in range(26000)).encode())
PY
a shell "rm -rf $DIR; mkdir -p $DIR"
for f in mixed.txt crlf.txt html.txt large.txt notes.md Kartenspiel.kt; do push_checked "$tmp/$f" "$DIR/$f" || exit 1; done

wake; grant; a logcat -b crash -c; rot_save
open_text() {
    open_dir "$DIR"; ui wait "$1" 10 >/dev/null; ui tap "$1" nameText >/dev/null
    check_or_abort "$1 opens" wait_on $EDITOR 8
    check_or_abort "$1 is shown" ui wait textEdit 15
}
menu() {
    local target="$1"
    if [ "$target" = "$FIND" ] && ui tap action_find >/dev/null 2>&1; then sleep 0.7; return; fi
    if [ "$target" = "Gehe zu Zeile|Go to line" ] && ui tap action_go_to_line >/dev/null 2>&1; then sleep 0.7; return; fi
    ui tap "$MORE" >/dev/null; sleep 0.7
    if [ "$target" = "Speichern|Save" ]; then
        if ! ui has "Bearbeiten|Edit"; then swipe_up; fi
        ui tap "Bearbeiten|Edit" >/dev/null; sleep 0.7
    elif ! ui has "$target"; then swipe_up; fi
    ui tap "$target" >/dev/null; sleep 0.7
    if ui has "Schreiben|Writing"; then back 1; fi
}
# Both the header and the formatting bar can say More. Tap the button in the formatting bar.
format_more() {
    local left top right bottom x1 y1 x2 y2
    read -r left top right bottom < <(ui bounds toolBar | head -1) || return 1
    while read -r x1 y1 x2 y2; do
        if (( y1 >= top && y2 <= bottom && x1 >= left && x2 <= right )); then
            a shell input tap "$(((x1 + x2) / 2))" "$(((y1 + y2) / 2))"
            return
        fi
    done < <(ui bounds "Mehr|More")
    return 1
}
# Save is a button once there is something to save, else an entry of the menu (new design); a keyboard covers neither, and a
# Back for one that is not there brings up the question about unsaved text (S21, 29.12.2026).
save() { ui tap action_save >/dev/null 2>&1 || menu "Speichern|Save"; sleep 3; guard; }
# The keyboard goes with back, and only it: the question about unsaved text must not come up (Tab S9 Ultra, 29.12.2026).
question() { ui has "Verwerfen|Discard"; }
text_has() { ui texts | tr '\n' ' ' | grep -qF -- "$1"; }
# same FILE EXPRESSION: what is on the device now (got) is what the expression makes of the first bytes (b).
same() {
    "$ADB" -s "$SERIAL" exec-out cat "$DIR/$1" < /dev/null > "$tmp/got"
    python3 -c 'import sys
b = open(sys.argv[1], "rb").read(); got = open(sys.argv[2], "rb").read()
ok = eval(sys.argv[3])
if not ok:
    i = next((i for i, (x, y) in enumerate(zip(b, got)) if x != y), min(len(b), len(got)))
    print(f"INFO {len(b)} bytes before, {len(got)} now; first change at {i}: {b[i:i+30]!r} is {got[i:i+30]!r}")
sys.exit(not ok)' "$tmp/$1" "$tmp/got" "$2"
}

# A15: tapping Kotlin in the file list used to open Android's chooser.
open_text Kartenspiel.kt
open_text mixed.txt
# In a plain field "Find and replace" is not offered.
if ! ui has action_find; then
    ui tap "$MORE" >/dev/null; sleep 0.7
    if ! ui has "Schreiben|Writing"; then
        back
        echo "SKIP Ordo Text: no usable WebView (Chromium 80 or newer), the plain field is used"; finish
    fi
    back; sleep 0.5; guard
fi
ui tap textEdit >/dev/null; sleep 1.5; guard
type_text "$WORD"; sleep 1
# A description alone also matches "ui has". The word must be on the button.
save_label() { ui texts | grep -iE '^(Speichern|Save)\|action_save\|' >/dev/null; }
check "Save has a visible label" save_label
KEYBOARD=
if a shell dumpsys input_method | grep -q "mInputShown=true"; then
    KEYBOARD=yes
    a shell input keyevent KEYCODE_BACK; sleep 1.5
    no_question() { ! question; }
    check "back closes the keyboard and asks nothing" no_question
    check "the keyboard is gone" ime_window_hidden
    question && ui tap "Weiter bearbeiten|Keep editing" >/dev/null
else
    echo "SKIP back and the keyboard: no keyboard on the screen"
fi
a shell input keyevent KEYCODE_BACK; sleep 1.5
check "the next back asks about the unsaved text" question
ui tap "Weiter bearbeiten|Keep editing" >/dev/null; sleep 0.7
save
check "a word typed is saved, and nothing else has changed" same mixed.txt \
    "got.count(b'$WORD') == 1 and got.replace(b'$WORD', b'') == b"
# The keyboard may have typed in several steps: undo until nothing is left to undo.
# On a phone it is behind "More", on a tablet in the bar itself; both come with the cursor.
ui tap textEdit >/dev/null; sleep 1.5
ui has "Rückgängig|Undo" || { format_more; sleep 1; }
for _ in 1 2 3; do ui disabled "Rückgängig|Undo" || ui tap "Rückgängig|Undo" >/dev/null; sleep 0.5; done
ui has toolPanel && { back; sleep 0.7; }
save
check "undo and save bring back the first bytes" same mixed.txt "got == b"

menu "$FIND"
check_or_abort "the find bar opens" ui wait findEdit 5
type_text foo; sleep 1.5
check "the matches are counted" text_has "/2|findCountText"
ime_off
ui tap findReplaceButton >/dev/null; sleep 0.7
ui tap replaceEdit >/dev/null; sleep 0.7; type_text bar; sleep 0.7; ime_off
ui tap replaceAllButton >/dev/null; sleep 1; save
check "replace all changes the two words and no line ending" same mixed.txt "got == b.replace(b'foo', b'bar')"
back; sleep 0.7
no_bar() { ! ui has findEdit; }
check "back closes the find bar" no_bar
check "and not the editor" on $EDITOR

open_text crlf.txt
menu "Gehe zu Zeile|Go to line"
# Confirmed with Enter: a floating keyboard covers the button of the dialog.
clear_field; type_text 2; a shell input keyevent KEYCODE_ENTER; sleep 1.5; guard
if [ -n "$KEYBOARD" ]; then
    on_screen() { ! ime_window_hidden; }
    check "after going to a line the keyboard is there to write on" on_screen
fi
type_text "$WORD"; a shell input keyevent KEYCODE_ENTER; sleep 1; save
AFTER="b.replace(b'two', b'$WORD\\r\\ntwo', 1)"
check "line 2 is written on, and the new line ends like the others" same crlf.txt "got == $AFTER"

type_text 88888; sleep 1
unsaved() { ui has "Nicht gespeichert|Not saved" || ui has "*crlf.txt"; }
check "typed text is marked as unsaved" unsaved
rotate_other
check "the text is there after the phone was turned" eventually 15 text_has "$WORD"
rotate_back; ui wait textEdit 15 >/dev/null
check "and it is still marked as unsaved" unsaved
# Another app in front, Ordo ended behind it, then back to the very same task: the launcher's icon opens another one.
TASK=$(a shell dumpsys activity activities | tr -d '\r' | grep -m1 -oE "topResumedActivity=.* t[0-9]+" | grep -oE "[0-9]+$")
a shell am start -W -f 0x10008000 -a android.settings.SETTINGS >/dev/null; sleep 2
a shell am kill "$PKG"; sleep 1
if [ -n "$(a shell pidof "$PKG" | tr -d '\r')" ]; then
    echo "SKIP process death: Android kept the process"
else
    # Behind the settings lies the task that was in front before them; "am task focus" where Android has it.
    a shell am task focus "${TASK:-0}" >/dev/null 2>&1
    wait_on $EDITOR 3 || a shell input keyevent KEYCODE_BACK
    if wait_on $EDITOR 6; then
        ui wait textEdit 15 >/dev/null
        check "unsaved text is there after the process ended" unsaved
        save
        check "and is saved with the right line endings" same crlf.txt "got.count(b'88888') == 1 and got.replace(b'88888', b'') == $AFTER"
    else
        echo "SKIP process death: the task did not come back"
    fi
fi

a shell input keyevent KEYCODE_HOME; sleep 1
open_text html.txt
check "HTML in a file is text" text_has "ordoE2Emarker"
check "with its tags" text_has "<h1>big</h1>"
# #612: a tap offers the browser. Choose Ordo Text explicitly to see the source.
# One file in the folder so the same menu button is used in the tablet grid.
a shell "mkdir -p $DIR/web"
push_checked "$tmp/html.txt" "$DIR/web/page.html" || exit 1
open_html_with() {
    open_dir "$DIR/web"
    ui wait page.html 10 >/dev/null && mv_row_menu page.html && ui tap "Öffnen mit|Open with"
}
check_or_abort "HTML offers Open with" open_html_with
check_or_abort "the app chooser opens" eventually 10 sheet_open
check_or_abort "Ordo Text is offered for HTML" pick_own "Ordo Text" open_html_with
check_or_abort "the editor opens" wait_on "$EDITOR" 10
check_or_abort "the HTML file loads" ui wait textEdit 15
check "HTML opens as source" text_has "ordoE2Emarker"
check "the tags are visible" text_has "<h1>big</h1>"

open_text large.txt
menu "Gehe zu Zeile|Go to line"
clear_field; type_text 20000; a shell input keyevent KEYCODE_ENTER; sleep 2; guard
type_text "$WORD"; sleep 1; save
AFTER="b.replace(b'Zeile 19999 ', b'${WORD}Zeile 19999 ', 1)"
check "a file of nearly 1 MB keeps every byte but the word" eventually 10 same large.txt "got == $AFTER"
ui tap textEdit >/dev/null; sleep 1.5
check "the tools are there while one writes" format_more
sleep 1; guard
check "all of them are in the panel" ui has toolPanel
back; sleep 0.7
no_panel() { ! ui has toolPanel; }
check "back closes the panel" no_panel
check "and not the editor, where the panel was" on $EDITOR
for entry in "Zeilennummern|Line numbers" "Zeilen umbrechen|Wrap lines"; do
    menu "$entry"
    check "${entry#*|} changed: the text is still shown" ui wait textEdit 5
    menu "$entry"
done
save
check "neither changes the file" same large.txt "got == $AFTER"

# Markdown: the preview reads, a tap on a task changes one character, and what a stranger's file asks for is not done.
a shell input keyevent KEYCODE_HOME; sleep 1
open_text notes.md
check "the editor shows that the file is saved" ui has "Gespeichert|Saved"
ui tap "Formatiert|Formatted" >/dev/null; sleep 2; guard
no_tools() { ! ui has toolBar; }
check "nothing to write with where nothing is written" no_tools
check "the formatted view shows the heading without its sign" ui has "ordoE2E Titel"
check "a picture of the web is only its description" text_has "ordoE2Efern"
ui tap "ordoE2Eaufgabe" >/dev/null; sleep 1.5; guard
check "a task ticked in the formatted view is a change" ui has "Nicht gespeichert|Not saved|*notes.md"
ui tap "ordoE2Elink" >/dev/null; sleep 1.5; guard
check "a link shows its true address before anything opens" ui has "https://example.org/ordo-e2e"
ui tap button2 >/dev/null; sleep 1
ui tap textViewButton >/dev/null; sleep 1.5; guard
check "back at the text" ui has textEdit
save
check "ticking a task changed one character" same notes.md "got == b.replace(b'[ ] ordoE2Eaufgabe', b'[x] ordoE2Eaufgabe')"
# A15: text scrolled right up to the view switch. On wide screens the switch shares the title bar with More.
space_below_switch() {
    local switch_top bottom top menu_bottom
    read -r _ switch_top _ bottom < <(ui bounds textViewButton | head -1) || return 1
    read -r _ top _ _ < <(ui bounds textEdit | head -1) || return 1
    [ "$top" -gt "$bottom" ] && return 0
    read -r _ _ _ menu_bottom < <(ui bounds "$MORE" | head -1) || return 1
    [ "$switch_top" -lt "$menu_bottom" ] && [ "$top" -eq "$bottom" ]
}
swipe_up
check "the scrolled text stays below the switch" space_below_switch
finish
