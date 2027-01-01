#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Settings > Built-in apps: the "Ordo Musik" switch really enables and disables the launcher alias (checked with
# `cmd package query-activities`, not only on the screen), as do Ordo Video, Ordo Text and Ordo PDF,
# a calm explanation appears, the switch shows the real component state when the page is opened again, and the
# aliases are put back to exactly the state they had before the test (also on Ctrl-C). Needs Android 11 or newer.
# Where the shell may not change app components (real phones, newer Android), the page's own switch sets and restores it.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0

SETTINGS=me.zhanghai.android.files.settings.SettingsActivity
ALIAS=me.zhanghai.android.files.launcher.MusicAlias
VIDEO_ALIAS=me.zhanghai.android.files.launcher.VideoAlias
TEXT_ALIAS=me.zhanghai.android.files.launcher.TextAlias
VIDEO="Ordo Video"
TEXT="Ordo Text"
PDF="Ordo PDF"
SECTION="Eingebaute Apps|Built-in apps"
MUSIC="Ordo Musik|Ordo Music"
MUSIC_SUMMARY="Eigenes Symbol in deiner App-Liste, direkt zu deiner Musiksammlung|Its own icon in your app list, straight to your music library"
ON_MESSAGE="„Ordo Musik“ ist eingeschaltet. Dein Startbildschirm braucht manchmal einen Moment, bis das Symbol erscheint.|“Ordo Music” is on. Your launcher can need a moment before the icon shows up."
OFF_MESSAGE="„Ordo Musik“ ist ausgeschaltet. Das Symbol verschwindet, sobald dein Startbildschirm sich aktualisiert hat.|“Ordo Music” is off. The icon disappears as soon as your launcher has refreshed."

