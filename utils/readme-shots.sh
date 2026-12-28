#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# The README pictures, reproducible: screenshots and short clips in German and English, light and dark, phone and
# tablet, on the Android 16 emulator (an AVD of its own, emulator-5580) with sample data only, never a real phone.
#
#   utils/readme-shots.sh <debug apk> [repo to write into]
#   STEPS="music pick" utils/readme-shots.sh ...   only these steps (basics ai settings music video pick editor gallery
#                                                  worlds tablet)
#   DESIGNS=new LANGS=en utils/readme-shots.sh ... only one design (new classic) or language (de en)
#   LANGS="es ja" STEPS=filmset utils/readme-shots.sh ...  the pictures of the promo film in any language of the app
#   OWN_EMULATOR=1 utils/readme-shots.sh ...       use the emulator-5580 you booted yourself and leave it running
#
# Waits until emulator-5580 is free (another run's emulator is never touched), boots it, installs the APK fresh,
# creates its own sample music (six albums with covers), photos and films and nothing else, captures, deletes exactly
# what it created and shuts its emulator down. FILMS names a folder with the films (*.mp4). Writes
# docs/screenshots/{de,en}/*.png and, for the new design, docs/screenshots/{de,en}/new/*.png (phone 540 px, tablet 720 px
# wide) and docs/media/clips/{de,en}-*.webp. Needs adb, ffmpeg (libwebp) and python3 with Pillow.
set -uo pipefail
APK=$(realpath "${1:?usage: $0 <debug apk> [repo]}")
REPO=$(cd "${2:-$(dirname "$0")/..}" && pwd)
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; export PATH=$SDK/platform-tools:$PATH
E=emulator-5580; AVD=${AVD:-ordo-readme}
RAW=$(mktemp -d); DATA=$(mktemp -d)
log() { echo "[$(date +%T)] $*"; }

STEPS=${STEPS:-basics ai settings music video pick editor gallery worlds tablet}
# ---- the emulator: wait for it to be free, then boot our own
[ "${OWN_EMULATOR:-}" = 1 ] || for i in $(seq 720); do
    adb devices | grep -q "^$E" || pgrep -f "avd $AVD" >/dev/null || break
    [ $((i % 20)) = 1 ] && log "waiting for $E to be free"
    sleep 15
