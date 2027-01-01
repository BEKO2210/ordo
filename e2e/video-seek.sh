#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Ordo Video's pro seeking (viewer/video/seek), WRITES: creates /storage/emulated/0/ordo-e2e-seek with a 60-s H.264
# clip at 30 fps carrying three MP4 chapters (made by ffmpeg on the host) and removes it and the saved frames again.
# ⋮ offers "Chapters" and the sheet lists all three, a tap on the third jumps to 0:40; "Frame by frame" pauses and
# its next/previous buttons step about one frame (33 ms); the keys "." and "," step too, space plays and pauses;
# A-B: A, then B 3 s later, plays and comes back to A; "Save frame" writes a JPEG to Pictures/Ordo; the frame
# buttons keep 48 dp. Not scriptable from adb: the preview frame while dragging (no accessibility node), pinch zoom
# (adb has no two-finger input): SKIP, by hand. Needs ffmpeg on the host.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-seek
SHOTS=/storage/emulated/0/Pictures/Ordo
clip=01-chapters-$(date +%s)-$$
tmp=$(mktemp -d); trap 'a shell "rm -rf $DIR $SHOTS/${clip}_*"; rm -rf "$tmp"' EXIT
command -v ffmpeg >/dev/null || { echo "SKIP video seek (no ffmpeg on the host)"; exit 0; }

cat > "$tmp/chapters.txt" <<'EOF'
;FFMETADATA1
[CHAPTER]
TIMEBASE=1/1000
START=0
END=20000
title=Anfang
[CHAPTER]
TIMEBASE=1/1000
START=20000
END=40000
title=Mitte
[CHAPTER]
TIMEBASE=1/1000
START=40000
END=60000
title=Schluss
EOF
ffmpeg -v error -f lavfi -i "testsrc=size=1280x720:rate=30:duration=60" -f lavfi -i "sine=frequency=440:duration=60" \
    -i "$tmp/chapters.txt" -map_metadata 2 -map_chapters 2 -map 0 -map 1 -c:v libx264 -preset veryfast -g 30 \
    -pix_fmt yuv420p -c:a aac -shortest "$tmp/${clip}.mp4" || echo "FAIL ffmpeg could not make the clip"
rm "$tmp/chapters.txt"
a shell "rm -rf $DIR; mkdir -p $DIR"
a push "$tmp/." "$DIR/" >/dev/null

wake; grant; a logcat -b crash -c
a shell am force-stop "$PKG"
session() {
    local d; d=$(a shell dumpsys media_session)
    { grep -A25 "id\.video\.[-0-9a-f]* $PKG" <<<"$d" || grep -A25 "package=$PKG" <<<"$d"; } | grep -m1 'state=PlaybackState'
}
pos() { session | grep -oE '[{ ]position=[0-9]+' | head -1 | cut -d= -f2; }
playing() { session | grep -q 'state=PLAYING'; }
not_playing() { ! playing; }
pause() { media_key PAUSE 1.5; }
within() { [ "$1" -ge "$2" ] && [ "$1" -le "$3" ]; }
dp() { echo $(($1 * $(a shell wm density | tail -1 | sed 's/.*: //' | tr -d '\r') / 160)); }
touch_target() {
    local l t r b min; min=$(dp "$2")
    read -r l t r b < <(ui bounds "$1" | head -1) || return 1
    [ $((r - l)) -ge "$min" ] && [ $((b - t)) -ge "$min" ]
}
# The File group can be several swipes away on a landscape phone.
menu() { ui tap "Weitere Optionen|More options" >/dev/null; sleep 1; ui wait "$1" 3 >/dev/null || scroll_to "$1" 6 >/dev/null; ui tap "$1" >/dev/null; sleep 1.5; }

a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
    -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
guard; ui wait ${clip}.mp4 10 >/dev/null
ui tap ${clip}.mp4 >/dev/null
check "the clip opens Ordo's player" wait_on viewer.video.VideoPlayerActivity 8
sleep 2; pause

# 1. Chapters.
menu "Kapitel|Chapters"
check "the chapters sheet lists the first chapter" ui wait "Anfang" 5
check "… and the third" ui has "Schluss"
ui tap "Schluss" >/dev/null; sleep 1.5
p1=$(pos)
check "a tap on the third chapter jumps to 0:40 ($p1 ms)" within "${p1:-0}" 39500 41000

# 2. Frame by frame: pauses, steps about one frame each way.
menu "Einzelbild|Frame by frame"
check "frame by frame shows its next-frame button" ui wait "Nächstes Bild|Next frame" 5
check "the frame buttons keep 48 dp" touch_target "Nächstes Bild|Next frame" 48
check "frame by frame pauses" not_playing
f0=$(pos); ui tap "Nächstes Bild|Next frame" >/dev/null; sleep 1; f1=$(pos)
check "next frame moves about 33 ms ($f0 -> $f1)" within $(( ${f1:-0} - ${f0:-0} )) 20 50
ui tap "Vorheriges Bild|Previous frame" >/dev/null; sleep 1; f2=$(pos)
check "previous frame comes back ($f1 -> $f2)" within $(( ${f1:-0} - ${f2:-0} )) 20 50
ui tap "Einzelbild beenden|End frame by frame" >/dev/null; sleep 1

