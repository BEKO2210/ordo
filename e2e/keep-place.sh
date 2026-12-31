#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=600
# #670, WRITES: a film watched for a while keeps its place when the file and then its folder are renamed in Ordo.
# Creates /storage/emulated/0/ordo-e2e-place* and removes it afterwards.
. "$(dirname "$0")/lib.sh" "$@"
export E2E_FAST=0
command -v ffmpeg >/dev/null || { echo "SKIP keep place (no ffmpeg on the host)"; exit 0; }
is_debuggable || { echo "SKIP keep place (needs a debug build to read the saved places)"; exit 0; }
ROOT=/storage/emulated/0/ordo-e2e-place; tmp=$(mktemp -d); trap 'a shell "rm -rf $ROOT"; rm -rf "$tmp"' EXIT
ffmpeg -v error -f lavfi -i "testsrc=size=320x180:rate=10:duration=120" -f lavfi -i anullsrc=r=48000:cl=stereo \
    -t 120 -c:v libx264 -pix_fmt yuv420p -c:a aac "$tmp/film.mp4" || exit 2
a shell "rm -rf $ROOT; mkdir -p $ROOT/old"; push_checked "$tmp/film.mp4" "$ROOT/old/film.mp4" || exit 2
wake; grant; a logcat -b crash -c
places() { a shell "run-as $PKG cat shared_prefs/video_resume.xml" | tr -d '\r' | grep -F "ordo-e2e-place"; }
place_of() { places | grep -F "$1|" | sed 's/.*">\([0-9]*\).*/\1/'; }
rename_to() { # folder, old, new
    open_dir "$1"; find_row "$2" >/dev/null; mv_select "$2"; mv_more "Umbenennen|Rename"
    ui wait nameEdit 6 >/dev/null || return 1
    sleep 1; a shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; a shell input text "$3"; sleep 0.5; ime_off
    ui tap button1 >/dev/null; sleep 1.5
}
open_dir $ROOT/old; find_row film.mp4 >/dev/null; ui tap film.mp4 >/dev/null
check_or_abort "the film opens" wait_on viewer.video.VideoPlayerActivity 8
sleep 16; media_key PAUSE; back; sleep 1.5
before=$(place_of old/film.mp4)
check_or_abort "its place is saved ($before ms)" test "${before:-0}" -ge 10000
rename_to $ROOT/old film.mp4 cinema.mp4 
check_or_abort "the file is renamed" mv_exists $ROOT/old/cinema.mp4
check "the place went along" eventually 6 eval '[ "$(place_of old/cinema.mp4)" = "$before" ]'
check "nothing is left under the old name" eval '[ -z "$(place_of old/film.mp4)" ]'
rename_to $ROOT old new
check_or_abort "the folder is renamed" mv_exists $ROOT/new/cinema.mp4
check "the place went along with the folder" eventually 6 eval '[ "$(place_of new/cinema.mp4)" = "$before" ]'
check "only one place is kept" test "$(places | wc -l)" -eq 1
open_dir $ROOT/new; find_row cinema.mp4 >/dev/null; ui tap cinema.mp4 >/dev/null
check_or_abort "the renamed film opens" wait_on viewer.video.VideoPlayerActivity 8
# The offer leaves after a few seconds, and each screen read takes 2-3 s: look for it first.
check "it offers to go on" ui wait resumePill 6
a shell am force-stop "$PKG"
finish
