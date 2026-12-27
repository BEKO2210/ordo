#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Regression (0.3.3): searching inside a category crashed while the search was loading. Read-only.
. "$(dirname "$0")/lib.sh" "$@"
launch
# In the new design the tile opens Ordo Music, whose menu leads on to the list.
open_category() {
    scroll_to "Audio" && ui tap "Audio" >/dev/null || return 1
    wait_on filelist.FileListActivity 4 && return 0
    ui tap "Weitere Optionen|More options" >/dev/null && ui tap "Als Liste anzeigen|Show as list" >/dev/null &&
        wait_on filelist.FileListActivity 6
}
if ! open_category; then
    fail "category list opens"; finish
fi
pass "category list opens"; guard
ui tap action_search >/dev/null; sleep 2
a shell input text zzordoe2e; sleep 5 # deliberate: the search waits for the end of typing (debounce) and then loads
check "still in the list after typing" on filelist.FileListActivity
check "search field holds the query" ui has "zzordoe2e"
back; back; back
finish
