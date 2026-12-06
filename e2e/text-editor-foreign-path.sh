#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# A foreign VIEW may edit a shared text file, but never one in Ordo's private data directories.
# WRITES: creates and removes /storage/emulated/0/ordo-e2e-foreign-text.txt.
. "$(dirname "$0")/lib.sh" "$@"
FILE=/storage/emulated/0/ordo-e2e-foreign-text.txt
PRIVATE=/data/data/$PKG/shared_prefs/ordo-e2e-private.xml
MARKER=ordoE2EforeignShared
tmp=$(mktemp -d)
trap 'a shell am force-stop "$PKG"; a shell "rm -f $FILE"; rm -rf "$tmp"' EXIT

printf '%s\n' "$MARKER" > "$tmp/ordo-e2e-foreign-text.txt"
a shell "rm -f $FILE"
a push "$tmp/ordo-e2e-foreign-text.txt" "$FILE" >/dev/null
launch

a shell am start -W -a android.intent.action.VIEW -d "file://$PRIVATE" -t text/plain \
    -n "$PKG/me.zhanghai.android.files.viewer.text.TextEditorActivity" >/dev/null
check "a foreign private path is refused with an explanation" \
    ui wait "privaten Speicher|private storage" 4
private_text_hidden() { ! ui has textEdit && ! ui texts | grep -q ordo-e2e-private; }
check "the private file and editor are not shown" private_text_hidden
back 1

a shell am start -W -a android.intent.action.VIEW -d "file://$FILE" -t text/plain \
    -n "$PKG/me.zhanghai.android.files.viewer.text.TextEditorActivity" >/dev/null
check_or_abort "a foreign shared path opens in the text editor" wait_on viewer.text.TextEditorActivity 8
guard
ui wait textEdit 8 >/dev/null
check "the shared file text is shown" ui has "$MARKER"

a shell am force-stop "$PKG"
finish
