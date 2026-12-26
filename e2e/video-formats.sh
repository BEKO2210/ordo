#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: timeout=5400 orient=once
# Complete local video format matrix, WRITES: creates /storage/emulated/0/ordo-e2e-video-formats from ffmpeg lavfi
# testsrc2 plus a sine tone, opens every file in VideoPlayerActivity, and removes only that folder again. Supported
# rows must play, report the right duration, seek to 3/4 and continue. ASF/WMV and Ogg/Theora must show Ordo's clean
# format error. ONLY=name1,name2 limits both generation and playback. lib.sh deliberately keeps media muted.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-video-formats
PLAYER=me.zhanghai.android.files.viewer.video.VideoPlayerActivity
tmp=$(mktemp -d)
trap 'a shell "rm -rf $DIR"; rm -rf "$tmp"' EXIT
command -v ffmpeg >/dev/null || { echo "SKIP video format matrix (no ffmpeg on the host)"; exit 0; }

# name|container|video options|audio options. The source size/rate is read from -s:v/-r so lavfi does not
# waste time making 4K frames for a 240p encode. Most clips are 8 s; names ending in -4s and very-short are special.
FORMATS=(
    "h264-baseline-240p|mp4|-c:v libx264 -preset ultrafast -profile:v baseline -pix_fmt yuv420p -s:v 426x240 -r 30|-c:a aac -b:a 96k"
    "h264-main-360p|mp4|-c:v libx264 -preset ultrafast -profile:v main -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a aac -b:a 96k"
    "h264-high-480p|mp4|-c:v libx264 -preset ultrafast -profile:v high -pix_fmt yuv420p -s:v 854x480 -r 30|-c:a aac -b:a 128k"
    "h264-high-720p|mp4|-c:v libx264 -preset ultrafast -profile:v high -pix_fmt yuv420p -s:v 1280x720 -r 30|-c:a aac -b:a 128k"
    "h264-high-1080p|mp4|-c:v libx264 -preset ultrafast -profile:v high -pix_fmt yuv420p -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"
    "h264-high-1080p60|mp4|-c:v libx264 -preset ultrafast -profile:v high -pix_fmt yuv420p -s:v 1920x1080 -r 60|-c:a aac -b:a 128k"
    "h264-high-4k-4s|mp4|-c:v libx264 -preset ultrafast -profile:v high -pix_fmt yuv420p -s:v 3840x2160 -r 30|-c:a aac -b:a 128k"
    "h264-high10-1080p|mkv|-c:v libx264 -preset ultrafast -profile:v high10 -pix_fmt yuv420p10le -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"
    "h264-high422-10bit-1080p|mkv|-c:v libx264 -preset ultrafast -profile:v high422 -pix_fmt yuv422p10le -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"

    "hevc-main-720p|mkv|-c:v libx265 -preset ultrafast -pix_fmt yuv420p -x265-params log-level=error -s:v 1280x720 -r 30|-c:a aac -b:a 128k"
    "hevc-main-1080p|mp4|-c:v libx265 -preset ultrafast -pix_fmt yuv420p -tag:v hvc1 -x265-params log-level=error -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"
    "hevc-main-4k-4s|mkv|-c:v libx265 -preset ultrafast -pix_fmt yuv420p -x265-params log-level=error -s:v 3840x2160 -r 30|-c:a aac -b:a 128k"
    "hevc-main10-1080p|mkv|-c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -x265-params log-level=error -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"
    "hevc-hdr10-1080p|mkv|-c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -color_primaries bt2020 -colorspace bt2020nc -color_trc smpte2084 -x265-params hdr10=1:repeat-headers=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400:log-level=error -s:v 1920x1080 -r 30|-c:a aac -b:a 128k"

    "vp8-720p|webm|-c:v libvpx -deadline realtime -cpu-used 8 -b:v 1M -pix_fmt yuv420p -s:v 1280x720 -r 30|-c:a libvorbis -q:a 4"
    "vp9-p0-720p|webm|-c:v libvpx-vp9 -deadline realtime -cpu-used 8 -row-mt 1 -b:v 1M -pix_fmt yuv420p -s:v 1280x720 -r 30|-c:a libopus -b:a 96k"
    "vp9-p0-1080p|webm|-c:v libvpx-vp9 -deadline realtime -cpu-used 8 -row-mt 1 -b:v 2M -pix_fmt yuv420p -s:v 1920x1080 -r 30|-c:a libopus -b:a 96k"
    "vp9-p0-4k-4s|webm|-c:v libvpx-vp9 -deadline realtime -cpu-used 8 -row-mt 1 -b:v 4M -pix_fmt yuv420p -s:v 3840x2160 -r 30|-c:a libopus -b:a 96k"
    "vp9-p2-10bit-1080p|webm|-c:v libvpx-vp9 -deadline realtime -cpu-used 8 -row-mt 1 -profile:v 2 -b:v 2M -pix_fmt yuv420p10le -s:v 1920x1080 -r 30|-c:a libopus -b:a 96k"

    "av1-8bit-720p-mp4|mp4|-c:v libsvtav1 -preset 12 -crf 45 -pix_fmt yuv420p -tag:v av01 -s:v 1280x720 -r 30|-c:a aac -b:a 96k"
    "av1-8bit-1080p-webm|webm|-c:v libsvtav1 -preset 12 -crf 45 -pix_fmt yuv420p -s:v 1920x1080 -r 30|-c:a libopus -b:a 96k"
    "av1-10bit-1080p-mp4|mp4|-c:v libsvtav1 -preset 12 -crf 45 -pix_fmt yuv420p10le -tag:v av01 -s:v 1920x1080 -r 30|-c:a aac -b:a 96k"
    "av1-10bit-1080p-webm|webm|-c:v libsvtav1 -preset 12 -crf 45 -pix_fmt yuv420p10le -s:v 1920x1080 -r 30|-c:a libopus -b:a 96k"

    "mpeg2-ts|ts|-c:v mpeg2video -q:v 5 -pix_fmt yuv420p -s:v 720x576 -r 25 -f mpegts|-c:a mp2 -b:a 192k"
    # "vob", not "mpeg": that writes MPEG-1 pack headers, whose clock Media3 cannot read (it plays, without a length).
    "mpeg2-ps|mpg|-c:v mpeg2video -q:v 5 -pix_fmt yuv420p -s:v 720x576 -r 25 -f vob|-c:a mp2 -b:a 192k"
    "mpeg4-part2-mp4|mp4|-c:v mpeg4 -q:v 5 -vtag mp4v -pix_fmt yuv420p -s:v 1280x720 -r 30|-c:a aac -b:a 128k"
    "mpeg4-part2-avi|avi|-c:v mpeg4 -q:v 5 -vtag XVID -pix_fmt yuv420p -s:v 1280x720 -r 30|-c:a libmp3lame -b:a 128k"
    "h263-3gp|3gp|-c:v h263 -pix_fmt yuv420p -s:v 352x288 -r 15|-c:a aac -ar 8000 -ac 1 -b:a 32k"
    "msmpeg4v2-avi|avi|-c:v msmpeg4v2 -q:v 5 -vtag MP42 -pix_fmt yuv420p -s:v 640x360 -r 25|-c:a libmp3lame -b:a 128k"
    "msmpeg4v3-avi|avi|-c:v msmpeg4 -q:v 5 -vtag MP43 -pix_fmt yuv420p -s:v 640x360 -r 25|-c:a libmp3lame -b:a 128k"
    "wmv2-avi|avi|-c:v wmv2 -q:v 5 -pix_fmt yuv420p -s:v 640x360 -r 25|-c:a libmp3lame -b:a 128k"

    # Ordo also maps video/wvc1 to its bundled VC-1 decoder (FfmpegVideoDecoder.java). FFmpeg 6.1 has no VC-1
    # encoder, so the no-download lavfi rule makes a generated VC-1 fixture impossible; it remains a real-file check.

    "container-mov|mov|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a aac -b:a 96k"
    "container-m4v|m4v|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30 -f mp4|-c:a aac -b:a 96k"
    # Media3 seeks in FLV by the key frame index of its metadata; without one the file only plays from the start.
    "container-flv|flv|-c:v libx264 -preset ultrafast -g 30 -pix_fmt yuv420p -s:v 640x360 -r 30 -flvflags add_keyframe_index|-c:a aac -b:a 96k"

    "audio-aac|mp4|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a aac -b:a 128k"
    "audio-mp3|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a libmp3lame -b:a 128k"
    "audio-opus|webm|-c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 500k -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a libopus -b:a 96k"
    "audio-vorbis|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a libvorbis -q:a 4"
    "audio-flac|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a flac"
    "audio-ac3|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a ac3 -b:a 192k"
    "audio-ac3-51|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a ac3 -ac 6 -b:a 448k"
    "audio-eac3|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a eac3 -b:a 192k"
    "audio-eac3-71|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a eac3 -b:a 1024k"
    "audio-dts|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a dca -strict -2 -ac 6 -b:a 768k"
    "audio-truehd|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a truehd -strict -2 -ac 6"
    "audio-mp2|ts|-c:v mpeg2video -q:v 5 -pix_fmt yuv420p -s:v 720x576 -r 25 -f mpegts|-c:a mp2 -b:a 192k"
    "audio-pcm|mov|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|-c:a pcm_s16le"

    "rotation-90|mp4|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 1080x1920 -r 30|-c:a aac -b:a 96k"
    "odd-1918x1078|mkv|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 1918x1078 -r 30|-c:a aac -b:a 96k"
    "very-short|mp4|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 320x240 -r 30|-c:a aac -b:a 64k"
    "no-audio|mp4|-c:v libx264 -preset ultrafast -pix_fmt yuv420p -s:v 640x360 -r 30|none"
    "audio-only-mp4|mp4|none|-c:a aac -b:a 128k"

    "subs-external|mp4|special|special"
    "subs-srt-mkv|mkv|special|special"
    "subs-ass-mkv|mkv|special|special"
    "subs-movtext-mp4|mp4|special|special"
)
EXPECT_UNSUPPORTED=(
    # DefaultExtractorsFactory 1.11.1 has no ASF extractor; FFmpeg decoders never receive this WMV2 track.
    "wmv2-asf|asf|-c:v wmv2 -q:v 5 -pix_fmt yuv420p -s:v 640x360 -r 25|-c:a wmav2 -b:a 128k"
    # Blu-ray and camcorder .m2ts puts 4 bytes before every packet (192 bytes); TsExtractor 1.11.1 reads only 188.
    "mpeg2-m2ts|m2ts|-c:v mpeg2video -q:v 5 -pix_fmt yuv420p -s:v 1280x720 -r 25 -mpegts_m2ts_mode 1 -f mpegts|-c:a mp2 -b:a 192k"
    # OggExtractor recognizes Vorbis, Opus and FLAC, not Theora; Ordo intentionally has no Theora video decoder.
    "theora-ogv|ogv|-c:v libtheora -q:v 5 -pix_fmt yuv420p -s:v 640x360 -r 25|-c:a libvorbis -q:a 4"
)

