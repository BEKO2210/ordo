#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# A foreign VIEW may edit a shared text file, but never an own-provider or non-storage target.
# WRITES: creates and removes /storage/emulated/0/ordo-e2e-foreign-text.txt.
. "$(dirname "$0")/lib.sh" "$@"
FILE=/storage/emulated/0/ordo-e2e-foreign-text.txt
MARKER=ordoE2EforeignShared
tmp=$(mktemp -d)
cleanup() { a shell am force-stop "$PKG"; a shell "rm -f $FILE"; rm -rf "$tmp"; }
trap cleanup EXIT

printf '%s\n' "$MARKER" > "$tmp/ordo-e2e-foreign-text.txt"
a shell "rm -f $FILE"
a push "$tmp/ordo-e2e-foreign-text.txt" "$FILE" >/dev/null
launch

refused() {
    local uri=$1 name=$2
    a shell am start -W -a android.intent.action.VIEW -d "$uri" -t text/plain \
        -n "$PKG/me.zhanghai.android.files.viewer.text.TextEditorActivity" >/dev/null
    check "$name is refused with an explanation" \
        ui wait "shared storage|gemeinsamen Speicher|共享存储|共用儲存空間" 4
    check "$name does not show the editor" editor_hidden
    a shell am force-stop "$PKG"
}
editor_hidden() { ! ui has textEdit; }

refused "content://$PKG.file_provider/file%3A%2F%2F%2Fdata%2Fdata%2F$PKG%2Ffiles%2Fsecret" \
    "an own-provider URI"
refused "file:///proc/self/environ" "a proc/self path"

a shell am start -W -a android.intent.action.VIEW -d "file://$FILE" -t text/plain \
    -n "$PKG/me.zhanghai.android.files.viewer.text.TextEditorActivity" >/dev/null
check_or_abort "a foreign shared path opens in the text editor" wait_on viewer.text.TextEditorActivity 8
guard
check_or_abort "the editor shows its text field" ui wait textEdit 8
check "the shared file text is shown" ui has "$MARKER"
no_save() { ! ui has action_save; }
check "a foreign file:// opens read-only, without a save action" no_save

a shell am force-stop "$PKG"
finish
