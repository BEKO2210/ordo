#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=900
# The reports #629, #631, #632, #633, #668 and #669, WRITES: creates /storage/emulated/0/ordo-e2e-sel-* (three
# tagless WAVs, two clips, an audio-only WebM and a picture) and removes it afterwards.
#   1. A song from the file list: the arrow at the top of the player ("Back") leads to the list, the music plays on and
#      the mini player is there.
#   2. Ordo Music: two of three songs selected, "Play": the queue holds these two and no others. "Clear queue" stops the
#      playing song and empties the queue, "Undo" brings both back playing; cleared again, the player closes and the
#      library shows no mini player.
#   3. Ordo Video: two clips selected, "Play": the repeat button goes off -> all -> this video -> off.
#   4. A picture's shortcut on the home screen opens the other app once pictures are ticked under "Open with other apps",
#      while the same path sent to the exported activity stays in Ordo. Use only this run's launcher icon.
. "$(dirname "$0")/lib.sh" "$@"
icon="os$RANDOM$RANDOM.png"
DIR=/storage/emulated/0/ordo-e2e-sel-${icon%.png}
PLAYER=viewer.audio.AudioPlayerActivity
VIDEO=viewer.video.VideoPlayerActivity
OTHERS="Mit anderen Apps öffnen|Open with other apps"
PICTURES="Bilder|Pictures"
tmp=$(mktemp -d); initial=""; added=0; made_dir=0; saved=0
# Keep the test device's queue and history inside the app. Only debug builds allow this.
backup=no_backup/sel-${icon%.png}
stores="audio_playback_state music_play_history video_resume video_watched"
save_playback() {
    a shell am force-stop "$PKG" || return 1
    a shell "run-as $PKG sh -c 'mkdir -p no_backup && mkdir $backup || exit 1
        for name in $stores; do
            file=shared_prefs/\$name.xml
            if [ -f \$file ]; then cp \$file $backup/ || exit 1; fi
        done'" || return 1
    saved=1
}
restore_playback() {
    a shell am force-stop "$PKG" || return 1
    a shell "run-as $PKG sh -c 'cd $backup || exit 1
        for name in $stores; do
            file=../../shared_prefs/\$name.xml
            if [ -f \$name.xml ]; then cp \$name.xml \$file || exit 1
            else rm -f \$file || exit 1; fi
        done
        cd ../.. && rm -rf $backup'"
}
cleanup() {
    local rc=$?
    if [ "$added" = 1 ]; then
        remove_icon || { echo "FAIL launcher could not remove $icon" >&2; rc=1; }
    fi
    if [ -n "$initial" ]; then
        (pictures_to_others "$initial") >/dev/null 2>&1 || { echo "FAIL restoring the pictures setting" >&2; rc=1; }
    fi
    if [ "$saved" = 1 ]; then
        restore_playback || { echo "FAIL restoring playback from $backup" >&2; rc=1; }
    fi
    [ "$made_dir" = 0 ] || a shell "rm -rf $DIR"
    rm -rf "$tmp"
    exit "$rc"
}
trap cleanup EXIT
command -v ffmpeg >/dev/null || { echo "SKIP play selection (no ffmpeg on the host)"; exit 0; }
for n in one two three; do
    ffmpeg -v error -f lavfi -i "sine=frequency=330:duration=90" -ac 2 "$tmp/ordoesel-$n.wav" || echo "FAIL ffmpeg $n"
done
for n in one two; do
    ffmpeg -v error -f lavfi -i "testsrc=size=640x360:rate=25:duration=10" -f lavfi -i "sine=frequency=440:duration=10" \
        -c:v libx264 -preset veryfast -pix_fmt yuv420p -c:a aac -shortest "$tmp/ordovsel-$n.mp4" || echo "FAIL ffmpeg clip $n"
