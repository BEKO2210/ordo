#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# WRITES two silent files in a private test folder. Never raise Android's media volume.
. "$(dirname "$0")/lib.sh" "$@"
command -v ffmpeg >/dev/null || { echo "SKIP volume boost (ffmpeg missing)"; exit 0; }
tmp=$(mktemp -d)
dir=/storage/emulated/0/ordo-e2e-boost-${tmp##*.}
a shell "mkdir $dir" || exit 2
trap 'a shell "rm -rf $dir"; rm -rf "$tmp"' EXIT
ffmpeg -v error -f lavfi -i anullsrc=r=48000:cl=stereo -t 90 -c:a pcm_s16le "$tmp/quiet.wav" || exit 2
ffmpeg -v error -f lavfi -i color=size=320x240:rate=5 -f lavfi -i anullsrc=r=48000:cl=stereo \
    -t 90 -c:v libx264 -pix_fmt yuv420p -c:a aac "$tmp/quiet.mp4" || exit 2
for file in quiet.wav quiet.mp4; do push_checked "$tmp/$file" "$dir/$file" || exit 2; done
wake; grant; a logcat -b crash -c

open_silent() {
    a shell am force-stop "$PKG"
    a shell am start -W -a android.intent.action.VIEW -d "file://$dir" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    guard
    ui wait "$1" 10 && ui tap "$1" && wait_on "viewer.$2" 10 || return 1
    sleep 2
    media_key PAUSE
}
reach() {
    local i
    for i in $(seq 1 24); do
        ui has "$1" && return 0
        guard; swipe_up
    done
    ui has "$1"
}
# After the prompt or the switch scrolls into view, the controls above it may be off screen.
return_to_control() {
    local i
    for i in 1 2 3; do
        ui has "$1" && return 0
        guard; swipe_down
    done
    ui has "$1"
}
queue_checked() {
    local label
    reach boostQueueLabel || return 1
    label=$(ui texts | awk -F'|' '$2 == "boostQueueLabel" { print $1; exit }')
    [ -n "$label" ] && ui checked "$label"
}
value_is() { return_to_control boostValue && ui texts | grep -Eq "^$1[[:space:] ]*%\\|boostValue\\|"; }
tap_control() {
    case "$1" in
        boostMinus|boostReset) return_to_control "$1" || reach "$1" || return 1 ;;
        *) reach "$1" || return 1 ;;
    esac
    ui tap "$1" && sleep 0.4
}
exercise() {
    check_or_abort "$1 has volume controls for local PCM" reach boostPlus
    check "$1 starts unboosted" value_is 100
    check "$1 has no queue switch at 100 %" ui waitgone boostFollowing 2
    check_or_abort "$1 can increase" tap_control boostPlus
    if ui has boostWarning; then
        check "$1 waits for headphone confirmation" value_is 100
        check_or_abort "$1 can cancel the warning" tap_control boostCancel
        check "$1 remains at 100 % after cancel" value_is 100
        check_or_abort "$1 asks again" tap_control boostPlus
        check_or_abort "$1 confirms the first step" tap_control boostConfirm
    fi
    check "$1 one step" value_is 110
    for i in 1 2 3 4; do check_or_abort "$1 plus $i" tap_control boostPlus; done
    check "$1 reaches 150 %" value_is 150
    check "$1 minus" tap_control boostMinus
    check "$1 reaches 140 %" value_is 140
    if reach boostFollowing; then
        check_or_abort "$1 can opt in for this queue" tap_control boostFollowing
        check "$1 keeps the switch on" queue_checked
    else
        # The device's own speaker keeps its level, also in the other player and after a restart (#630).
        check_or_abort "the speaker's level is opened again in $2" open_sound "$2"
        check "$2 starts with the speaker's 140 %" value_is 140
    fi
    check_or_abort "$1 one tap to reset" tap_control boostReset
    check "$1 returns to 100 %" value_is 100
    check "$1 hides the queue switch" ui waitgone boostFollowing 2
    still_muted
}
# The menu entry carries a level other than 100 %: "Sound (140 %)" or however the app words it.
sound_entry() {
    local text
    ui tap "Weitere Optionen|More options" >/dev/null; sleep 1
    text=$(ui texts | cut -d'|' -f1 | grep -m1 -E '^(Klang|Sound)([^[:alpha:]]|$)'); back 1
    echo "${text:-Klang|Sound}"
}
open_sound() {
    case "$1" in
        Music) open_silent quiet.wav audio.AudioPlayerActivity && ui tap actionSound && sleep 1 ;;
        Video) open_silent quiet.mp4 video.VideoPlayerActivity && video_menu "$(sound_entry)" ;;
    esac && reach boostPlus
}
# A level left over from someone's use of the app is put back to 100 % first.
start() {
    check_or_abort "open the sound of $1" open_sound "$1"
    # The reset button lies below the plus button and may be out of sight.
    return_to_control boostValue
    value_is 100 || check_or_abort "$1 is put back to 100 % first" tap_control boostReset
}
start Music
exercise Music Video
start Video
exercise Video Music
back 1
finish
