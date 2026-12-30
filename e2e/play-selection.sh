#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=900
# The reports #629, #631, #632 and #633, WRITES: creates /storage/emulated/0/ordo-e2e-sel (three tagless WAVs, two
# clips made by ffmpeg on the host, a picture) and removes it afterwards.
#   1. A song from the file list: the arrow at the top of the player ("Back") leads to the list, the music plays on and
#      the mini player is there.
#   2. Ordo Music: two of three songs selected, "Play": the queue holds these two and no others. "Clear queue" stops the
#      playing song and empties the queue, "Undo" brings both back playing; cleared again, the player closes and the
#      library shows no mini player.
#   3. Ordo Video: two clips selected, "Play": the repeat button goes off -> all -> this video -> off.
#   4. A picture's shortcut on the home screen opens the other app once pictures are ticked under "Open with other apps",
#      and Ordo's viewer without the shortcut's token, with a wrong one and for a picture without a shortcut. The launcher's own question is tapped by label. SKIP on
#      Android 7, with a release build, without a launcher that pins, or without another picture app. Ordo Dev's shortcuts are cleared at the
#      end; with the store build the icon stays on the home screen and has to be removed by hand.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-sel
PLAYER=viewer.audio.AudioPlayerActivity
VIDEO=viewer.video.VideoPlayerActivity
OTHERS="Mit anderen Apps öffnen|Open with other apps"
PICTURES="Bilder|Pictures"
tmp=$(mktemp -d); ticked=0
cleanup() {
    [ "$ticked" = 0 ] || pictures_to_others off >/dev/null 2>&1
    case "$PKG" in *.dev) a shell cmd shortcut clear-shortcuts "$PKG" >/dev/null 2>&1 ;; esac
    a shell "rm -rf $DIR"; rm -rf "$tmp"
}
trap cleanup EXIT
command -v ffmpeg >/dev/null || { echo "SKIP play selection (no ffmpeg on the host)"; exit 0; }
for n in one two three; do
    ffmpeg -v error -f lavfi -i "sine=frequency=330:duration=90" -ac 2 "$tmp/ordoesel-$n.wav" || echo "FAIL ffmpeg $n"
done
for n in one two; do
    ffmpeg -v error -f lavfi -i "testsrc=size=640x360:rate=25:duration=40" -f lavfi -i "sine=frequency=440:duration=40" \
        -c:v libx264 -preset veryfast -pix_fmt yuv420p -c:a aac -shortest "$tmp/ordovsel-$n.mp4" || echo "FAIL ffmpeg clip $n"