done
ffmpeg -v error -f lavfi -i "color=c=teal:size=640x480" -frames:v 1 "$tmp/$icon" || exit 1
ffmpeg -v error -i "$tmp/ordoesel-one.wav" -c:a libopus "$tmp/sound.webm" || exit 1
a shell "mkdir $DIR" || exit 1
made_dir=1
a push "$tmp/." "$DIR/" >/dev/null
for f in "$tmp"/*; do
    a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$DIR/$(basename "$f")" >/dev/null 2>&1
done
wake; grant; a logcat -b crash -c

session_state() { a shell dumpsys media_session | grep -A25 "package=$PKG" | grep -q "state=$1"; }
playing() { eventually 10 session_state PLAYING; }
silent() { eventually 6 eval '! session_state PLAYING'; }
search() { ui tap actionSearch >/dev/null && sleep 1 && a shell input text "$1" && a shell input keyevent KEYCODE_ENTER && sleep 2; }

music=1
if is_debuggable; then
    save_playback || { echo "ABORT could not save playback"; exit 1; }
else
    # A store build cannot give us a backup. Leave an existing queue alone.
    a shell am start -W -n "$PKG/me.zhanghai.android.files.viewer.audio.MusicLauncherActivity" >/dev/null
    sleep 2; guard
    if ui visible miniPlayer; then echo "SKIP music (existing queue on a store build)"; music=0; fi
fi

# 1. #631
if [ "$music" = 1 ]; then
    open_dir "$DIR"
    find_row ordoesel-one.wav >/dev/null; ui tap ordoesel-one.wav >/dev/null
    check_or_abort "a song from the list opens the player" wait_on $PLAYER 8
    check "it plays" playing
    # Older translations also call the previous track "Back". Only tap the topmost match in the header.
    player_back() {
        local h left top right bottom
        read -r _ h < <(screen_size)
        media_key PAUSE # see the queue below
        read -r left top right bottom < <(ui bounds "Zurück|Back" | sort -nk2) || return 1
        (( (top + bottom) / 2 < h / 4 )) || return 1
        media_key PLAY
        on "$PLAYER" && a shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
    }
    check_or_abort "the button at the top is called Back" player_back
    check_or_abort "it leads to the file list" wait_on filelist.FileListActivity 6
    check "the music plays on" playing
    check "the mini player is in the list" eventually 6 ui visible miniPlayer

    # 2. #632: the whole folder is in the queue now.
    a shell am start -W -n "$PKG/me.zhanghai.android.files.viewer.audio.MusicLauncherActivity" >/dev/null; sleep 2; guard
    search ordoesel
    check_or_abort "a long press selects a song" eval 'ui longtap ordoesel-one title && ui wait "1 ausgewählt|1 selected" 5'
    check_or_abort "a tap adds another" eval 'ui tap ordoesel-three title && ui wait "2 ausgewählt|2 selected" 5'
    check_or_abort "Play is offered and opens the player" eval 'ui tap actionSelectionPlay && wait_on $PLAYER 8'
    check "the selection plays" playing
    open_queue() { ui tap queueChip && ui wait queueClear 6; }
    # A Galaxy A15 cannot read the screen while the seek wave moves, so every look at it happens in a pause.
    media_key PAUSE
    check_or_abort "the queue opens" open_queue
    check_or_abort "it offers Clear queue" ui see "Warteschlange leeren|Clear queue" queueClear
    check "both songs are in it" eval 'ui has ordoesel-one title && ui has ordoesel-three title'
    check "the third is not" eval '! ui has ordoesel-two'
    read -r left top right bottom < <(ui bounds queueClear | head -1)
    media_key PLAY; check "it plays before the queue is cleared" playing
    a shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
    check "Undo is offered" ui wait "Rückgängig|Undo" 6
    check "it says that the queue is empty" ui has "Warteschlange geleert|Queue cleared"
    check "the playing song stopped" silent
    ui tap "Rückgängig|Undo" >/dev/null
    check "Undo plays on" playing
    media_key PAUSE
    check "with both songs" eval 'ui has ordoesel-one title && ui has ordoesel-three title'
    ui tap queueClear >/dev/null; ui wait "Rückgängig|Undo" 6 >/dev/null
    back 2
    check "the empty player closes" eval '! on '"$PLAYER"
    check "the library shows no mini player" eventually 8 eval '! ui visible miniPlayer'
fi
a shell am force-stop "$PKG"

# 3. #633
a shell am start -W -n "$PKG/me.zhanghai.android.files.viewer.video.VideoLauncherActivity" >/dev/null; sleep 2.5; guard
search ordovsel
ui longtap ordovsel-one >/dev/null; ui tap ordovsel-two >/dev/null
check_or_abort "two videos are selected" ui wait "2 ausgewählt|2 selected" 5
ui tap actionPlaySelection >/dev/null
check_or_abort "they play" eval 'wait_on $VIDEO 8 && playing'
media_key PAUSE
# The hint lasts 700 ms. Check the effect at the playlist boundary instead.
controls() {
    ui has repeat || { on "$VIDEO" && a shell input keyevent KEYCODE_F && ui wait repeat 5; }
}
check_or_abort "the first video has no previous video" eval 'controls && ui disabled "Vorheriges Video|Previous video"'
check_or_abort "the player names the first clip" ui wait "ordovsel-one|ordovsel-two" 6
if ui has ordovsel-one; then last=ordovsel-two; else last=ordovsel-one; fi
check_or_abort "repeat all: Previous wraps to the last video" \
    eval 'ui tap repeat && ui tap previous && ui wait "$last" 6'
check_or_abort "repeat one: Next no longer wraps" \
    eval 'ui tap repeat && eventually 4 ui disabled "Nächstes Video|Next video"'
media_key PLAY
check_or_abort "the last video plays" playing
sleep 22 # One full 10 s clip even at the slowest setting (0.5x).
check_or_abort "repeat one: playback continues beyond the end" eventually 3 session_playing
media_key PAUSE
check_or_abort "it is still the last video" eval 'controls && ui has "$last"'
check_or_abort "repeat off: the last video ends with Watch again" \
    eval 'ui tap repeat && a shell input keyevent KEYCODE_MEDIA_PLAY && ui wait endReplay 28'
a shell am force-stop "$PKG"

# #668, #669. The file list's own selection and Android's chooser.
choose_player() {
    open_dir "$DIR"
    find_row "$1" && mv_row_menu "$1" && ui tap "Öffnen mit|Open with" && eventually 10 sheet_open
}
play_files() {
    open_dir "$DIR"
    find_row "$1" && mv_select "$@" && mv_more "Abspielen|Play"
}
if [ "$music" = 1 ]; then
    check_or_abort "Open with offers the music player" choose_player ordoesel-one.wav
    OWN_SCREEN=$PLAYER check_or_abort "Ordo takes its own WAV back" pick_own "Musik-Player|Music player" choose_player ordoesel-one.wav
    check "the returned WAV plays" playing
    check_or_abort "Play in the file list opens Music" eval 'play_files ordoesel-three.wav ordoesel-one.wav && wait_on "$PLAYER" 8 && playing'
    check_or_abort "the selection queue opens" open_queue
    check "only the two selected songs play" eval 'ui has ordoesel-one title && ui has ordoesel-three title && ! ui has ordoesel-two'
    open_dir "$DIR"
    check_or_abort "an audio-only WebM opens in Music" eval 'find_row sound.webm && ui tap sound.webm && wait_on "$PLAYER" 8 && playing'
    check_or_abort "Play detects audio-only WebM too" eval 'play_files sound.webm && wait_on "$PLAYER" 8 && playing'
fi
check_or_abort "Open with offers the video player" choose_player ordovsel-one.mp4
OWN_SCREEN=$VIDEO check_or_abort "Ordo takes its own MP4 back" pick_own "Videoplayer|Video player" choose_player ordovsel-one.mp4
check "the returned MP4 plays" playing
check_or_abort "two checked clips play as a list" eval 'play_files ordovsel-two.mp4 ordovsel-one.mp4 && wait_on "$VIDEO" 8 && playing'
media_key PAUSE
check "the selection has a next video" eval 'controls && ui tap next && eventually 5 ui disabled "Nächstes Video|Next video"'
a shell am force-stop "$PKG"

# 4. #629
pictures_to_others() { # on|off
    local r=0
    a shell am force-stop "$PKG"
    a shell am start -W -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null; sleep 2; guard
    scroll_to "Dateien & Ansicht|Files & view" 8 >/dev/null; ui tap "Dateien & Ansicht|Files & view" >/dev/null; sleep 1
    scroll_to "$OTHERS" 8 >/dev/null; ui tap "$OTHERS" >/dev/null; ui wait "$PICTURES" 5 >/dev/null || return 1
    local current=off
    ui checked "$PICTURES" && current=on
    [ -n "$initial" ] || initial=$current
    [ "$current" = "$1" ] || ui tap "$PICTURES" >/dev/null
    sleep 0.5
    if [ "$1" = on ]; then ui checked "$PICTURES" || r=1; else ui checked "$PICTURES" && r=1; fi
    ui tap "Schließen|Close" >/dev/null
    return $r
}
# The private activity can only be tested by tapping the real icon. Never clear a package's shortcuts.
home=$(a shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME |
    tail -1 | tr -d '\r' | cut -d/ -f1)
on_home() { [[ -n "$home" && $(top) == "$home"/* ]]; }
find_icon() {
    local w h i
    if ! on_home; then a shell input keyevent KEYCODE_HOME; sleep 1; fi
    read -r w h < <(screen_size)
    for i in 1 2 3 4; do
        on_home || return 1
        ui has "$icon" && return 0
        [ "$i" = 4 ] || { a shell input swipe $((w*4/5)) $((h/2)) $((w/5)) $((h/2)) 400; sleep 0.6; }
    done
    return 1
}
remove_icon() {
    find_icon && pui longtap "$icon" >/dev/null && on_home &&
        E2E_FAST=0 pui tap "Entfernen|Vom Startbildschirm entfernen|Remove|Remove from Home|Remove from Home screen" >/dev/null &&
        on_home && ! ui has "$icon" && eventually 6 eval '! pinned'
}
other_app() { local t; t=$(top); [ -n "$t" ] && [[ $t != "$PKG"/* && $t != "$home"/* ]]; }
id=file-$(printf %s "$DIR/$icon" | sha256sum | cut -d' ' -f1)
pinned() { a shell dumpsys shortcut | grep -F "$id" >/dev/null; }
if [ "$(a shell getprop ro.build.version.sdk | tr -d '\r')" -lt 26 ]; then
    echo "SKIP the shortcut (Android 7 uses the exported target)"
elif a shell cmd package query-activities -a android.intent.action.VIEW -t image/png -d content://x/y 2>/dev/null |
    grep -o 'packageName=[^ ]*' | grep -qv "$PKG"; then
    check_or_abort "pictures are given to other apps" pictures_to_others on
    open_dir "$DIR"; find_row "$icon" >/dev/null
    mv_row_menu "$icon"; more_entry "Verknüpfung erstellen|Create shortcut"
    ui tap "Verknüpfung erstellen|Create shortcut" >/dev/null; sleep 2
    # On One UI "Zum Startbildschirm hinzufügen" is the title, before the actual "Hinzufügen" button.
    add="Hinzufügen|Automatisch hinzufügen|Add|Add automatically"
    prompt="Zum Startbildschirm hinzufügen|Zum Startbildschirm|Add to Home screen|Add to home screen"
    asked=0
    if ui wait "$add" 6 >/dev/null 2>&1; then
        asked=1
        E2E_FAST=0 pui tap "$add"
    elif ui has "$prompt"; then
        asked=1
        E2E_FAST=0 pui tap "$prompt" button1
    fi
    if eventually 6 pinned; then
        added=1
        check_or_abort "the launcher opens the test shortcut" eval 'find_icon && E2E_FAST=0 pui tap "$icon"'
        check "the shortcut opens the other app or Android's choice" eventually 8 other_app
        a shell am force-stop "$PKG"
        a shell am start -W -n "$PKG/me.zhanghai.android.files.filelist.OpenFileActivity" \
            -a me.zhanghai.android.files.intent.action.OPEN_FILE -t image/png --es "$PKG.extra.PATH_URI" "file://$DIR/$icon" >/dev/null
        check "the exported target stays in Ordo's viewer" eventually 8 on viewer.image.ImageViewerActivity
        check_or_abort "pictures open in Ordo" pictures_to_others off
        check_or_abort "the launcher opens the same shortcut again" eval 'find_icon && E2E_FAST=0 pui tap "$icon"'
        check "with the setting off the shortcut opens Ordo's viewer" eventually 8 on viewer.image.ImageViewerActivity
        check_or_abort "only the test icon is removed" remove_icon
        added=0
    elif [ "$asked" = 1 ]; then
        fail "the launcher asked but did not pin $icon"
    else
        echo "SKIP the shortcut (the launcher did not pin it)"
    fi
    check_or_abort "the original pictures setting is back" pictures_to_others "$initial"
    initial=""
else
    echo "SKIP the shortcut (no other app opens pictures)"
fi
a shell am force-stop "$PKG"
finish
