#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=1800
# --write: all four batch rename modes on local storage. Verify names AND contents including undo,
# double taps, rotation, blocked conflicts, companion files and a chain of occupied destinations.
# WRITES: creates /storage/emulated/0/ordo-e2e-batch and removes it at the end; rotation is put back.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0 # a dialog moves with the keyboard: no remembered tap spots
DIR=/storage/emulated/0/ordo-e2e-batch
S=$DIR/work
INVALID_ERR="Ungültiger Dateiname|Invalid file name"
EXISTS_ERR="Eine Datei mit diesem Namen existiert bereits|A file with this name already exists"
trap 'rot_restore; a shell "rm -rf $DIR"' EXIT

# Every file holds its own name; a folder holds "inner", which holds the folder's name. A rename that mixes two
# files up shows in the content, not only in the names.
SNAP='cd "$S" && for f in * .ordo-rename-*; do [ -e "$f" ] || continue; if [ -d "$f" ]; then printf "%s/\t%s\n" "$f" "$(cat "$f/inner")"; else printf "%s\t%s\n" "$f" "$(cat "$f")"; fi; done'
tree_state() { a shell "S='$S'; $SNAP" | tr -d '\r' | LC_ALL=C sort; }
state_is() { [ "$(tree_state)" = "$1" ]; }
f_is() { [ "$(a shell "cat '$S/$1'" | tr -d '\r')" = "$2" ]; }
seed() {
    local n
    for n; do
        if [[ $n == */ ]]; then a shell "mkdir -p '$S/${n%/}' && printf '%s' '${n%/}' > '$S/${n%/}/inner'"
        else a shell "printf '%s' '$n' > '$S/$n'"; fi
    done
}
# begin NAME...: a fresh folder with those entries (NAME/ is a folder), opened cold; $order is the list as shown.
begin() {
    a shell "rm -rf '$S'; mkdir -p '$S'"; seed "$@"
    before=$(tree_state)
    open_dir "$S"; ui wait nameText 10 >/dev/null || return 1
    order=$(list_order)
}
# pick NAME...: the first by long press, the others by tap; $sel is those names in list order. Each row is scrolled to
# first: a landscape phone shows about three rows.
pick() {
    local n
    sel=$(printf '%s\n' "$order" | grep -xFf <(printf '%s\n' "$@"))
    find_row "$1" && ui longtap "$1" nameText >/dev/null; sleep 1
    # find_row's swipe may start on the bar and move nothing: free_row, which swipes above it, has the last word.
    for n in "${@:2}"; do find_row "$n"; free_row "$n" && ui tap "$n" nameText >/dev/null; done
}
# The list runs on behind the selection bar: on a landscape phone a row's middle can sit on the bar, and the tap hit
# Move there (A15, 16.12.2026). free_row NAME pushes the list up, swiping only above the bar, until it is clear of it.
above_bar() {
    local top y
    top=$(ui bounds selectionBar | awk '{ print $2; exit }')
    y=$(ui bounds "$1" nameText | awk '{ print int(($2 + $4) / 2); exit }')
    [ -n "$y" ] && [ "$y" -lt "${top:-99999}" ]
}
free_row() {
    local _ x1 y1 x2 y2 top
    for _ in 1 2 3 4; do
        above_bar "$1" && return 0
        read -r x1 y1 x2 y2 < <(ui scrollbounds recyclerView); [ -n "${y2:-}" ] || return 1
        top=$(ui bounds selectionBar | awk '{ print $2; exit }')
        [ -n "$top" ] && [ "$top" -lt "$y2" ] && y2=$top
        a shell input swipe $(((x1 + x2) / 2)) $((y1 + (y2 - y1) * 3 / 4)) $(((x1 + x2) / 2)) $((y1 + (y2 - y1) / 4)) 400
        sleep 0.5
    done
    above_bar "$1"
}
pick_all() {
    sel=$order
    ui longtap nameText >/dev/null; sleep 1
    ui tap selectionMoreButton >/dev/null
    more_entry "Alles auswählen|Select all" || return 1
    ui tap "Alles auswählen|Select all" >/dev/null; sleep 1
}
open_batch() {
    ui tap selectionMoreButton >/dev/null
    more_entry "Umbenennen|Rename" || return 1
    ui tap "Umbenennen|Rename" >/dev/null
    ui wait renameAccept 6 >/dev/null || return 1
    ui wait patternEdit 4 >/dev/null || scroll_to patternEdit 4 renameList
}
# The fields share a list with the preview. From a problem row, scroll back to the form first.
form_control() {
    local i
    ui has "$1" && return 0
    for i in 1 2 3 4; do
        ui has renameTitle && break
        scroll_in down renameList || return 1
        ui has "$1" && return 0
    done
    scroll_to "$1" 5 renameList
}
tap_control() { form_control "$1" && ui tap "$1" >/dev/null; }
fill() {
    tap_control "$1" || return 1
    sleep 1 # keys sent while the keyboard still slides in are lost
    clear_field
    # In pieces: a Galaxy A15 drops keys from 250 sent at once.
    local rest=$2
    while [ -n "$rest" ]; do type_text "${rest:0:40}"; rest=${rest:40}; [ -z "$rest" ] || sleep 0.4; done
    ime_off
}
pattern() { fill patternEdit "$1"; }
preview_has() {
    scroll_to newName 5 renameList && ui texts | grep -qF "$1"
}
jump_issue() {
    ui wait renameIssues 5 >/dev/null && ui tap renameIssues >/dev/null
}
ok_tap() { ime_off; ui tap renameAccept >/dev/null; }
cancel_tap() { ime_off; ui tap renameCancel >/dev/null; }
dialog_up() { ui has renameAccept; }
# expect PATTERN: what the folder has to look like once $sel went through PATTERN: the new names of the selected
# entries plus every entry that was not selected, unchanged ("name<TAB>content").
expect() {
    local dirs=() n
    for n in $(a shell "cd '$S' && ls -p | grep / | tr -d /" | tr -d '\r'); do dirs+=("$n"); done
    {
        printf '%s\n' "$sel" | batch_expect "$1" "${dirs[@]}"
        printf '%s\n' "$before" | awk -F'\t' 'NR == FNR { s[$0] = 1; next } !(($1 ~ /\/$/ ? substr($1, 1, length($1) - 1) : $1) in s)' \
            <(printf '%s\n' "$sel") -
    } | LC_ALL=C sort
}
# stays: the dialog is still open and nothing on disk changed.
stays() { dialog_up && state_is "$before"; }
# Jump to the first red row, then check the disk.
refused() { jump_issue && ui wait "$1" 5 >/dev/null && stays; }
no_error_dialog() { ! job_error; }

