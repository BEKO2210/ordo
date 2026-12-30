#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# --write: link files (#617). "+" > "Link": the target is picked by browsing, a file by a tap and a
# folder by the bar below; the file holds two lines and its target stays as it was; a tap opens the target, and back from
# a linked folder leads to the folder of the link; a target that is gone is said and can be chosen anew; a link into
# Ordo's own storage opens nothing, one to a file for another app asks first. WRITES: creates /storage/emulated/0/ordo-e2e-link and removes it at the end.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0 # a dialog moves with the keyboard: no remembered tap spots
DIR=/storage/emulated/0/ordo-e2e-link
NEW_LINK="Verweis|Link"
GONE="Ziel nicht gefunden|Target not found"
CONFIRM="Diese Datei öffnen?|Open this file?"
BROKEN="Verweis lässt sich nicht öffnen|Link cannot be opened"
trap 'a shell "rm -rf $DIR"' EXIT

line() { a shell "sed -n $2p '$DIR/$1'" | tr -d '\r'; }
leads_to() { [ "$(line "$1" 1)" = "ordo-link 1" ] && [ "$(line "$1" 2)" = "file://$DIR/$2" ]; }
f_is() { [ "$(a shell "cat '$DIR/$1'" | tr -d '\r')" = "$2" ]; }
# new_link: "+", the entry, and the picker is there with its bar.
new_link() {
    ui tap sd_main_fab >/dev/null; ui wait "$NEW_LINK" 5 >/dev/null || return 1
    ui tap "$NEW_LINK" >/dev/null; ui wait action_open 8 >/dev/null
}
name_and_ok() { ui wait nameEdit 6 >/dev/null || return 1; sleep 1; ime_off; ui tap button1 >/dev/null; }

a shell "rm -rf '$DIR'; mkdir -p '$DIR/sub'; printf payload > '$DIR/note.txt'; printf other > '$DIR/other.txt'; echo x > '$DIR/sub/inner.txt'"
check_or_abort "the test files are on disk" f_is note.txt payload
launch
open_dir "$DIR"
check_or_abort "the test folder opens" ui see note.txt nameText
guard

check_or_abort "\"+\" offers the link and opens the picker" new_link
ui tap note.txt nameText >/dev/null
check_or_abort "the proposed name is taken with OK" name_and_ok
check "the link holds the address of the file" eventually 10 leads_to note.txt.ordolink note.txt
check "the target is untouched" f_is note.txt payload
check "the list shows the link" ui see note.txt.ordolink nameText
ui tap note.txt.ordolink nameText >/dev/null
check "a tap opens the file it leads to" eventually 8 ui see payload textEdit
back 2

check_or_abort "the picker opens again" new_link
ui tap sub nameText >/dev/null
check_or_abort "the folder opens in the picker" ui see inner.txt nameText
ui tap action_open >/dev/null
check_or_abort "the open folder is taken" name_and_ok
check "the link holds the address of the folder" eventually 10 leads_to sub.ordolink sub
ui tap sub.ordolink nameText >/dev/null
check "a tap opens the folder it leads to" ui see inner.txt nameText
back 2
check "one back leads to the folder of the link" ui see sub.ordolink nameText

a shell "mv '$DIR/note.txt' '$DIR/sub/moved.txt'"
ui tap note.txt.ordolink nameText >/dev/null
check "a target that is gone is said" ui wait "$GONE" 8
ui tap button1 >/dev/null
check_or_abort "a new one can be picked" ui wait action_open 8
ui tap other.txt nameText >/dev/null
check "the link leads to the new target" eventually 10 leads_to note.txt.ordolink other.txt
check "the new target is untouched" f_is other.txt other

a shell "printf 'ordo-link 1\nfile:///data/data/$PKG/shared_prefs\n' > '$DIR/evil.ordolink'"
check_or_abort "the foreign link is listed" ui see evil.ordolink nameText
ui tap evil.ordolink nameText >/dev/null
check "a link into Ordo's own storage is refused" ui wait "$BROKEN" 8
ui tap button1 >/dev/null
check "and nothing was opened" on filelist.FileListActivity

a shell "printf x > '$DIR/data.xyz'; printf 'ordo-link 1\nfile://$DIR/data.xyz\n' > '$DIR/other-app.ordolink'"
check_or_abort "the link to a file for another app is listed" ui see other-app.ordolink nameText
ui tap other-app.ordolink nameText >/dev/null
check "a file for another app is named first" ui wait "$CONFIRM" 8
ui tap button2 >/dev/null
check "Cancel opens nothing" on filelist.FileListActivity
finish