filter_rows() {
    [ -z "${ONLY:-}" ] && return
    mapfile -t FORMATS < <(printf '%s\n' "${FORMATS[@]}" | grep -E "^(${ONLY//,/|})\|")
    mapfile -t EXPECT_UNSUPPORTED < <(printf '%s\n' "${EXPECT_UNSUPPORTED[@]}" | grep -E "^(${ONLY//,/|})\|")
}
filter_rows
[ ${#FORMATS[@]} -gt 0 ] || [ ${#EXPECT_UNSUPPORTED[@]} -gt 0 ] || { echo "SKIP no matrix row matches ONLY=${ONLY:-}"; exit 0; }

duration_for() { case $1 in *-4s) echo 4 ;; very-short) echo 0.5 ;; *) echo 8 ;; esac; }
extension_for() { [ "$1" = asf ] && echo wmv || echo "$1"; } # .wmv routes ASF to VideoPlayerActivity; .asf is application/*.
source_size() { [[ $1 =~ -s:v[[:space:]]+([0-9]+x[0-9]+) ]] && echo "${BASH_REMATCH[1]}" || echo 1280x720; }
source_rate() { [[ $1 =~ -r[[:space:]]+([0-9]+) ]] && echo "${BASH_REMATCH[1]}" || echo 30; }
made=()
make_regular() {
    local name=$1 ext=$2 vopts=$3 aopts=$4 duration size rate output="$tmp/$name.$ext" intermediate
    duration=$(duration_for "$name"); size=$(source_size "$vopts"); rate=$(source_rate "$vopts")
    if [ "$vopts" = none ]; then
        # shellcheck disable=SC2086
        ffmpeg -v error -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=$duration" $aopts "$output"
    elif [ "$aopts" = none ]; then
        # shellcheck disable=SC2086
        ffmpeg -v error -f lavfi -i "testsrc2=size=$size:rate=$rate:duration=$duration" $vopts -an "$output"
    elif [ "$name" = audio-eac3-71 ]; then
        # Feeding an already-labelled 7.1 source works with FFmpeg 6.1; asking its resampler to expand mono with
        # `-ac 8` is rejected before the same encoder is reached.
        # shellcheck disable=SC2086
        ffmpeg -v error -f lavfi -i "testsrc2=size=$size:rate=$rate:duration=$duration" \
            -f lavfi -i "aevalsrc=0.1*sin(2*PI*330*t)|0.1*sin(2*PI*440*t)|0.1*sin(2*PI*550*t)|0.1*sin(2*PI*660*t)|0.1*sin(2*PI*770*t)|0.1*sin(2*PI*880*t)|0.1*sin(2*PI*990*t)|0.1*sin(2*PI*1100*t):s=48000:d=$duration:c=7.1" \
            $vopts $aopts -shortest "$output"
    elif [ "$name" = rotation-90 ]; then
        intermediate="$tmp/$name-unrotated.mp4"
        # FFmpeg writes an MP4 display matrix for rotation only while copying an existing stream.
        # shellcheck disable=SC2086
        ffmpeg -v error -f lavfi -i "testsrc2=size=$size:rate=$rate:duration=$duration" \
            -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=$duration" $vopts $aopts -shortest "$intermediate" &&
            ffmpeg -v error -i "$intermediate" -map 0 -c copy -metadata:s:v:0 rotate=90 "$output"
    else
        # shellcheck disable=SC2086
        ffmpeg -v error -f lavfi -i "testsrc2=size=$size:rate=$rate:duration=$duration" \
            -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=$duration" $vopts $aopts -shortest "$output"
    fi
}