check_or_abort "the test folder can be made" a shell "mkdir -p '$S'"
rot_save
launch

if [ "$(a shell getprop ro.build.version.sdk | tr -d '\r')" -lt 30 ]; then
    check_or_abort "legacy folder opens" begin a.txt b.txt
    pick a.txt b.txt; check_or_abort "numbering opens" open_batch
    pattern 'old_{n}'; exp=$(expect 'old_{n}'); ok_tap
    check "legacy numbering keeps contents" eventually 30 state_is "$exp"
    finish
    exit
fi

# --- 1. the pattern with {n}: numbers in list order, extensions kept, folder without one; umlauts and emoji in a name ---
check_or_abort "the first folder opens" begin a.txt b.png noext e.dir/ 'Ünï-😀.txt'
guard
check_or_abort "five entries are listed" test "$(wc -l <<<"$order")" = 5
pick a.txt b.png noext e.dir 'Ünï-😀.txt'
check_or_abort "Rename opens the batch dialog" open_batch
check "the title counts the items" ui see "5 Elemente umbenennen|Rename 5 items"
p=$(edit_text patternEdit)
check "the pattern starts as the default" eval '[ "$p" = "Datei_" ] || [ "$p" = "File_" ]'
# Five entries on the A15 and S21: clearing all at once used to give focus to the drag handle.
check_or_abort "the name field takes the tap" tap_control patternEdit
keyboard_up() { a shell dumpsys input_method | grep -q "mInputShown=true" && ! ime_window_hidden; }
keyboard_was_up=
if eventually 2 keyboard_up; then keyboard_was_up=yes; fi
a shell "input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; input keyevent KEYCODE_DEL; input text Test"
five_still_typing() { [ "$(edit_text patternEdit)" = Test ]; }
check "immediate typing after select all and delete reaches the same field" eventually 4 five_still_typing
if [ "$keyboard_was_up" ]; then check "typing keeps the keyboard open" keyboard_up; fi
ime_off
pattern 'Foto_{n}'
exp=$(expect 'Foto_{n}')
first=$(head -1 <<<"$sel")
first_new=$(grep -m1 $'^Foto_01' <<<"$exp" | cut -f1); first_new=${first_new%/}
check "the preview shows the first entry's new name" preview_has "$first_new"
ok_tap
check "the dialog closes" ui waitgone renameAccept 5
check "every entry has its number in list order, extension kept, content kept, folder without extension" \
    eventually 30 state_is "$exp"

