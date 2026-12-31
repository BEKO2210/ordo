#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# The home screen's top bar (0.5.0), one row: side menu, search, assistant, more. Every control does its job and
# back returns to the home screen. Switches "show quick access" over and back again; otherwise read-only.
. "$(dirname "$0")/lib.sh" "$@"
launch
home() { on home.HomeActivity; }
sheet_closed() { ! ui has "headerOrb|setupLayout"; }
check "the menu icon has a label" ui has "Navigationsmenü öffnen|Open navigation drawer"
check "the wand has a label" ui has "Ordo einen Befehl geben|Give Ordo a command"
check "more has a label" ui has "Mehr|More" moreButton

ui tap searchCard >/dev/null
check "the search field opens the search in the file list" wait_on filelist.FileListActivity 5; guard
check "the search is ready for typing" ui has search_src_text
for _ in 1 2 3; do home && break; guard; back; done   # keyboard, search, list
check "back from the search returns to the home screen" home

ui tap assistantButton >/dev/null; sleep 2; guard
check_wand
back
ui has headerOrb && back   # the first back only hid the keyboard
check "back closes the command sheet" sheet_closed
check "the home screen is still there" home

# While the menu is open, only its entries are on screen for the driver.
more() { guard; ui tap moreButton >/dev/null 2>&1; sleep 1; }
more
check "more: customise" ui has action_customize
check "more: refresh" ui has action_refresh
check "more: hidden files" scroll_to action_show_hidden_files
check "recent files: grid" scroll_to action_recent_grid
check "recent files: row" ui has action_recent_row
check "recent files: off" ui has action_recent_hidden
check "more: design" scroll_to action_design
back 1
# Switches take effect without closing the sheet.
quick() { more; ui checked "Schnellzugriff|Quick access" && echo shown || echo hidden; back 1; }
toggle_quick() { more; ui tap action_show_quick_access >/dev/null; back 1; }
before=$(quick)
toggle_quick
check "show quick access switches the section" test "$(quick)" != "$before"
toggle_quick
check "and switches it back" test "$(quick)" = "$before"
more; scroll_to action_settings && ui tap action_settings >/dev/null
check "more: settings open" wait_on settings.SettingsActivity 4; guard
back 2
more; scroll_to action_legal && ui tap action_legal >/dev/null
check "more: legal notice opens" wait_on legal.LegalActivity 4; guard
back 2
check "back returns to the home screen" home
finish