make_subtitles() {
    local base="$tmp/subs-base.mp4"
    ffmpeg -v error -f lavfi -i "testsrc2=size=640x360:rate=30:duration=8" \
        -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=8" -c:v libx264 -preset ultrafast \
        -pix_fmt yuv420p -c:a aac -shortest "$base" || return
    printf '1\n00:00:00,200 --> 00:00:07,800\nOrdo external SRT subtitle\n' > "$tmp/subs-external.srt"
    printf 'WEBVTT\n\n00:00.200 --> 00:07.800\nOrdo external VTT subtitle\n' > "$tmp/subs-external.vtt"
    printf '[Script Info]\nScriptType: v4.00+\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\nStyle: Default,Arial,24,&H00FFFFFF,&H000000FF,&H00000000,&H64000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:00.20,0:00:07.80,Default,,0,0,0,,Ordo external ASS subtitle\n' > "$tmp/subs-external.ass"
    cp "$base" "$tmp/subs-external.mp4"
    printf '1\n00:00:00,200 --> 00:00:07,800\nOrdo embedded SRT subtitle\n' > "$tmp/embedded.srt"
    cp "$tmp/subs-external.ass" "$tmp/embedded.ass"
    ffmpeg -v error -i "$base" -i "$tmp/embedded.srt" -map 0 -map 1 -c copy -c:s srt "$tmp/subs-srt-mkv.mkv" || return
    ffmpeg -v error -i "$base" -i "$tmp/embedded.ass" -map 0 -map 1 -c copy -c:s ass "$tmp/subs-ass-mkv.mkv" || return
    ffmpeg -v error -i "$base" -i "$tmp/embedded.srt" -map 0 -map 1 -c copy -c:s mov_text "$tmp/subs-movtext-mp4.mp4"
}