# --- 2. without {n} the number is appended without a space ---
check_or_abort "the second folder opens" begin a.txt b.png c.md
pick a.txt b.png c.md; check_or_abort "Rename opens (no placeholder)" open_batch
pattern Urlaub
exp=$(expect Urlaub)
check "the preview appends the number" preview_has Urlaub01
ok_tap
check "without {n} the number is appended without a space" eventually 30 state_is "$exp"
check "no added space: Urlaub01.*" eval 'a shell "ls \"$S\"" | tr -d "\r" | grep -q "^Urlaub01\."'

# --- 3. {n} twice ---
check_or_abort "the third folder opens" begin a.txt b.png
pick a.txt b.png; check_or_abort "Rename opens ({n} twice)" open_batch
pattern 'x_{n}_y_{n}'
exp=$(expect 'x_{n}_y_{n}')
ok_tap
check "every {n} is replaced" eventually 30 state_is "$exp"

# --- 4. the default pattern, as offered ---
check_or_abort "the fourth folder opens" begin a.txt b.png c.md
pick a.txt b.png c.md; check_or_abort "Rename opens (default)" open_batch
p=$(edit_text patternEdit)
exp=$(expect "$p{n}")
ok_tap
check "OK on the default pattern numbers the files" eventually 30 state_is "$exp"

# --- 5. double extensions stay whole ---
check_or_abort "the double-extension folder opens" begin d.tar.gz e.tar.xz f.txt
pick d.tar.gz e.tar.xz f.txt; check_or_abort "Rename opens (double extension)" open_batch
pattern 'Bak_{n}'
exp=$(expect 'Bak_{n}')
ok_tap
check ".tar.gz and .tar.xz stay whole, as the single rename treats them" eventually 30 state_is "$exp"

# --- 6. refused: empty, blank, "/", Back, Cancel ---
check_or_abort "the refusal folder opens" begin a.txt b.png
pick a.txt b.png; check_or_abort "Rename opens (refusals)" open_batch
pattern ''; ok_tap; sleep 1.5
check "an empty pattern keeps the dialog open and changes nothing" stays
pattern '%s%s%s'; ok_tap; sleep 1.5
check "a blank pattern keeps the dialog open and changes nothing" stays
pattern 'a/{n}'; ok_tap
check "a pattern with a slash is refused in the dialog" refused "$INVALID_ERR"
cancel_tap
check "Cancel closes the dialog" ui waitgone renameAccept 5
check "nothing was renamed" state_is "$before"
pick a.txt b.png; check_or_abort "Rename opens again (Back)" open_batch
pattern 'zz_{n}'
for _ in 1 2 3; do dialog_up || break; back; done
check "Back closes the dialog" ui waitgone renameAccept 5
sleep 1.5
check "Back renamed nothing" state_is "$before"

# --- 7. a name that exists: unselected; then the pattern is corrected ---
check_or_abort "the collision folder opens" begin p.txt q.txt Neu_01.txt
pick p.txt q.txt; check_or_abort "Rename opens (collision)" open_batch
pattern 'Neu_{n}'; ok_tap
check "a target that is another file is refused in the dialog" refused "$EXISTS_ERR"
check "the unselected file kept its content" f_is Neu_01.txt Neu_01.txt
scroll_in down renameList
exp=$(expect 'Neu2_{n}')
pattern 'Neu2_{n}'; ok_tap
check "after the refusal a corrected pattern goes through" eventually 30 state_is "$exp"

# --- 8. a name that is another selected file's old name ---
check_or_abort "the chain folder opens" begin g_02.txt g_03.txt g_04.txt
pick g_02.txt g_03.txt g_04.txt; check_or_abort "Rename opens (chain)" open_batch
pattern 'g_{n}'
exp=$(expect 'g_{n}')
ok_tap
check "a chain keeps every original under its expected new name" eventually 30 state_is "$exp"
check "a single Undo is offered" ui wait snackbar_action 5
ui tap snackbar_action >/dev/null
check "Undo restores all originals, without staging names" eventually 30 state_is "$before"