done
if [ "${OWN_EMULATOR:-}" != 1 ]; then
    adb devices | grep -q "^$E" && { log "ABORT: $E still busy"; exit 3; }
    log "booting $AVD"
    (setsid "$SDK/emulator/emulator" -avd $AVD -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect \
        -port 5580 > "$RAW/emu.log" 2>&1 &)
    for i in $(seq 100); do [ "$(timeout 5 adb -s $E shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done
    sleep 10
fi

. "$REPO/e2e/lib.sh" "$E"
export E2E_FAST=0
P=$PKG
# Every file this run puts on the emulator, removed again on exit (also on Ctrl-C).
MADE=()
# Other runs' music on this emulator (some covers show a real face) must not appear in the pictures: each folder or
# file that holds it is moved into a hidden folder for the capture and moved back on exit. Nothing of it is deleted.
# The list lives on the emulator, so a run that was killed hard is put right by the next one.
PARK=/sdcard/.ordo-readme-parked
unpark() {
    local unit
    a shell "cat $PARK/list.txt 2>/dev/null" | tr -d '\r' | while IFS= read -r unit; do
        [ -n "$unit" ] && a shell "mkdir -p \"\$(dirname '/sdcard/$unit')\" && mv '$PARK/$unit' '/sdcard/$unit'"
    done
    a shell "rm -f $PARK/list.txt; find $PARK -depth -type d -empty -delete >/dev/null 2>&1"
    a shell "[ -e $PARK ]" && log "WARN: $PARK is not empty, look into it"
}
park() {
    local unit std='^(Music|Download|Podcasts|Ringtones|Alarms|Notifications|Audiobooks|Recordings|Documents|DCIM|Pictures|Movies)/'
    # Android's standard folders stay (moving them is refused); in them the first level below is moved.
    a shell content query --uri content://media/external/audio/media --projection _data | tr -d '\r' |
        sed -n 's#.*_data=/storage/emulated/0/##p' |
        awk -F/ -v std="$std" '{ print ($0 ~ std) ? $1 "/" $2 : $1 }' | sort -u | while IFS= read -r unit; do
            case $unit in *"'"*) log "WARN: not parked (quote in name): $unit"; continue ;; esac
            a shell "mkdir -p \"\$(dirname '$PARK/$unit')\" && mv '/sdcard/$unit' '$PARK/$unit' && echo '$unit' >> $PARK/list.txt"
        done
    a shell "content call --uri content://media --method scan_volume --arg external_primary" >/dev/null 2>&1
    log "parked $(a shell "cat $PARK/list.txt 2>/dev/null" | grep -c .) folders and files with other music"
}
cleanup() {
    local f
    for f in "${MADE[@]}"; do a shell "rm -rf '$f'"; done
    unpark
    a shell "rm -f /sdcard/ordo-readme-*.mp4"
    a shell "content call --uri content://media --method scan_volume --arg external_primary" >/dev/null 2>&1
    a shell wm size reset; a shell wm density reset
    a shell cmd uimode night no
    [ -n "${PIN:-}" ] && a shell locksettings clear --old "$PIN" >/dev/null
    a shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null
    [ "${OWN_EMULATOR:-}" = 1 ] || adb -s $E emu kill >/dev/null 2>&1
    if [ -n "${KEEP_RAW:-}" ]; then mkdir -p "$KEEP_RAW"; cp -r "$RAW/." "$KEEP_RAW/"; fi
    rm -rf "$RAW" "$DATA"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

a uninstall $P >/dev/null 2>&1
# An old dev build is called "Ordo" in the app drawer too and would stand beside ours in the launcher picture.
a uninstall $P.dev >/dev/null 2>&1
a install "$APK" | tail -1
grant
unpark
park

# ---- sample data: six albums with covers, a camera roll, the free Blender films, and the same nine holiday photos
# under a German and an English name
log "making sample data"
python3 "$REPO/utils/readme-sample.py" "$DATA" || { log "ABORT: no sample data"; exit 5; }

# album|artist|cover|year|title;title;title
ALBUMS=(
    "Aurora Drift|Nordlicht Ensemble|aurora|2025|First Light;Glacier Glow;Silent Fjord"
    "Blue Hours|Mara Lind|blue|2024|Smoke Rings;Late Train;Velvet"
    "Desert Bloom|Sandglass|desert|2026|Mirage;Golden Hour;Dune Walk"
    "Midnight Tide|Okeanos|tide|2023|Undertow;Moonwater;Harbour Lights"
    "Neon Avenue|Kito & The Lights|neon|2026|Midnight Drive;Chrome Hearts;Afterglow"
    "Paper Planes|Juno Park|paper|2025|Paper Planes;Sunday;Lemonade Sky"
)
n=0
for row in "${ALBUMS[@]}"; do
    IFS='|' read -r album artist cov year titles <<<"$row"
    mkdir -p "$DATA/music/$album"; track=0
    IFS=';' read -ra list <<<"$titles"
    for title in "${list[@]}"; do
        track=$((track + 1)); n=$((n + 1))
        # Stereo like real music (a mono-only bug once hid stereo songs), 3-4 minutes, the cover embedded.
        ffmpeg -loglevel error -f lavfi -i "sine=frequency=$((180 + n * 11)):duration=$((172 + (n * 37) % 70))" \
            -i "$DATA/$cov.jpg" -map 0 -map 1 -ac 2 -c:a libmp3lame -b:a 32k -c:v mjpeg -disposition:v attached_pic \
            -id3v2_version 3 -metadata title="$title" -metadata artist="$artist" -metadata album="$album" \
            -metadata album_artist="$artist" -metadata track="$track" -metadata date="$year" \
            "$DATA/music/$album/$(printf %02d $track) $title.mp3"
    done
done
for dir in "${ALBUMS[@]%%|*}"; do MADE+=("/sdcard/Music/$dir"); done
MADE+=("/sdcard/Urlaub 2026" "/sdcard/Holiday 2026" "/sdcard/Scans"
    "/sdcard/Download/Ordo 1.2.0.apk" "/sdcard/Download/Tears of Steel (2012) (1).mp4")
while IFS='|' read -r name _; do MADE+=("/sdcard/DCIM/Camera/$name"); done < "$DATA/camera.txt"
for lang in ${LANGS:-de en}; do MADE+=("/sdcard/Documents/Ordo $lang"); done
FILMS=${FILMS:-$HOME/ordo-readme-media/films}
for f in "$FILMS"/*.mp4; do [ -e "$f" ] && MADE+=("/sdcard/Movies/$(basename "$f")"); done
# Only ever remove what this run made: a folder of the same name that is already there stops the run.
for f in "${MADE[@]}"; do a shell "[ -e '$f' ]" && { MADE=(); log "ABORT: $f exists already"; exit 4; }; done
for album_dir in "$DATA"/music/*; do a push "$album_dir" /sdcard/Music/ >/dev/null; done
a push "$DATA/scans" /sdcard/Scans >/dev/null
a shell mkdir -p /sdcard/DCIM/Camera /sdcard/Movies
while IFS='|' read -r name days i; do
    a push "$DATA/camera/$name" /sdcard/DCIM/Camera/ >/dev/null
    a shell "touch -d @$(($(date +%s) - days * 86400 - i * 60 + 3600)) /sdcard/DCIM/Camera/$name"
done < "$DATA/camera.txt"
for f in "$FILMS"/*.mp4; do [ -e "$f" ] && a push "$f" /sdcard/Movies/ >/dev/null; done
# Something to clean up: an old package and a film that was downloaded twice. And a few documents.
a push "$APK" "/sdcard/Download/Ordo 1.2.0.apk" >/dev/null
f="/sdcard/Movies/Tears of Steel (2012).mp4"; a shell "[ -e '$f' ] && cp '$f' '/sdcard/Download/Tears of Steel (2012) (1).mp4'"
for lang in ${LANGS:-de en}; do [ -d "$DATA/documents/$lang" ] || cp -r "$DATA/documents/en" "$DATA/documents/$lang"; done
for lang in ${LANGS:-de en}; do a push "$DATA/documents/$lang" "/sdcard/Documents/Ordo $lang" >/dev/null; done
while IFS='|' read -r de en; do
    # The AI clip moves the photos to Pictures and back; if that undo ever fails, cleanup finds them there too.
    for name in "$de" "$en"; do
        a shell "[ -e '/sdcard/Pictures/$name.jpg' ]" && { log "ABORT: Pictures/$name.jpg exists already"; exit 4; }
        MADE+=("/sdcard/Pictures/$name.jpg")
    done
done < "$DATA/names.txt"
# adb push leaves new files pending in MediaStore (no tags, not counted, no preview) until a scan: one per file.
scan() { a shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "'file:///storage/emulated/0/${1// /%20}'" >/dev/null 2>&1; }
for f in "$DATA"/music/*/*.mp3; do scan "Music/${f#"$DATA"/music/}"; done
for f in "$FILMS"/*.mp4; do [ -e "$f" ] && scan "Movies/$(basename "$f")"; done
while IFS='|' read -r name _; do scan "DCIM/Camera/$name"; done < "$DATA/camera.txt"
scan "Download/Ordo 1.2.0.apk"; scan "Download/Tears of Steel (2012) (1).mp4"
for lang in ${LANGS:-de en}; do for f in "$DATA/documents/$lang"/*.pdf; do scan "Documents/Ordo $lang/$(basename "$f")"; done; done
for i in $(seq 30); do
    [ "$(a shell content query --uri content://media/external/audio/media --projection title \
        --where "\"album IN ('Aurora Drift','Neon Avenue','Paper Planes')\"" 2>/dev/null | grep -c '^Row')" -ge 9 ] && break
    sleep 1
done

# Android's own hint "Viewing full screen" would lie on the film.
a shell settings put secure immersive_mode_confirmations confirmed
# ---- status bar: 12:00, full battery, no notifications
a shell settings put global sysui_demo_allowed 1
demo() { a shell "am broadcast -a com.android.systemui.demo -e command $*" >/dev/null; }
# Set again for every language: after a screen size change System UI can come back with a second SIM in the bar.
statusbar() {
    demo exit; demo enter; demo clock -e hhmm 1200; demo battery -e level 100 -e plugged false
    demo network -e wifi show -e level 4 -e fully true -e mobile hide; demo notifications -e visible false
    # The bar of a freshly started emulator is cut off until it was laid out once more.
    a shell cmd statusbar expand-notifications; sleep 1.5; a shell cmd statusbar collapse; sleep 1
}

# ---- helpers
L=en
SUB=  # "new/" while the new design is on
shot() { sleep "${2:-1}"; mkdir -p "$RAW/$L/$SUB"; a exec-out screencap -p > "$RAW/$L/$SUB$1.png"; log "shot $L/$SUB$1"; }
night() { a shell cmd uimode night "$1"; sleep 2; }
start() { a shell am force-stop $P; sleep 0.5; a shell am start -W "$@" >/dev/null; sleep 3; }
home() { start -n $P/me.zhanghai.android.files.home.HomeActivity; skip_onboarding >/dev/null; sleep 3; }
folder() { start -a android.intent.action.VIEW -d "file://${1// /%20}" -t inode/directory -n $P/me.zhanghai.android.files.filelist.FileListActivity; }
settings() { start -n $P/me.zhanghai.android.files.settings.SettingsActivity; }
library() { start -n $P/me.zhanghai.android.files.viewer.audio.MusicLauncherActivity; }
scroll_to() { local i; for i in 1 2 3 4 5 6; do ui has "$1" && return 0; swipe_up; done; return 1; }
# record NAME SECONDS: screen recording in the background; the caller acts, then calls `record_end NAME`.
# record NAME: screen recording in the background (at most 60 s) until `record_end NAME`.
record() { a shell "screenrecord --bit-rate 6000000 --time-limit 60 /sdcard/ordo-readme-$1.mp4" & REC=$!; sleep 1; }
record_end() {
    sleep 1; a shell pkill -INT screenrecord; wait "$REC"; sleep 1
    mkdir -p "$RAW/$L/$SUB"; a pull "/sdcard/ordo-readme-$1.mp4" "$RAW/$L/$SUB$1.mp4" >/dev/null; a shell rm -f "/sdcard/ordo-readme-$1.mp4"
}
built_in_apps() { settings; ui tap "Eingebaute Apps|Built-in apps" >/dev/null; ui wait "Ordo Musik|Ordo Music" 8 >/dev/null; }
view_mode() { ui tap viewChip >/dev/null || ui tap "Anzeigen und Sortieren|View and sort" >/dev/null; ui tap "$1" >/dev/null; sleep 1
    ui has design_bottom_sheet && a shell input keyevent BACK; sleep 1; }
# pref TYPE KEY VALUE: a setting written into the preferences while the app is stopped (needs a debuggable build). Tapping
# through the settings failed where two entries have the same name in a language.
pref() {
    local entry="<string name=\"$2\">$3</string>"; [ "$1" = int ] && entry="<int name=\"$2\" value=\"$3\" />"
    a shell am force-stop $P; sleep 0.5
    a shell "run-as $P sed -i -E -e 's#<string name=\"$2\">[^<]*</string>##' -e 's#<int name=\"$2\"[^>]*/>##' -e 's#</map>#$entry</map>#' shared_prefs/${P}_preferences.xml"
}
# design new|classic: the new one goes to its own folder of pictures.
design() {
    night no
    if [ "$1" = new ]; then SUB=new/; pref string key_design golden; else SUB=; pref string key_design classic; fi
    log "design $1"
}
# The vault needs a screen lock: a PIN is set only while the vault is shown (cleared on exit too); the three scans
# are moved in on the first pass.
PIN=
FILLED=
vault() {
    a shell locksettings set-pin 4711 | grep -q 4711 || { log "WARN: no PIN set, the vault stays locked"; return; }
    PIN=4711
    if [ -z "$FILLED" ]; then
        folder /storage/emulated/0/Scans
        ui longtap "Backup-Codes.txt" >/dev/null; ui tap "Scan 0314.jpg" >/dev/null; ui tap "Scan 0502.pdf" >/dev/null
        ui tap selectionMoreButton >/dev/null; ui tap "In den Tresor|Move to vault" >/dev/null
        ui tap "Verschieben|Move" >/dev/null; sleep 3; FILLED=1
    fi
    home; { ui tap vaultCard || ui tap "Tresor|Vault" nameText; } >/dev/null 2>&1; sleep 2
    a shell input text "$PIN"; a shell input keyevent ENTER
    shot vault 3
    a shell locksettings clear --old "$PIN" >/dev/null; PIN=
}
# The app drawer shows every installed app: only Ordo's and Ordo Music's cells are cut out and set side by side on
# the drawer's background, so no other app ever shows. Without both cells the picture is left out (the old one stays).
crop_launcher() {
    local f="$RAW/$L/${SUB}launcher.png" o m
    o=$(ui bounds Ordo | tail -1); m=$(ui bounds "Ordo Music|Ordo Musik" | tail -1)
    [ -n "$o" ] && [ -n "$m" ] || { log "WARN: launcher icons not found, picture left out"; rm -f "$f"; return; }
    # shellcheck disable=SC2086 # the two boxes are four numbers each
    python3 -c '
import sys
from PIL import Image
f, box = sys.argv[1], list(map(int, sys.argv[2:]))
shot = Image.open(f).convert("RGB")
cells = [shot.crop(box[i:i + 4]) for i in (0, 4)]
pad = 60
out = Image.new("RGB", (sum(c.width for c in cells) + 3 * pad, max(c.height for c in cells) + 2 * pad),
                shot.getpixel((5, shot.height // 2)))
for i, c in enumerate(cells):
    out.paste(c, (pad + i * (cells[0].width + pad), pad))
out.save(f)' "$f" $o $m
}
tap_colour() { # ROW SWATCH: the swatch below the row's title
    local title_y x1 y1 x2 y2
    title_y=$(ui bounds "$1" | tail -1 | awk '{print $4}')
    read -r x1 y1 x2 y2 < <(ui bounds "$2" | awk -v t="$title_y" '$2 > t' | head -1)
    a shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); sleep 1.5
}

# ---- other languages than German and English (the promo film): the steps name labels as "German|English"; `ui` adds what the
# app calls the English one in language L, looked up in the resources.
declare -A LABEL=()
labels() { # LANG FOLDER...
    LABEL=(); shift
    [ $# = 0 ] && return
    local english other
    while IFS=$'\t' read -r english other; do LABEL[$english]=$other; done < <(python3 - "$REPO/app/src/main/res" "$@" <<'PY'
import glob, sys, xml.etree.ElementTree as ET
res, folders = sys.argv[1], sys.argv[2:]
def load(folder):
    out = {}
    for file in sorted(glob.glob(f"{res}/{folder}/*.xml")):
        for e in ET.parse(file).getroot():
            if e.tag == "string": out[e.get("name")] = "".join(e.itertext())
            elif e.tag == "string-array":
                for i, item in enumerate(e.findall("item")): out[f"{e.get('name')}:{i}"] = "".join(item.itertext())
    return out
clean = lambda text: text.replace("\\'", "'").replace('\\"', '"').strip()
english, other = load("values"), {}
for folder in folders: other.update(load(folder))
found = {}
for name, text in english.items():
    if name in other and clean(other[name]) != clean(text): found.setdefault(clean(text), []).append(clean(other[name]))
for text, names in found.items():
    if text and not any(c in text + "".join(names) for c in "\t\n|"): print(text, "|".join(dict.fromkeys(names)), sep="\t")
PY
)
}
eval "$(declare -f ui | sed '1s/^ui /plain_ui /')"
ui() {
    local args=() a part
    for a in "$@"; do
        if [ ${#LABEL[@]} -gt 0 ]; then
            while IFS= read -r part; do [ -n "$part" ] && [ -n "${LABEL[$part]:-}" ] && a="$a|${LABEL[$part]}"; done <<<"${a//|/$'\n'}"
        fi
        args+=("$a")
    done
    plain_ui "${args[@]}"
}

# ---- the steps, each in German and English
basics() { # home, storage, files, analysis, backup, vault: light
    night no
    home; shot home 2
    swipe_up; shot storage 1
    folder "/storage/emulated/0/$PHOTOS"; view_mode "Raster|Grid"; shot files 2
    view_mode "Liste|List"
    home; swipe_up; ui tap analyzeButton >/dev/null; ui wait "Deine Dateien|Your files" 120 >/dev/null; shot analysis 3
    swipe_up; swipe_up; shot cleanup 1
    home; open_backup >/dev/null; shot backup 2
    vault
}

ai() { # home and the plan (dark), then a clip of plan, confirm, undo
    night yes
    home; shot home-dark 2
    local answer="{\"action\":\"move\",\"source\":\"$PHOTOS\",\"destination\":\"Pictures\",\"kinds\":[\"image\"]}"
    ask() { a shell am start -W --activity-clear-task -n "$P/me.zhanghai.android.files.ai.DebugAiActivity" \
        --es text "'$AI_TEXT'" --es answer "'$answer'" >/dev/null; ui wait confirmButton 10 >/dev/null; }
    a shell am force-stop $P; ask; shot ai 1
    # A screen read takes seconds while recording: the confirm button is tapped where it was the first time.
    local x1 y1 x2 y2; read -r x1 y1 x2 y2 < <(ui bounds confirmButton | head -1)
    a shell am force-stop $P; a shell input keyevent HOME; sleep 2  # the clip starts on Ordo, not on the launcher
    a shell am start -W -n $P/me.zhanghai.android.files.home.HomeActivity >/dev/null; sleep 3
    record ai-command
    ask; sleep 2
    a shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); ui wait "Rückgängig|Undo" 8 >/dev/null; sleep 1.5
    ui tap "Rückgängig|Undo" >/dev/null; sleep 3
    record_end ai-command
    [ "$(a shell "ls '/sdcard/$PHOTOS' | wc -l" | tr -d '\r ')" = 9 ] || log "WARN: undo left $PHOTOS incomplete"
}

settings_shots() { # overview, appearance, icon colours, the app drawer with recoloured icons: light
    night no
    settings; shot settings 1
    ui tap "Aussehen|Appearance" >/dev/null; shot appearance 1.5
    a shell input keyevent BACK; sleep 1
    built_in_apps
    ui checked "Ordo Musik|Ordo Music" || { ui tap "Ordo Musik|Ordo Music" title >/dev/null; sleep 2; }
    swipe_up; swipe_up
    tap_colour "Ordo" "Icon-Farbe Lila|Icon colour Violet"; sleep 6
    tap_colour "Ordo Musik|Ordo Music" "Icon-Farbe Grün|Icon colour Green"; sleep 1
    shot icon-colours 6  # after the snackbar about the new colour has gone
    a shell input keyevent HOME; sleep 3
    read -r W H < <(screen_size)
    a shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 5)) 400
    shot launcher 3
    crop_launcher
    a shell input keyevent HOME; sleep 1
    # back to the defaults: Ordo blue, the music icon off
    built_in_apps; swipe_up; swipe_up
    tap_colour "Ordo" "Icon-Farbe Blau|Icon colour Blue"; sleep 6
    tap_colour "Ordo Musik|Ordo Music" "Icon-Farbe Blau|Icon colour Blue"
    swipe_down; swipe_down
    ui checked "Ordo Musik|Ordo Music" && ui tap "Ordo Musik|Ordo Music" title >/dev/null
}

# No picture of "Play on": it lists the real devices of the network the emulator is in.
music() { # library, player (light); albums, player, Sound and the clips (dark)
    night no
    library; ui wait "First Light" 10 >/dev/null
    ui tap "First Light" >/dev/null; wait_on viewer.audio.AudioPlayerActivity 8; sleep 4
    a shell input keyevent KEYCODE_MEDIA_PAUSE; shot player 2
    a shell input keyevent BACK; sleep 2
    shot library-songs 1.5
    ui tap "Alben|Albums" >/dev/null; shot library-albums 2
    ui tap "Aurora Drift" >/dev/null; shot album 2
    a shell input keyevent BACK; sleep 1.5
    ui tap "Interpreten|Artists" >/dev/null; shot library-artists 2

    night yes
    library; ui tap "Alben|Albums" >/dev/null; shot library-albums-dark 2
    record music
    swipe_up; swipe_down; ui tap "Desert Bloom" >/dev/null; sleep 2
    ui tap "Golden Hour" >/dev/null; wait_on viewer.audio.AudioPlayerActivity 8; sleep 4
    record_end music
    a shell input keyevent KEYCODE_MEDIA_PAUSE; shot player-dark 2
    ui tap actionSound >/dev/null; ui wait "Equalizer" 5 >/dev/null; sleep 1
    ui checked Equalizer || ui tap equalizerEnabled >/dev/null; sleep 0.5
    ui tap "Bass" >/dev/null; shot sound 1.5
    record sound
    for p in "Höhen|Treble" "Gesang|Vocal" "Bass"; do ui tap "$p" >/dev/null; sleep 1.5; done
    swipe_up; swipe_up; sleep 1
    record_end sound
    shot sound-effects 1
    a shell input keyevent BACK; sleep 1; a shell input keyevent BACK; sleep 1
}

pick() { # Ordo picking a file for an upload in another app: light
    night no
    a shell am force-stop $P
    a shell am start -W -a android.intent.action.GET_CONTENT -c android.intent.category.OPENABLE -t "audio/*" \
        -n "$P/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null; sleep 3
    ui tap "Music" >/dev/null; sleep 1.5; ui tap "Neon Avenue" >/dev/null; shot pick 2
    a shell am force-stop $P
}

tablet() { # 320 dpi: home and analysis upright (1600x2560), albums across (2560x1600, dark)
    a shell wm size 1600x2560; a shell wm density 320; sleep 3; statusbar
    night no
    home; shot tablet-home 3
    swipe_up; ui tap analyzeButton >/dev/null; ui wait "Deine Dateien|Your files" 120 >/dev/null; shot tablet-analysis 3
    a shell wm size 2560x1600; sleep 3; statusbar
    night yes
    library; ui tap "Alben|Albums" >/dev/null; shot tablet-albums 2
    a shell wm size reset; a shell wm density reset; sleep 3; statusbar
}

# tool TAB: the editor's tab, scrolled into view along its sideways row when it is not on the screen yet.
tool() {
    local i x1 y1 x2 y2 from to
    # The new design puts a tool's own bar in the place of the row: "Done" brings the row back.
    ui has toolScroll || ui has "Werkzeuge|Tools" || { ui tap "Fertig|Done" >/dev/null || ui tap "Abbrechen|Cancel" >/dev/null; sleep 1; }
    for i in 1 2 3 4 5 6; do ui tap "$1" >/dev/null && { sleep 1.5; return 0; }
        read -r x1 y1 x2 y2 < <(ui hscrollbounds "toolScroll|Licht|Light|Looks|Filter|KI|AI" | head -1)
        [ -n "$y2" ] || return 1
        # from the middle, not the edge: a swipe from the edge is the system back gesture
        from=$(((x1 + 3 * x2) / 4)) to=$(((3 * x1 + x2) / 4))
        [ $i -gt 2 ] && { x1=$from; from=$to; to=$x1; }  # not to the right of here: look on the other side
        a shell input swipe $from $(((y1 + y2) / 2)) $to $(((y1 + y2) / 2)) 400; sleep 1
    done; return 1
}
editor() { # the picture editor: light, colour, curves, a local area and the looks (dark, like the editor itself)
    night yes
    folder "/storage/emulated/0/$PHOTOS"
    ui tap "Bergsee.jpg|Mountain lake.jpg" >/dev/null; sleep 3
    ui tap "Bearbeiten|Edit" >/dev/null || { ui tap "Weitere Optionen|More options" >/dev/null; ui tap "Bearbeiten|Edit" >/dev/null; }
    ui wait "Zuschnitt|Crop" 10 >/dev/null
    tool "Licht|Light"; ui tap "Belichtung|Exposure" >/dev/null; for i in 1 2 3; do ui tap plus >/dev/null; done
    shot editor-light 1.5
    tool "Farbe|Colour"; shot editor-color 1
    tool "Kurven|Curves"
    local x1 y1 x2 y2; read -r x1 y1 x2 y2 < <(ui bounds "Kurven|Curves" |
        awk '{ a = ($3 - $1) * ($4 - $2); if (a > m) { m = a; l = $0 } } END { print l }')  # the biggest one is the graph itself
    if [ -n "$SUB" ] && [ -n "$y2" ]; then  # a gentle S, at a quarter and three quarters of the line
        a shell input swipe $((x1 + (x2 - x1) / 4)) $((y2 - (y2 - y1) / 4)) $((x1 + (x2 - x1) / 4)) $((y2 - (y2 - y1) / 6)) 300; sleep 0.6
        a shell input swipe $((x2 - (x2 - x1) / 4)) $((y1 + (y2 - y1) / 4)) $((x2 - (x2 - x1) / 4)) $((y1 + (y2 - y1) / 6)) 300
    else
        a shell input swipe 386 1915 386 1965 300; sleep 0.6; a shell input swipe 680 1620 680 1555 300
    fi
    shot editor-curves 1
    if [ -n "$SUB" ]; then  # the first question of the new tool, then the studio of the picture AI
        tool "Nur ein Teil|Only a part"; ui tap "Kreis, z. B. Gesicht|Circle, e.g. a face" >/dev/null; shot editor-local 2
        tool "KI|AI"; shot editor-ai 3
    else
        tool "Bereich|Local"; ui tap "Radialer Verlauf|Radial gradient" >/dev/null; shot editor-local 2
    fi
    tool "Looks|Filter|Filters"; ui tap "Warm" >/dev/null; shot editor-looks 2.5
    a shell input keyevent BACK; sleep 1; ui has "Verwerfen|Discard" || a shell input keyevent BACK; ui tap "Verwerfen|Discard" >/dev/null; sleep 1  # the sample photo stays as it was
}
gallery() { # Ordo Bilder: the timeline, then three photos selected with share and delete (light)
    night no
    home; ui tap "Bilder|Images" >/dev/null; sleep 3
    shot gallery 1
    read -r W H < <(screen_size)
    a shell input swipe $((W / 6)) $((H * 2 / 5)) $((W / 6)) $((H * 2 / 5)) 900; sleep 1
    # The first photo of a day covers two columns in the new design, so the other two are beside and below it.
    a shell input tap $((W * 5 / 6)) $((H * 2 / 5)); sleep 0.5; a shell input tap $((W / 2)) $((H * 13 / 20))
    shot gallery-selection 1.5
    a shell input keyevent BACK; sleep 1
}

video() { # Ordo Video: the library (light), a film with its controls and the same film on the whole screen
    night no
    start -n $P/me.zhanghai.android.files.viewer.video.VideoLauncherActivity; shot video-library 6
    ui tap "Sintel (2010)|Sintel" >/dev/null; sleep 5
    # across, near the end of the film: the golden cliff
    a shell settings put system accelerometer_rotation 0; a shell settings put system user_rotation 1; sleep 3
    read -r W H < <(screen_size)
    a shell input tap $((W / 2)) $((H / 3)); sleep 1
    read -r x1 y1 x2 y2 < <(ui bounds seekBar | tail -1)
    [ -n "$y2" ] && { a shell input tap $((x1 + (x2 - x1) * 787 / 1000)) $(((y1 + y2) / 2)); sleep 4; a shell input keyevent KEYCODE_MEDIA_PAUSE; }
    shot video-player 8  # the note "Picture enhancement paused" of a slow emulator is gone by then
    a shell settings put system user_rotation 0; a shell input keyevent BACK; sleep 1
}
# world NUMBER: the colour world as if it had been chosen in the sheet (0: Ordo's own colours).
world() { pref int key_colour_world "$1"; }
worlds() { # the colour worlds of the new design: the sheet, then home in three of them, light and dark
    [ "$SUB" = new/ ] || return
    settings; ui tap "Aussehen|Appearance" >/dev/null; sleep 1; ui tap "Farbwelt|Colour world" >/dev/null; shot colour-world 2
    a shell input keyevent BACK; sleep 1
    local i=0 number
    for number in 888888 555 60000; do
        i=$((i + 1)); world $number
        night no; home; shot world-$i 2
        night yes; home; shot world-$i-dark 2
    done
    world 0; night no
}

filmset() { # what the promo film shows, in one go; the classic design only needs home
    if [ -z "$SUB" ]; then night no; home; shot home 2; night yes; home; shot home-dark 2; night no; return; fi
    night no
    home; shot home 2; swipe_up; shot storage 1
    folder "/storage/emulated/0/$PHOTOS"; view_mode "Raster|Grid"; shot files 2; view_mode "Liste|List"
    home; swipe_up; ui tap analyzeButton >/dev/null; ui wait "Deine Dateien|Your files" 120 >/dev/null; shot analysis 3
    swipe_up; swipe_up; shot cleanup 1
    home; open_backup >/dev/null; shot backup 2
    vault
    settings; shot settings 1
    library; ui tap "Alben|Albums" >/dev/null; shot library-albums 2
    ui tap "Aurora Drift" >/dev/null; shot album 2
    start -n $P/me.zhanghai.android.files.viewer.video.VideoLauncherActivity; shot video-library 6
    home; ui tap "Bilder|Images" >/dev/null; sleep 3; shot gallery 1
    night yes
    home; shot home-dark 2
    a shell am force-stop $P
    a shell am start -W --activity-clear-task -n "$P/me.zhanghai.android.files.ai.DebugAiActivity" --es text "'$AI_TEXT'" \
        --es answer "'{\"action\":\"move\",\"source\":\"$PHOTOS\",\"destination\":\"Pictures\",\"kinds\":[\"image\"]}'" >/dev/null
    ui wait confirmButton 10 >/dev/null; shot ai 1
    library; ui tap "Alben|Albums" >/dev/null; sleep 1; swipe_up; swipe_down; ui tap "Desert Bloom" >/dev/null; sleep 2
    ui tap "Golden Hour" >/dev/null; wait_on viewer.audio.AudioPlayerActivity 8; sleep 4
    a shell input keyevent KEYCODE_MEDIA_PAUSE; shot player-dark 2
    ui tap actionSound >/dev/null; ui wait "Equalizer" 5 >/dev/null; sleep 1
    ui checked Equalizer || ui tap equalizerEnabled >/dev/null; sleep 0.5
    ui tap "Bass" >/dev/null; shot sound 1.5
    editor
    worlds
    a shell wm size 1600x2560; a shell wm density 320; sleep 3; statusbar
    night no; home; shot tablet-home 3
    a shell wm size reset; a shell wm density reset; sleep 3; statusbar
}

launch 8 >/dev/null 2>&1
# photos LANG: only that language's holiday folder is on the device, so no screen shows the other one.
photos() {
    local col=$([ "$1" = de ] && echo 1 || echo 2) other=$([ "$1" = de ] && echo "Holiday 2026" || echo "Urlaub 2026")
    a shell "rm -rf '/sdcard/$other'; mkdir -p '/sdcard/$PHOTOS'"
    cut -d'|' -f$col "$DATA/names.txt" | while IFS= read -r name; do a push "$DATA/photos/$name.jpg" "/sdcard/$PHOTOS/" >/dev/null; scan "$PHOTOS/$name.jpg"; done
}
for L in ${LANGS:-de en}; do
    PHOTOS="Holiday 2026"; AI_TEXT="Move all photos from Holiday 2026 to Pictures"
    case $L in
        de) TAG=de-DE; labels de; PHOTOS="Urlaub 2026"; AI_TEXT="Verschiebe alle Fotos aus Urlaub 2026 nach Pictures" ;;
        en) TAG=en-US; labels en ;;
        zh-CN) TAG=zh-CN; labels $L values-zh-rCN ;;
        zh-TW) TAG=zh-TW; labels $L values-zh-rTW ;;
        id) TAG=id-ID; labels $L values-in ;;
        pt) TAG=pt-BR; labels $L values-pt values-pt-rBR ;;
        *) TAG=$L; labels $L "values-$L" ;;
    esac
    a shell cmd locale set-app-locales $P --locales $TAG
    photos $L; statusbar
    for look in ${DESIGNS:-new classic}; do
        design "$look"
        for step in $STEPS; do log "step $L/$SUB$step"; [ $step = settings ] && step=settings_shots; $step; done
    done