need_subs=0
for entry in "${FORMATS[@]}"; do [[ $entry == subs-* ]] && need_subs=1; done
[ "$need_subs" = 0 ] || make_subtitles || fail "ffmpeg could not make the subtitle fixtures"

for entry in "${FORMATS[@]}" "${EXPECT_UNSUPPORTED[@]}"; do
    IFS='|' read -r name container vopts aopts <<<"$entry"; ext=$(extension_for "$container")
    if [ "$vopts" = special ]; then
        [ -s "$tmp/$name.$ext" ] && made+=("$name")
        continue
    fi
    if make_regular "$name" "$ext" "$vopts" "$aopts"; then
        made+=("$name")
    else
        fail "ffmpeg could not make $name.$ext"
    fi
done

# Auxiliaries used for a second muxing pass are not test cases and must not reach the device.
rm -f "$tmp/rotation-90-unrotated.mp4" "$tmp/subs-base.mp4" "$tmp/embedded.srt" "$tmp/embedded.ass"

a shell "rm -rf $DIR; mkdir -p $DIR"
a push "$tmp/." "$DIR/" >/dev/null
wake; grant; a logcat -c; a logcat -b crash -c; a shell am force-stop "$PKG"
exec 3>&1

session() {
    local d; d=$(a shell dumpsys media_session)
    { grep -A25 "id\.video\.[-0-9a-f]* $PKG" <<<"$d" || grep -A25 "package=$PKG" <<<"$d"; } |
        grep -m1 'state=PlaybackState'
}
state() { session | grep -oE '\{state=[A-Z_]+' | head -1 | cut -d= -f2; } # not the P of "state=PlaybackState"
# The session stamps its position only now and then; while playing, the position now is the stamp plus the time since
# (as in music-formats.sh).
pos() {
    local line p u now
    line="$(session)"$'\n'"$(a shell cat /proc/uptime)"
    p=$(grep -oE '[{ ]position=[0-9]+' <<<"$line" | head -1 | cut -d= -f2)
    u=$(grep -oE 'updated=[0-9]+' <<<"$line" | cut -d= -f2); now=$(tail -1 <<<"$line" | awk '{ printf "%d", $1 * 1000 }')
    if [ -n "$p" ] && grep -q '{state=PLAYING' <<<"$line"; then echo $((p + now - u)); else echo "$p"; fi
}
playing() { [ "$(state)" = PLAYING ]; }
wait_playing() { local i; for i in $(seq 1 40); do playing && return 0; sleep 0.1; done; return 1; }
seconds() { awk -F: '{ s=0; for (i=1; i<=NF; i++) s=s*60+$i; print s }' <<<"${1//[^0-9:]/}"; }
shown_duration() { local t; t=$(ui texts | awk -F'|' '$2 == "duration" { print $1; exit }'); [ -n "$t" ] && seconds "$t"; }
duration_ok() { local expected=$1 shown; shown=$(shown_duration); [ -n "$shown" ] && awk -v a="$shown" -v b="$expected" 'BEGIN { exit !(a-b <= 1 && b-a <= 1) }'; }
made_format() { local n; for n in "${made[@]}"; do [ "$n" = "$1" ] && return 0; done; return 1; }