# --- 9. a name that differs only in case from an unselected file ---
a shell "echo probe > '$DIR/ci-probe'"
ci=0; a shell "test -e '$DIR/CI-PROBE'" && ci=1
a shell "rm -f '$DIR/ci-probe'"
if [ $ci = 1 ]; then
    check_or_abort "the case folder opens" begin case_01.txt z1.txt z2.txt
    pick z1.txt z2.txt; check_or_abort "Rename opens (case)" open_batch
    pattern 'CASE_{n}'; ok_tap
    check "a name that differs only in case from an existing file is refused in the dialog" refused "$EXISTS_ERR"
    close_job_errors
    check "the refused case-only name overwrote or renamed no file" state_is "$before"
    dialog_up && cancel_tap
else
    echo "SKIP case-only collision (this card is case-sensitive)"
fi

# --- 10. names of 255 and of 256 bytes ---
check_or_abort "the long-name folder opens" begin x1.txt x2.txt
pick x1.txt x2.txt; check_or_abort "Rename opens (255 bytes)" open_batch
P249=$(printf 'p%.0s' $(seq 249))
pattern "$P249{n}"
exp=$(expect "$P249{n}")
ok_tap
check "names of 255 bytes are renamed, content kept" eventually 30 state_is "$exp"
check_or_abort "the long-name folder opens again" begin y1.txt y2.txt
pick y1.txt y2.txt; check_or_abort "Rename opens (256 bytes)" open_batch
pattern "$(printf 'n%.0s' $(seq 250)){n}"; ok_tap
check "the 256 byte name is marked" refused "Name zu lang|Name too long"
if job_error; then
    fail "names of 256 bytes are refused in the dialog (the jobs failed instead)"; close_job_errors
else
    check "names of 256 bytes are refused in the dialog" dialog_up
fi
check "the two files kept name and content" state_is "$before"
dialog_up && cancel_tap

# --- 11. the typed pattern survives a rotation ---
check_or_abort "the rotation folder opens" begin r1.txt r2.txt
pick r1.txt r2.txt; check_or_abort "Rename opens (rotation)" open_batch
pattern 'Rot_{n}'
read -r w0 _ < <(screen_size)
rotate_other
read -r w1 _ < <(screen_size)
check "the screen rotated" test "$w0" != "$w1"
ime_off
check "the dialog is still open after the rotation" form_control patternEdit
check "the typed pattern survived the rotation" test "$(edit_text patternEdit)" = 'Rot_{n}'
check "the preview follows the pattern after the rotation" preview_has Rot_01
rotate_back
ime_off
form_control patternEdit
check "the typed pattern survived rotating back" test "$(edit_text patternEdit)" = 'Rot_{n}'
exp=$(expect 'Rot_{n}')
ok_tap
check "the files are renamed after the rotation" eventually 30 state_is "$exp"

# --- 12. OK at the same instant twice ---
check_or_abort "the double-tap folder opens" begin d1.txt d2.txt
pick d1.txt d2.txt; check_or_abort "Rename opens (double tap)" open_batch
pattern 'Dbl_{n}'; ime_off
exp=$(expect 'Dbl_{n}')
double_tap renameAccept
sleep 3 # deliberate: a second round of jobs would fail and show its errors by now
check "a double tap on Rename renamed the files once" state_is "$exp"
check "a double tap on Rename shows no error" no_error_dialog
close_job_errors

# --- 13. 105 files: three digits ---
check_or_abort "the many-files folder is made" a shell "rm -rf '$S'; mkdir -p '$S'; cd '$S' && for i in \$(seq 1 105); do n=f\$(printf %03d \$i).txt; printf '%s' \$n > \$n; done"
open_dir "$S"
check_or_abort "the many-files folder opens" ui wait nameText 10
check_or_abort "all entries are selected" pick_all
check_or_abort "Rename opens (105)" open_batch
check "the title counts 105" ui see "105 Elemente umbenennen|Rename 105 items"
pattern 'm_{n}'; ok_tap
want_names=$(printf 'm_%03d.txt\n' $(seq 1 105))
want_content=$(printf 'f%03d.txt\n' $(seq 1 105))
check "105 files are named m_001.txt … m_105.txt" \
    eventually 90 eval '[ "$(a shell "ls \"$S\"" | tr -d "\r")" = "$want_names" ]'