done
for n in pinned plain; do ffmpeg -v error -f lavfi -i "color=c=teal:size=640x480" -frames:v 1 "$tmp/$n.png"; done
a shell "rm -rf $DIR; mkdir -p $DIR"
a push "$tmp/." "$DIR/" >/dev/null
for f in "$tmp"/*; do
    a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$DIR/$(basename "$f")" >/dev/null 2>&1
done
wake; grant; a logcat -b crash -c

session_state() { a shell dumpsys media_session | grep -A25 "package=$PKG" | grep -q "state=$1"; }
playing() { eventually 10 session_state PLAYING; }
silent() { eventually 6 eval '! session_state PLAYING'; }
search() { ui tap actionSearch >/dev/null && sleep 1 && a shell input text "$1" && a shell input keyevent KEYCODE_ENTER && sleep 2; }

# 1. #631
open_dir "$DIR"
find_row ordoesel-one.wav >/dev/null; ui tap ordoesel-one.wav >/dev/null
check_or_abort "a song from the list opens the player" wait_on $PLAYER 8
check "it plays" playing
check "the button at the top is called Back" ui has "Zurück|Back"
ui tap "Zurück|Back" >/dev/null
check "it leads to the file list" wait_on filelist.FileListActivity 6
check "the music plays on" playing
check "the mini player is in the list" eventually 6 ui visible miniPlayer

# 2. #632: the whole folder is in the queue now.
a shell am start -W -n "$PKG/me.zhanghai.android.files.viewer.audio.MusicLauncherActivity" >/dev/null; sleep 2; guard
search ordoesel
check_or_abort "a long press selects a song" eval 'ui longtap ordoesel-one title && ui wait "1 ausgewählt|1 selected" 5'
check_or_abort "a tap adds another" eval 'ui tap ordoesel-three title && ui wait "2 ausgewählt|2 selected" 5'
check_or_abort "Play is offered and opens the player" eval 'ui tap actionSelectionPlay && wait_on $PLAYER 8'
check "the selection plays" playing
open_queue() { ui tap queueChip >/dev/null; ui wait queueClear 6 >/dev/null; }
check_or_abort "the queue opens with Clear queue" eval 'open_queue && ui has "Warteschlange leeren|Clear queue"'
check "both songs are in it" eval 'ui has ordoesel-one title && ui has ordoesel-three title'
check "the third is not" eval '! ui has ordoesel-two'
ui tap queueClear >/dev/null
check "Undo is offered" ui wait "Rückgängig|Undo" 6
check "it says that the queue is empty" ui has "Warteschlange geleert|Queue cleared"
check "the playing song stopped" silent
ui tap "Rückgängig|Undo" >/dev/null
check "Undo plays on" playing
check "with both songs" eval 'ui has ordoesel-one title && ui has ordoesel-three title'
ui tap queueClear >/dev/null; ui wait "Rückgängig|Undo" 6 >/dev/null
back 2
check "the empty player closes" eval '! on '"$PLAYER"
check "the library shows no mini player" eventually 8 eval '! ui visible miniPlayer'
a shell am force-stop "$PKG"

# 3. #633
a shell am start -W -n "$PKG/me.zhanghai.android.files.viewer.video.VideoLauncherActivity" >/dev/null; sleep 2.5; guard
search ordovsel
ui longtap ordovsel-one >/dev/null; ui tap ordovsel-two >/dev/null
check_or_abort "two videos are selected" ui wait "2 ausgewählt|2 selected" 5
ui tap actionPlaySelection >/dev/null
check_or_abort "they play" wait_on $VIDEO 8
media_key PAUSE 1.5
# The controls hide after a while: a tap on the picture brings them back.
repeat_says() {
    ui has repeat || { read -r W H < <(screen_size); a shell input tap $((W / 2)) $((H / 5)); sleep 0.6; }
    ui tap repeat >/dev/null && eventually 2 ui has "$1"
}
check "repeat: all" repeat_says "Alle wiederholen|Repeat all"
check "repeat: this video" repeat_says "Dieses Video wiederholen|Repeat this video"
check "repeat: off" repeat_says "Wiederholen aus|Repeat off"
a shell am force-stop "$PKG"

# 4. #629
pictures_to_others() { # on|off
    local r=0
    a shell am force-stop "$PKG"
    a shell am start -W -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null; sleep 2; guard
    scroll_to "Dateien & Ansicht|Files & view" 8 >/dev/null; ui tap "Dateien & Ansicht|Files & view" >/dev/null; sleep 1
    scroll_to "$OTHERS" 8 >/dev/null; ui tap "$OTHERS" >/dev/null; ui wait "$PICTURES" 5 >/dev/null || return 1
    if ui checked "$PICTURES"; then [ "$1" = on ] || ui tap "$PICTURES" >/dev/null
    else [ "$1" = off ] || ui tap "$PICTURES" >/dev/null; fi
    sleep 0.5
    if [ "$1" = on ]; then ui checked "$PICTURES" || r=1; else ui checked "$PICTURES" && r=1; fi
    ui tap "Schließen|Close" >/dev/null
    return $r
}
# open_shortcut FILE [TOKEN]: with its token as the icon on the home screen, without it as another app could.
open_shortcut() {
    local token=(); [ -n "${2:-}" ] && token=(--es "$PKG_CODE.extra.FOLDER_PIN" "$2")
    a shell am force-stop "$PKG"
    a shell am start -W -n "$PKG/me.zhanghai.android.files.filelist.OpenFileActivity" \
        -a me.zhanghai.android.files.intent.action.OPEN_FILE -t image/png --es "$PKG.extra.PATH_URI" "file://$1" "${token[@]}" >/dev/null 2>&1
}
PKG_CODE=me.zhanghai.android.files
pin_token() { a shell run-as "$PKG" cat shared_prefs/folder-pins.xml | grep -o "$(printf %s "file://$DIR/pinned.png" | sha256sum | cut -d" " -f1)\">[^<]*" | cut -d">" -f2 | tr -d "\r"; }
other_app() { local t; t=$(top); [ -n "$t" ] && [[ $t != "$PKG"/* ]] && ! grep -qi launcher <<<"$t"; }
id=file-$(printf %s "$DIR/pinned.png" | sha256sum | cut -d' ' -f1)
pinned() { a shell dumpsys shortcut | grep -q "$id"; }
if [ "$(a shell getprop ro.build.version.sdk | tr -d '\r')" -lt 26 ]; then
    echo "SKIP the shortcut (Android 7 has no list of pinned shortcuts)"
elif ! is_debuggable; then
    echo "SKIP the shortcut (its token is readable in a debuggable build only)"
elif a shell cmd package query-activities -a android.intent.action.VIEW -t image/png -d content://x/y 2>/dev/null |
    grep -o 'packageName=[^ ]*' | grep -qv "$PKG"; then
    open_dir "$DIR"; find_row pinned.png >/dev/null
    mv_row_menu pinned.png; more_entry "Verknüpfung erstellen|Create shortcut"
    ui tap "Verknüpfung erstellen|Create shortcut" >/dev/null; sleep 2
    pui tap "Hinzufügen|Zum Startbildschirm hinzufügen|Zum Startbildschirm|Automatisch hinzufügen|Add|Add to Home screen|Add to home screen|Add automatically" >/dev/null 2>&1
    if eventually 6 pinned; then
        token=$(pin_token)
        check_or_abort "the shortcut has a token of its own" [ -n "$token" ]
        ticked=1
        check_or_abort "pictures are given to other apps" pictures_to_others on
        open_shortcut "$DIR/pinned.png" "$token"
        check "the shortcut opens the other app or Android's choice" eventually 8 other_app
        a shell input keyevent KEYCODE_HOME; sleep 1
        open_shortcut "$DIR/pinned.png"
        check "the same file without the token stays in Ordo's viewer" eventually 8 on viewer.image.ImageViewerActivity
        open_shortcut "$DIR/pinned.png" 00000000-0000-0000-0000-000000000000
        check "with a wrong token too" eventually 8 on viewer.image.ImageViewerActivity
        open_shortcut "$DIR/plain.png"
        check "a file without a shortcut stays in Ordo's viewer" eventually 8 on viewer.image.ImageViewerActivity
        check "the setting is back" pictures_to_others off
        ticked=0
        open_shortcut "$DIR/pinned.png" "$token"
        check "with the setting off the shortcut opens Ordo's viewer" eventually 8 on viewer.image.ImageViewerActivity
    else
        echo "SKIP the shortcut (the launcher did not pin it: its question has another label, or none)"
    fi
else
    echo "SKIP the shortcut (no other app opens pictures)"
fi
a shell am force-stop "$PKG"
finish