open_video() {
    local file=$1 l t r b
    a shell am force-stop "$PKG" # the list keeps its place otherwise, and scroll_to only goes down
    a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
        -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
    guard
    scroll_to "$file" 16 || return 1
    # Avoid ui.py's deliberate 0.5 s post-tap wait: it is the whole duration of the very-short fixture and would make
    # observing its PLAYING state impossible. The bounds still come from the guarded Ordo UI.
    read -r l t r b < <(ui bounds "$file" | head -1) || return 1
    a shell input tap $(((l + r) / 2)) $(((t + b) / 2))
    [ "$file" = very-short.mp4 ] && return 0
    wait_on viewer.video.VideoPlayerActivity 10
}
show_controls() {
    playing && a shell input keyevent KEYCODE_MEDIA_PAUSE >/dev/null
    sleep 0.3
    # At the end of a clip "watch again" takes the button's place, in the middle: a tap there would start it anew.
    if ! ui has "playPause|endReplay"; then
        local W H; read -r W H < <(screen_size); a shell input tap $((W / 2)) $((H / 2)); sleep 0.5
    fi
    ui has "playPause|endReplay"
}
seek_three_quarters() {
    local duration=$1 x1 y1 x2 y2 y target p tolerance
    read -r _ y1 x1 y2 < <(ui bounds elapsed | head -1) || return 1
    read -r x2 _ _ _ < <(ui bounds duration | head -1) || return 1
    y=$(((y1 + y2) / 2)); target=$((x1 + (x2 - x1) * 3 / 4))
    a shell input tap "$target" "$y"; sleep 0.5
    p=$(pos); tolerance=$(awk -v d="$duration" 'BEGIN { t=d*1000*0.20; if (t<1000) t=1000; printf "%d", t }')
    target=$(awk -v d="$duration" 'BEGIN { printf "%d", d*750 }')
    [ -n "$p" ] && [ "$p" -ge $((target - tolerance)) ] && [ "$p" -le $((target + tolerance)) ]
}
plays_on() {
    local before=$1 duration=$2 after st
    a shell input keyevent KEYCODE_MEDIA_PLAY >/dev/null
    if awk -v d="$duration" 'BEGIN { exit !(d < 1) }'; then sleep 0.3; else sleep 1; fi
    # These clips have one key frame, at their start: after a seek the decoder first works through all of it, on a
    # Pixel 9 for up to 2 s at 1080p. A clip of half a second is over and starts anew.
    local i; for i in 1 2 3 4 5 6 7 8; do
        after=$(pos); st=$(state)
        [ -n "$after" ] && { [ "$after" -gt "$before" ] || [ "$st" = STOPPED ]; } && return 0
        [ "$st" = PLAYING ] && awk -v d="$duration" 'BEGIN { exit !(d < 1) }' && return 0
        sleep 0.3
    done
    return 1
}
# On the device, like playback_errors: with the whole log pulled in between, the clip was over before the next step.
decoder_info() {
    local line
    line=$(a shell "logcat -d -v brief 2>/dev/null | grep -v 'adbd *(' | sed -n '/video-formats:$1/,\$p' |
        grep -E 'ffmpegLavc|c2\.[A-Za-z0-9._-]+|OMX\.[A-Za-z0-9._-]+' | tail -1" | tr -d '\r')
    if [ -n "$line" ]; then echo "INFO $1 decoder: ${line#*: }" >&3; else echo "INFO $1 decoder: not named by logcat" >&3; fi
}
fallbacks() { a shell "logcat -d -s OrdoVideoDecoder | grep -c 'now FFmpeg'" | tr -d '\r'; }

play_supported() {
    local name=$1 ext=$2 duration before=0 after seek errors0 errors1 fallback0 fallback1
    duration=$(duration_for "$name"); errors0=$(playback_errors); fallback0=$(fallbacks)
    a shell log -t OrdoE2E "video-formats:$name"
    if ! open_video "$name.$ext"; then fail "$name opens in VideoPlayerActivity"; return; fi
    check "$name: reaches PLAYING" wait_playing
    [ "$name" = very-short ] || before=$(pos)
    check "$name: opens in VideoPlayerActivity" on viewer.video.VideoPlayerActivity
    sleep 0.6; after=$(pos)
    check "$name: position advances" test -n "${after:-}" -a "${after:-0}" -gt "${before:-0}"
    check "$name: controls can be brought up" show_controls # right away: it pauses the clip before its end
    decoder_info "$name"
    check "$name: duration is $duration s (±1 s)" duration_ok "$duration"
    check "$name: a tap seeks to 3/4" seek_three_quarters "$duration"
    seek=$(pos)
    check "$name: plays on after the seek" plays_on "${seek:-0}" "$duration"
    errors1=$(playback_errors); fallback1=$(fallbacks)
    if [ "$errors1" -gt "$errors0" ]; then
        # A platform decoder may fail once and VideoDecoderFallback prepares the same item with FFmpeg.
        check "$name: every transient playback error switched to FFmpeg" test "$fallback1" -gt "$fallback0"
    else
        pass "$name: no playback error"
    fi
    back 2
    check "$name: Back returns to the file list" on filelist.FileListActivity
}

play_unsupported() {
    local name=$1 ext=$2 errors0
    errors0=$(playback_errors)
    if ! open_video "$name.$ext"; then fail "$name opens in VideoPlayerActivity"; return; fi
    check "$name: shows a clear format error" ui wait errorOpenWith 10
    check "$name: never enters PLAYING" eval '! playing'
    check "$name: records the expected playback error" test "$(playback_errors)" -gt "$errors0"
    back 2
    check "$name: Back returns after the error" on filelist.FileListActivity
}

check_subtitle() {
    local name=$1 label=$2 shot="${TMPDIR:-/tmp}/ordo-e2e-$name.png"
    made_format "$name" || return
    open_video "$name.${3}" || { fail "$name opens for its subtitle check"; return; }
    wait_playing; show_controls
    ui tap "Untertitel|Subtitles" >/dev/null; sleep 1
    check "$name: the subtitle track/file is offered" ui has "$label"
    ui tap "$label" >/dev/null; sleep 0.5; back 1
    if screenshot "$shot"; then
        pass "$name: rendered subtitle frame is saved for inspection"
        echo "INFO $name subtitle text screenshot: $shot" >&3
    else
        fail "$name: selected subtitle can be inspected"
    fi
    back 2
}

for entry in "${FORMATS[@]}"; do
    IFS='|' read -r name container _ <<<"$entry"; ext=$(extension_for "$container")
    made_format "$name" || continue
    play_supported "$name" "$ext"
done
for entry in "${EXPECT_UNSUPPORTED[@]}"; do
    IFS='|' read -r name container _ <<<"$entry"; ext=$(extension_for "$container")
    made_format "$name" || continue
    play_unsupported "$name" "$ext"
done

# SubtitleView draws on a canvas, so uiautomator cannot read the cue. As video-subtitles.sh does, select the exact
# source and save the rendered frame; the offered label is still an automated assertion.
check_subtitle subs-external 'subs-external.srt' mp4
check_subtitle subs-external 'subs-external.ass' mp4
check_subtitle subs-external 'subs-external.vtt' mp4
check_subtitle subs-srt-mkv 'Spur 1 · SRT|Track 1 · SRT' mkv
check_subtitle subs-ass-mkv 'Spur 1 · ASS|Track 1 · ASS' mkv
check_subtitle subs-movtext-mp4 'Spur 1 · TX3G|Track 1 · TX3G' mp4

a shell am force-stop "$PKG"
finish