# 3. Keys: "." and "," step a frame, space plays and pauses.
k0=$(pos); a shell input keyevent KEYCODE_PERIOD; sleep 1; k1=$(pos)
check "the . key steps a frame ($k0 -> $k1)" within $(( ${k1:-0} - ${k0:-0} )) 20 50
a shell input keyevent KEYCODE_COMMA; sleep 1; k2=$(pos) # deliberate: the gesture has to take effect before the value is read (no event to wait for)
check "the , key steps back ($k1 -> $k2)" within $(( ${k1:-0} - ${k2:-0} )) 20 50
a shell input keyevent KEYCODE_SPACE; sleep 1.5
check "space plays" playing
a shell input keyevent KEYCODE_SPACE; sleep 1.5
check "space pauses again" not_playing

# 4. A-B: A here, B about 3 s later; playing on for 5 s comes back to A instead of passing B.
pa=$(pos); menu "Schleifenstart A setzen|Set loop start \\(A\\)"
a shell input keyevent KEYCODE_MEDIA_PLAY; sleep 3; pause # deliberate: 3 s of film between A and B
pb=$(pos); menu "Schleifenende B setzen|Set loop end \\(B\\)"
a shell input keyevent KEYCODE_MEDIA_PLAY; sleep 5; pause # deliberate: long enough to pass B once
p4=$(pos)
check "the A-B loop keeps playback between A and B ($pa .. $pb: $p4 ms)" \
    within "${p4:-0}" $(( ${pa:-0} - 300 )) $(( ${pb:-0} + 300 ))
menu "A-B-Schleife beenden|End A-B loop"
ui tap "Weitere Optionen|More options" >/dev/null
check "after ending the loop the menu offers A again" scroll_to "Schleifenstart A setzen|Set loop start \\(A\\)"
back 1

# 5. Save from pause and from More. Never send the picture to a share target.
save="Bild speichern|Save frame"
view="Ansehen|View"
share="Teilen|Share"
frames() { a shell "ls -1 $SHOTS/${clip}_*.jpg 2>/dev/null" | tr -d '\r'; }
preview_gone() { ! ui has "$view"; }
chooser() { top | grep -qiE 'chooser|resolver'; }
p5=$(pos)
if ui has "$save"; then
    check "pause offers a labelled 48 dp button" touch_target "$save" 48
    ui tap "$save" >/dev/null
else
    read -r w h < <(screen_size)
    check "only a short window may omit the shortcut" test "$h" -lt "$(dp 480)"
    menu "$save"
fi
check_or_abort "preview offers View" ui wait "$view" 8
# Tap at once: each screen read takes 2-3 s and the preview leaves after 8 s. Share is checked below.
ui tap "$view" >/dev/null
check_or_abort "View opens Ordo Images" wait_on viewer.image.ImageViewerActivity 6
back
check_or_abort "Back returns to the player" wait_on viewer.video.VideoPlayerActivity 6
check "pause and position survived View" within "$(pos)" $((p5 - 100)) $((p5 + 100))
check "still paused" not_playing
first=$(frames | head -1)
check "film and milliseconds in the name" grep -Eq "/${clip}_[0-9]+-[0-9]{2}-[0-9]{2}[.][0-9]{3}[.]jpg$" <<<"$first"
if [ -n "$first" ]; then
    a pull "$first" "$tmp/frame.jpg" >/dev/null
    check "JPEG keeps the film dimensions" test "$(ffprobe -v error -select_streams v:0 -show_entries stream=codec_name,width,height -of csv=p=0 "$tmp/frame.jpg")" = mjpeg,1280,720
fi
menu "$save"
check_or_abort "More also shows the preview" ui wait "$share" 6
ui tap "$share" >/dev/null
check_or_abort "Share opens Android's chooser" eventually 6 chooser
back
check_or_abort "Back from Share returns to the player" wait_on viewer.video.VideoPlayerActivity 6
check "a second save keeps both JPEGs" test "$(frames | wc -l)" -eq 2
menu "$save"
check "a fresh preview appears" ui wait "$view" 6
check "the preview disappears by itself" eventually 12 preview_gone

# Galaxy S21, Android 15: the player may attach after the first layout.
echo "SKIP manual seek check: open a portrait clip, swipe immediately and again with controls hidden, in both directions."
echo "     The ring and band stay on the track, clear of the time. The first frame replaces the film icon without moving the card."
echo "SKIP pinch zoom, pan, two-finger tap reset (adb input has no two-finger gestures; check by hand)"
a shell am force-stop "$PKG"
finish