# The launcher entries of Ordo as the system lists them: a music alias (one per icon colour) is there only while on.
alias_on() { a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" | grep -q "launcher\.Music"; }
alias_off() { ! alias_on; }
video_on() { a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" | grep -q "launcher\.Video"; }
video_off() { ! video_on; }
text_on() { a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" | grep -q "launcher\.Text"; }
pdf_on() { a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" | grep -q "launcher\.Pdf"; }
text_off() { ! text_on; }
pdf_off() { ! pdf_on; }
not() { ! "$@"; }
wait_alias() { local want=$1 end=$((SECONDS + 8)); until "alias_$want"; do [ $SECONDS -ge "$end" ] && return 1; sleep 0.5; done; }
# Newer Android (real phones, the API 36 emulator) refuses to let the shell switch an app component (a no-op is
# accepted, so it can't be asked beforehand): the page's own switch sets the alias, as a user would.
set_alias() {
    local want=off; [ "$1" = enable ] && want=on
    "alias_$want" && return 0
    open_page; ui tap "$MUSIC" title >/dev/null; wait_alias "$want"; back; sleep 1
}

if alias_on; then initial=enable; else initial=disable; fi
if video_on; then initial_video=on; else initial_video=off; fi
if text_on; then initial_text=on; else initial_text=off; fi
if pdf_on; then initial_pdf=on; else initial_pdf=off; fi
# The switch of Ordo Video, Ordo Text or Ordo PDF, set to a state through the page (the shell may not change components on newer Android).
set_video() { set_app video "$VIDEO" "$1"; }
set_text() { set_app text "$TEXT" "$1"; }
set_pdf() { set_app pdf "$PDF" "$1"; }
set_app() {
    "$1_$3" && return 0
    open_page
    # Its switch row: on screen at once on a portrait phone, where a blind swipe carried it above the window (A15).
    for _ in 1 2 3 4; do ui has "$2" title && break; swipe_up; done
    ui tap "$2" title >/dev/null
    local end=$((SECONDS + 8)); until "$1_$3"; do [ $SECONDS -ge "$end" ] && break; sleep 0.5; done
    back; sleep 1; "$1_$3"
}
restore() { set_alias "$initial"; set_video "$initial_video"; set_text "$initial_text"; set_pdf "$initial_pdf"; }
trap restore EXIT

open_page() {
    a shell am start -W -n "$PKG/$SETTINGS" >/dev/null; guard
    ui tap "$SECTION" >/dev/null; ui wait "$MUSIC" 8 >/dev/null; guard
}

launch
set_alias disable
check "the icon is off before the switch is used" wait_alias off
open_page
check "the page lists Ordo Musik" ui has "$MUSIC"
# Ordo Bilder ships with 1.1.0: a switch of its own now, no longer under "Coming soon".
check "the Ordo Musik switch starts off" not ui checked "$MUSIC" title
check "the page lists Ordo Bilder" scroll_to "Ordo Bilder|Ordo Images"
check "Ordo PDF has its own switch" scroll_to "Ordo PDF"
# Back to the switch row, known by its summary: the icon colours further down have a row titled "Ordo Musik" too,
# and the tap went to that one (A15, 25.11.2026). With both on screen the switch row comes first. Its title too: on a
# landscape phone the summary alone was at the top edge, the title above it (A15, 15.12.2026).
for _ in 1 2 3 4 5 6 7 8; do ui has "$MUSIC_SUMMARY" summary && ui has "$MUSIC" title && break; swipe_down; done

# The message first: it stays 6 s, and a screen read on a real phone takes over 2 s.
check "tapping the switch works" ui tap "$MUSIC" title
check "a calm explanation is shown" ui wait "$ON_MESSAGE" 5
check "the launcher alias is enabled in the system" wait_alias on
check "the switch is on" ui checked "$MUSIC" title

# Leaving and returning: the switch reads the system state, not a stored value.
back; sleep 1
open_page
check "after reopening the switch still shows the real state (on)" ui checked "$MUSIC" title
# Whether the shell may switch it shows only afterwards: refused, it either throws or quietly changes nothing.
a shell "pm disable $PKG/$ALIAS" >/dev/null 2>&1
if wait_alias off; then
    back; sleep 1
    open_page
    check "a change made from outside shows up when the page opens (off)" not ui checked "$MUSIC" title
    check "tapping the switch again works" ui tap "$MUSIC" title
    check "the launcher alias is enabled again" wait_alias on
else
    echo "SKIP a change made from outside shows up when the page opens (the shell may not change app components here)"
fi
check "tapping it off removes the icon" ui tap "$MUSIC" title
check "the removal is explained" ui wait "$OFF_MESSAGE" 5
check "the launcher alias is disabled again" wait_alias off

# Ordo Video: its own switch and alias, off by default like the music icon; the alias opens the video library.
check "the page lists Ordo Video" eval 'ui has "$VIDEO" || { swipe_up; ui has "$VIDEO"; }'
set_video off
check "the Ordo Video icon is off before its switch is used" video_off
check "the Ordo Video switch turns its alias on" set_video on
a shell am start -W -n "$PKG/$VIDEO_ALIAS" >/dev/null; sleep 3; guard
video_screen() { on viewer.video.VideoLauncherActivity || on launcher.VideoAlias; }
check "the video icon opens its own screen" video_screen
back; sleep 1
check "the Ordo Video switch turns its alias off again" set_video off

# Ordo Text the same way.
set_text off
check "the Ordo Text icon is off before its switch is used" text_off
check "the Ordo Text switch turns its alias on" set_text on
a shell am start -W -n "$PKG/$TEXT_ALIAS" >/dev/null; sleep 3; guard
text_screen() { on viewer.text.home.TextLauncherActivity || on launcher.TextAlias; }
check "the text icon opens its own screen" text_screen
back; sleep 1
check "the Ordo Text switch turns its alias off again" set_text off

# Query the actual enabled colour, including a non-blue icon left by the owner.
set_pdf off
check "the Ordo PDF icon is off before its switch is used" pdf_off
check "the Ordo PDF switch turns its alias on" set_pdf on
pdf_alias=$(a shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $PKG" |
    tr -d '\r' | grep -m1 'launcher\.Pdf' | sed 's/.*\///')
a shell am start -W -n "$PKG/$pdf_alias" >/dev/null; sleep 3; guard
pdf_screen() { on viewer.pdf.home.PdfLauncherActivity || on "launcher.${pdf_alias##*.}"; }
check "the PDF icon opens its own screen" pdf_screen
check "the PDF page offers pinned files" ui wait "Angeheftet|Pinned" 8
back; sleep 1
check "the Ordo PDF switch turns its alias off again" set_pdf off

# The icon's own entry: enabled once more, it opens Ordo's music library (also with a saved queue), with its tabs.
set_alias enable
check "the alias can be started" wait_alias on
a shell am start -W -n "$PKG/$ALIAS" >/dev/null
sleep 3; guard
# Samsung names the alias as the front screen, the emulator its target: both are the music start screen.
music_screen() { on viewer.audio.MusicLauncherActivity || on launcher.MusicAlias; }
check "the music icon opens its own screen" music_screen
# Its songs under the ways into the library (new design) or the first tab: the last one starts beyond a phone's edge.
check "the music library shows its songs" eval '{ ui has areaAlbums || ui has tabs; } && ui has "Titel|Songs"'
a shell am force-stop "$PKG"
finish