check "no content was lost or doubled: every old name is still the content of one file" \
    eval '[ "$(a shell "cd \"$S\" && for f in *; do cat \$f; echo; done" | tr -d "\r" | LC_ALL=C sort)" = "$want_content" ]'

# --- 14. start number, place and padding ---
check_or_abort "number folder opens" begin a.txt b.txt
pick b.txt a.txt; check_or_abort "number controls open" open_batch
pattern S04E; tap_control startPlus; tap_control digitsPlus; tap_control frontButton
ok_tap
check "number first, from 002, in displayed order" eventually 30 state_is "$(printf '002S04E.txt\t%s\n003S04E.txt\t%s' "$(head -1 <<<"$sel")" "$(tail -1 <<<"$sel")")"

# --- 15. extension with and without dot, collision in the selection ---
for ending in md .md; do
    check_or_abort "extension folder opens" begin a.txt b.rtf
    pick a.txt b.rtf; check_or_abort "extensions open" open_batch
    tap_control modeExtension; pattern "$ending"; ok_tap
    check "only the extension changes ($ending)" eventually 30 state_is $'a.md\ta.txt\nb.md\tb.rtf'
done
check_or_abort "duplicate folder opens" begin a.txt a.rtf
pick a.txt a.rtf; check_or_abort "duplicate check opens" open_batch
tap_control modeExtension; pattern md; ok_tap
check "two equal names block the whole batch" refused "Name doppelt|Duplicate name"
cancel_tap

# --- 16. prefix and suffix before the extension. The unselected subtitle follows. ---
check_or_abort "subtitle folder opens" begin a.mkv b.mkv a.de.srt
pick a.mkv b.mkv; check_or_abort "add text opens" open_batch
tap_control modeAdd; pattern TV; fill otherEdit Z; ok_tap
check "both texts and the subtitle are in place" eventually 30 state_is $'TVaZ.de.srt\ta.de.srt\nTVaZ.mkv\ta.mkv\nTVbZ.mkv\tb.mkv'

# --- 17. empty replacement, case switch and an unchanged row ---
for sensitive in no yes; do
    check_or_abort "replacement folder opens" begin aOLD.txt bold.txt c.txt
    pick aOLD.txt bold.txt c.txt; check_or_abort "replace opens" open_batch
    tap_control modeReplace; pattern old
    if [ "$sensitive" = yes ]; then
        tap_control matchCase
        exp=$'aOLD.txt\taOLD.txt\nb.txt\tbold.txt\nc.txt\tc.txt'
    else
        exp=$'a.txt\taOLD.txt\nb.txt\tbold.txt\nc.txt\tc.txt'
    fi
    ok_tap
    check "empty replacement (case sensitive $sensitive)" eventually 30 state_is "$exp"
done

# --- 18. Only the middle changes. A tap reveals the full name on a narrow phone. ---
long_stem="$(printf 'Berlin%.0s' $(seq 18))"
long_tail="$(printf 'Reise%.0s' $(seq 20)).mkv"
old="${long_stem}Sommer${long_tail}"
new="${long_stem}Winter${long_tail}"
check_or_abort "long file and unrelated file open" begin "$old" a.txt
check_or_abort "both visible files are selected" pick_all
check_or_abort "replace opens for a long name" open_batch
tap_control modeReplace; pattern Sommer; fill otherEdit Winter
visible_change() { ui texts | cut -d'|' -f1 | grep -qF "$1"; }
check_or_abort "the preview row is reachable" scroll_to newName 5 renameList
check "the preview keeps the replacement visible" visible_change Winter
if ! visible_change "$new"; then ui tap newName >/dev/null; fi
check "the entire long name is available before rename" eventually 5 visible_change "$new"
ok_tap
check "no ellipsis or temporary name ends up on disk" eventually 30 state_is "$(printf '%s\t%s\na.txt\ta.txt\n' "$new" "$old" | LC_ALL=C sort)"
check_or_abort "one undo is offered for the long name" ui wait snackbar_action 5
ui tap snackbar_action >/dev/null
check "undo restores the long name including its contents" eventually 30 state_is "$before"

finish