done
a shell am force-stop $P
log "crashes: $(crashes)"

# ---- finish: phone shots 540 px wide, tablet 720 px, 256-colour PNG; clips as animated WebP, 360 px, 12 fps
log "processing"
python3 - "$RAW" "$REPO" <<'PY'
import pathlib, sys
from PIL import Image
raw, repo = map(pathlib.Path, sys.argv[1:])
for f in sorted(raw.rglob("*.png")):
    img = Image.open(f).convert("RGB")
    width = 960 if img.width > img.height >= 1500 else 720 if img.width >= 1500 else 540
    img = img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)
    dest = repo / "docs/screenshots" / f.relative_to(raw)
    dest.parent.mkdir(parents=True, exist_ok=True)
    img.quantize(256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.FLOYDSTEINBERG).save(dest, optimize=True)
    print(dest.relative_to(repo), dest.stat().st_size // 1024, "kB")
PY
mkdir -p "$REPO/docs/media/clips"
find "$RAW" -name '*.mp4' | sort | while IFS= read -r f; do
    name=${f#"$RAW"/}; L=${name%%/*}; name=${name#*/}; name=${name%.mp4}; name=${name//\//-}
    ffmpeg -nostdin -loglevel error -y -i "$f" -vf "fps=12,scale=360:-2:flags=lanczos" -an -c:v libwebp_anim -q:v 55 \
        -compression_level 6 -loop 0 "$REPO/docs/media/clips/$L-$name.webp"
    log "clip $L-$name $(($(stat -c %s "$REPO/docs/media/clips/$L-$name.webp") / 1024)) kB"
done
log FERTIG
