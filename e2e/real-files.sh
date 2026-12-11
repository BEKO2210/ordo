#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once timeout=2400
# Real downloaded-file corpus, WRITES only /storage/emulated/0/Download/OrdoE2E/real: the corpus is copied there,
# listed, opened in Ordo's image/video/text/PDF viewers, browsed and extracted as archives, compressed again, and
# inspected through Properties. The folder is created at the start and removed by the EXIT trap.

[ "$#" = 2 ] && [ "$2" = --write ] || { echo "usage: e2e/real-files.sh <serial> --write" >&2; exit 2; }

. "$(dirname "$0")/lib.sh" "$@"

CORPUS=${CORPUS:-$HOME/ordo-corpus}
ROOT=/storage/emulated/0/Download/OrdoE2E/real
OUT=$ROOT/out
tmp=$(mktemp -d)
cleanup() {
    a shell am force-stop "$PKG" >/dev/null 2>&1
    a shell "rm -rf '$ROOT'" >/dev/null 2>&1
    rm -rf "$tmp"
}
trap cleanup EXIT

FILES=(
    images/cat-snow.jpg images/sunflower.jpg images/transparency.png images/animated.gif images/example.svg
    images/webp-sample.webp
    videos/bbb-360-10s.mp4 videos/bbb-720-10s.mp4 videos/jellyfish-hevc.mp4 videos/bbb-360-10s.mkv
    videos/bbb-360-10s.webm
    text/pride-and-prejudice.txt text/faust-de.txt docs/sample.pdf
    archives/zlib-1.3.1.zip archives/zlib-1.3.1.tar.gz archives/mixed-umlauts.zip archives/mixed.7z
    archives/password-ordo-test.zip
)
missing=0
for f in SHA256SUMS "${FILES[@]}"; do
    [ -s "$CORPUS/$f" ] || { echo "ABORT: corpus file is missing or empty: $CORPUS/$f" >&2; missing=1; }
done
[ "$missing" = 0 ] || exit 2
if ! (cd "$CORPUS" && sha256sum -c SHA256SUMS >/dev/null); then
    echo "ABORT: $CORPUS/SHA256SUMS does not verify" >&2
    exit 2
fi
command -v unzip >/dev/null || { echo "ABORT: unzip is required on the host" >&2; exit 2; }
command -v tar >/dev/null || { echo "ABORT: tar is required on the host" >&2; exit 2; }

a shell "rm -rf '$ROOT'; mkdir -p '$ROOT/images' '$ROOT/videos' '$ROOT/text' '$ROOT/docs' '$ROOT/archives' \
    '$OUT/mixedzip' '$OUT/zlibtar' '$OUT/passwordzip'"
for f in "${FILES[@]}"; do
    check "the real corpus copy is byte-complete: $f" push_checked "$CORPUS/$f" "$ROOT/$f"
done
check "the corpus checksum list is copied byte-complete" push_checked "$CORPUS/SHA256SUMS" "$ROOT/SHA256SUMS"

export E2E_SEE=12
launch
crash0=$(crashes)
playback_errors0=$(a logcat -d | grep -c "ExoPlayerImplInternal.*Playback error")
exec 3>&1

folder_has() {
    local dir=$1; shift
    open_dir "$ROOT/$dir" || return 1
    local names f; names=$(list_order)
    for f in "$@"; do grep -Fxq "$f" <<<"$names" || return 1; done
}

# In list and grid layouts thumbnailImage is the view that receives the decoded thumbnail. Match it to the row's
# vertical span when accessibility exposes the ImageView; otherwise dumpsys must at least report that visible view.
row_has_thumbnail() {
    local folder=$1 name=$2 ny1 ny2 tx1 ty1 tx2 ty2
    open_dir "$ROOT/$folder" || return 1
    scroll_to "$name" 12 nameText || return 1
    read -r _ ny1 _ ny2 < <(ui bounds "$name" nameText | head -1) || return 1
    while read -r tx1 ty1 tx2 ty2; do
        [ "$ty1" -le "$ny2" ] && [ "$ty2" -ge "$ny1" ] && return 0
    done < <(ui bounds thumbnailImage 2>/dev/null)
    ui visible thumbnailImage
}

check "the image folder lists every downloaded image" folder_has images \
    cat-snow.jpg sunflower.jpg transparency.png animated.gif example.svg webp-sample.webp
check "the video folder lists every downloaded video" folder_has videos \
    bbb-360-10s.mp4 bbb-720-10s.mp4 jellyfish-hevc.mp4 bbb-360-10s.mkv bbb-360-10s.webm
check "the text folder lists both downloaded books" folder_has text pride-and-prejudice.txt faust-de.txt
check "the archive folder lists every downloaded archive" folder_has archives \
    zlib-1.3.1.zip zlib-1.3.1.tar.gz mixed-umlauts.zip mixed.7z password-ordo-test.zip
check "the document folder lists sample.pdf" folder_has docs sample.pdf
check "the real corpus root lists every pushed folder and SHA256SUMS" folder_has "" \
    images videos text docs archives SHA256SUMS
for f in cat-snow.jpg sunflower.jpg transparency.png animated.gif example.svg webp-sample.webp; do
    check "$f has a thumbnail view in the image list" row_has_thumbnail images "$f"
done
for f in bbb-360-10s.mp4 bbb-720-10s.mp4 jellyfish-hevc.mp4 bbb-360-10s.mkv bbb-360-10s.webm; do
    check "$f has a thumbnail view in the video list" row_has_thumbnail videos "$f"
done

open_image() {
    local f=$1
    open_dir "$ROOT/images" || return 1
    scroll_to "$f" 12 nameText && ui tap "$f" nameText >/dev/null || return 1
    wait_on viewer.image.ImageViewerActivity 10 || return 1
    guard
    [ "$(crashes)" = "$crash0" ] || return 1
    back 2
    wait_on filelist.FileListActivity 8 && ui see "$f"
}
for f in cat-snow.jpg sunflower.jpg transparency.png animated.gif example.svg webp-sample.webp; do
    check "$f opens in Ordo's image viewer and Back returns to its list" open_image "$f"
done

video_session() {
    local d; d=$(a shell dumpsys media_session)
    { grep -A25 "id\.video\.[-0-9a-f]* $PKG" <<<"$d" || grep -A25 "package=$PKG" <<<"$d"; } |
        grep -m1 'state=PlaybackState'
}
video_position() { video_session | grep -oE '[{ ]position=[0-9]+' | head -1 | cut -d= -f2; }
video_position_now() {
    local line p updated now
    line="$(video_session)"$'\n'"$(a shell cat /proc/uptime)"
    p=$(grep -oE '[{ ]position=[0-9]+' <<<"$line" | head -1 | cut -d= -f2)
    updated=$(grep -oE 'updated=[0-9]+' <<<"$line" | head -1 | cut -d= -f2)
    now=$(tail -1 <<<"$line" | awk '{ printf "%d", $1 * 1000 }')
    [ -n "$p" ] && [ -n "$updated" ] && [ -n "$now" ] || return 1
    if grep -q 'state=PLAYING' <<<"$line"; then echo $((p + now - updated)); else echo "$p"; fi
}
video_playing() { video_session | grep -q 'state=PLAYING'; }
video_wait_playing() { eventually 10 video_playing; }
video_advances() {
    local p0 p1; p0=$(video_position_now); sleep 1.5 # deliberate: playback time itself is under test
    p1=$(video_position_now)
    [ -n "$p0" ] && [ -n "$p1" ] && [ "$p1" -ge $((p0 + 500)) ]
}
video_controls() {
    local W H
    ui has playPause && return 0
    read -r W H < <(screen_size); a shell input tap $((W / 2)) $((H / 2)); sleep 1 # deliberate: controls fade in
    ui has playPause
}
video_tap_play_pause() { video_controls && ui tap playPause >/dev/null; }
not() { ! "$@"; }
seek_video_middle() {
    local l t r b x p W H
    # Media keys do not reach the video session on the Tab (issue: media button session stays null), so the on-screen
    # button is used.
    video_tap_play_pause || return 1
    eventually 3 not video_playing || return 1
    read -r _ t l b < <(ui bounds elapsed | head -1) || return 1
    read -r r _ _ _ < <(ui bounds duration | head -1) || return 1
    x=$((l + (r - l) / 2))
    a shell input tap "$x" $(((t + b) / 2)); sleep 1.2 # deliberate: wait for the seek to be committed
    p=$(video_position)
    [ -n "$p" ] && [ "$p" -ge 3000 ] && [ "$p" -le 7500 ]
}
open_video_real() {
    local f=$1
    open_dir "$ROOT/videos" || return 1
    scroll_to "$f" 12 nameText && ui tap "$f" nameText >/dev/null || return 1
    wait_on viewer.video.VideoPlayerActivity 10 || return 1
    guard
    video_wait_playing || return 1
    video_advances || return 1
    seek_video_middle || return 1
    video_tap_play_pause || return 1
    video_wait_playing || return 1
    [ "$(crashes)" = "$crash0" ] || return 1
    back 2
    wait_on filelist.FileListActivity 8
}
for f in bbb-360-10s.mp4 bbb-720-10s.mp4 jellyfish-hevc.mp4 bbb-360-10s.mkv bbb-360-10s.webm; do
    check "$f plays, advances, seeks to the middle, and returns to the list" open_video_real "$f"
done

faust_line=$(head -n 30 "$CORPUS/text/faust-de.txt" | tr -d '\r' |
    awk 'length($0) >= 4 && length($0) <= 100 && /[ÄÖÜäöüß]/ { print; exit }')
[ -n "$faust_line" ] || faust_line=$(head -n 40 "$CORPUS/text/faust-de.txt" | tr -d '\r' | awk 'NF { print; exit }')
echo "INFO Faust first-screen line: $faust_line" >&3
open_text() {
    local f=$1 want=${2:-}
    open_dir "$ROOT/text" || return 1
    ui tap "$f" nameText >/dev/null || return 1
    wait_on viewer.text.TextEditorActivity 12 && ui see textEdit || return 1
    if [ -n "$want" ]; then ui texts | grep -Fq "$want" || return 1; fi
    back 2
    wait_on filelist.FileListActivity 8 && ui see "$f" || return 1
    ! ui has "Speichern|Save" button1
}
check "Pride and Prejudice opens read-only in Ordo's text editor and Back needs no save" \
    open_text pride-and-prejudice.txt
check "Faust opens with its UTF-8 umlaut line visible and Back needs no save" open_text faust-de.txt "$faust_line"

open_pdf() {
    open_dir "$ROOT/docs" || return 1
    ui tap sample.pdf nameText >/dev/null || return 1
    wait_on viewer.pdf.PdfViewerActivity 12 || return 1
    guard
    ui see "Seite|Page" || on viewer.pdf.PdfViewerActivity
    back 2
    wait_on filelist.FileListActivity 8 && ui see sample.pdf
}
check "sample.pdf opens in Ordo's PDF viewer and returns to the list" open_pdf

open_archive_root() {
    local f=$1
    open_dir "$ROOT/archives" || return 1
    scroll_to "$f" 10 nameText && ui tap "$f" nameText >/dev/null || return 1
    eventually 15 eval 'on filelist.FileListActivity || on fileaction.ArchivePasswordDialogActivity'
}
archive_has_all() {
    local archive=$1; shift
    open_archive_root "$archive" || return 1
    local names f; names=$(list_order)
    for f in "$@"; do grep -Fxq "$f" <<<"$names" || return 1; done
}
browse_zlib() {
    local archive=$1
    open_archive_root "$archive" || return 1
    scroll_to zlib-1.3.1 8 nameText && ui tap zlib-1.3.1 nameText >/dev/null || return 1
    scroll_to zlib.h 8 nameText && ui has zlib.h nameText
}
check "zlib-1.3.1.zip browses into zlib-1.3.1 and shows zlib.h" browse_zlib zlib-1.3.1.zip
check "zlib-1.3.1.tar.gz browses into zlib-1.3.1 and shows zlib.h" browse_zlib zlib-1.3.1.tar.gz
check "mixed-umlauts.zip displays every umlaut name and nested folder correctly" archive_has_all mixed-umlauts.zip \
    "Ürlaub Fotó.jpg" "Fäust Ünicode.txt" bbb-360-10s.mp4 unter
check "mixed.7z displays every umlaut name and nested folder correctly" archive_has_all mixed.7z \
    "Ürlaub Fotó.jpg" "Fäust Ünicode.txt" bbb-360-10s.mp4 unter

row_menu() {
    local name=$1 mid best=999999 x y x1 y1 x2 y2 d
    scroll_to "$name" 12 nameText || return 1
    read -r _ y1 _ y2 < <(ui bounds "$name" nameText | head -1) || return 1
    mid=$(((y1 + y2) / 2))
    while read -r x1 y1 x2 y2; do
        d=$(((y1 + y2) / 2 - mid)); d=${d#-}
        if [ "$d" -lt "$best" ]; then best=$d; x=$(((x1 + x2) / 2)); y=$(((y1 + y2) / 2)); fi
    done < <(ui bounds menuButton)
    [ "$best" -lt 200 ] || return 1
    a shell input tap "$x" "$y"; sleep 0.8 # deliberate: wait for the row menu animation
}
pui() { E2E_TAP_ANY=1 ui "$@"; }
sheet_open() { top | grep -qiE "chooser|resolver"; }
sheet_pick() {
    local i W H
    read -r W H < <(screen_size)
    for i in $(seq 1 10); do
        pui tap "$1" >/dev/null 2>&1 && return 0
        [ "$i" = 3 ] && { pui tap "Mehr|More" >/dev/null 2>&1; sleep 1.5; continue; }
        a shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 2)) 400; sleep 0.8
    done
    return 1
}
image_inside_zip() {
    open_archive_root mixed-umlauts.zip || return 1
    row_menu "Ürlaub Fotó.jpg" || return 1
    ui tap "Öffnen mit|Open with" >/dev/null || return 1
    eventually 15 sheet_open || return 1
    sheet_pick "Bildbetrachter|Image viewer" || return 1
    wait_on viewer.image.ImageViewerActivity 12 || return 1
    back 2
    wait_on filelist.FileListActivity 8 && ui see "Ürlaub Fotó.jpg"
}
check "the umlaut JPEG opens from inside mixed-umlauts.zip" image_inside_zip

password_archive() {
    extract_into password-ordo-test.zip passwordzip || return 1
    wait_on fileaction.ArchivePasswordDialogActivity 20 || return 1
    ui tap passwordEdit >/dev/null; a shell input text wrong-password; ime_off; ui tap button1 >/dev/null
    eventually 20 eval 'on fileaction.ArchivePasswordDialogActivity && ui has passwordEdit' || return 1
    ui tap passwordEdit >/dev/null; clear_field; a shell input text ordo-test; ime_off; ui tap button1 >/dev/null
    eventually 40 a shell "test \$(find '$OUT/passwordzip' -type f -name 'Ürlaub Fotó.jpg' | wc -l) = 1"
}

extract_into() {
    local archive=$1 dest=$2
    open_dir "$ROOT/archives" || return 1
    scroll_to "$archive" 10 nameText && ui longtap "$archive" nameText >/dev/null || return 1
    sleep 0.8
    ui tap selectionMoreButton >/dev/null; sleep 1.2
    scroll_to "Extrahieren|Extract" 3 >/dev/null
    ui tap "Extrahieren|Extract" >/dev/null; sleep 1
    ui tap "Weitere Optionen|More options" >/dev/null; sleep 1
    ui tap "Gehe hoch|Go up" >/dev/null; sleep 1.2
    ui tap out nameText >/dev/null; sleep 1.2
    ui tap "$dest" nameText >/dev/null; sleep 1.2
    ui see "Hier entpacken|Extract here" && ui tap "Hier entpacken|Extract here" >/dev/null
}
check "the password ZIP rejects a wrong password and accepts ordo-test" password_archive
check "mixed-umlauts.zip starts extraction through Ordo into real/out/mixedzip" extract_into mixed-umlauts.zip mixedzip
check "mixed-umlauts.zip finishes extraction with its umlaut names" eventually 60 a shell \
    "test \$(find '$OUT/mixedzip' -type f -name 'Ürlaub Fotó.jpg' | wc -l) = 1 -a \
     \$(find '$OUT/mixedzip' -type f -name 'Fäust Ünicode.txt' | wc -l) = 1 -a \
     \$(find '$OUT/mixedzip' -type f -path '*/unter/ordner/transparency.png' | wc -l) = 1"
check "zlib-1.3.1.tar.gz starts extraction through Ordo into real/out/zlibtar" extract_into zlib-1.3.1.tar.gz zlibtar
check "zlib-1.3.1.tar.gz finishes extraction with zlib.h" eventually 60 a shell \
    "test \$(find '$OUT/zlibtar' -type f -path '*/zlib-1.3.1/zlib.h' | wc -l) = 1"

mkdir -p "$tmp/mixed-host" "$tmp/zlib-host"
unzip -q "$CORPUS/archives/mixed-umlauts.zip" -d "$tmp/mixed-host"
tar -xzf "$CORPUS/archives/zlib-1.3.1.tar.gz" -C "$tmp/zlib-host"
device_equals_host() {
    local hostroot=$1 devroot=$2 rel=$3 want got device
    want=$(sha256sum "$hostroot/$rel" | awk '{print $1}')
    device=$(a shell "find '$devroot' -type f -path '*/$rel' | head -1" | tr -d '\r')
    [ -n "$device" ] || return 1
    got=$(a shell "sha256sum '$device'" | tr -d '\r' | awk '{print $1}')
    [ -n "$want" ] && [ "$got" = "$want" ]
}
for rel in "Ürlaub Fotó.jpg" "Fäust Ünicode.txt" bbb-360-10s.mp4 unter/ordner/transparency.png; do
    check "the extracted mixed ZIP SHA-256 matches its real member: $rel" \
        device_equals_host "$tmp/mixed-host" "$OUT/mixedzip" "$rel"
done
for rel in zlib-1.3.1/zlib.h zlib-1.3.1/README zlib-1.3.1/CMakeLists.txt; do
    check "the extracted tar.gz SHA-256 matches host tar extraction: $rel" \
        device_equals_host "$tmp/zlib-host" "$OUT/zlibtar" "$rel"
done

create_images_zip() {
    open_dir "$ROOT" || return 1
    scroll_to images 10 nameText && ui longtap images nameText >/dev/null || return 1
    ui tap selectionMoreButton >/dev/null || return 1
    scroll_to "Komprimieren|Compress" 4 && ui tap "Komprimieren|Compress" >/dev/null || return 1
    ui see nameEdit || return 1
    ui tap zipRadio >/dev/null
    ui tap nameEdit >/dev/null; clear_field; a shell input text real-images; ime_off
    ui tap button1 >/dev/null
    eventually 30 a shell "test -s '$ROOT/real-images.zip'"
}
check "Ordo creates real-images.zip from the selected images folder" create_images_zip
a pull "$ROOT/real-images.zip" "$tmp/real-images.zip" >/dev/null 2>&1
check "the ZIP created by Ordo passes unzip -t" unzip -t "$tmp/real-images.zip"
zip_images_equal() {
    python3 - "$tmp/real-images.zip" "$CORPUS/images" <<'PY'
import hashlib, pathlib, sys, zipfile
archive, source = sys.argv[1], pathlib.Path(sys.argv[2])
with zipfile.ZipFile(archive) as z:
    files = [n for n in z.namelist() if not n.endswith('/')]
    expected = sorted(p.name for p in source.iterdir() if p.is_file())
    assert sorted(pathlib.PurePosixPath(n).name for n in files) == expected
    for name in expected:
        member = next(n for n in files if pathlib.PurePosixPath(n).name == name)
        assert hashlib.sha256(z.read(member)).digest() == hashlib.sha256((source / name).read_bytes()).digest()
PY
}
check "the Ordo-created ZIP contains every image with the corpus SHA-256" zip_images_equal

open_properties() {
    local folder=$1 name=$2
    open_dir "$ROOT/$folder" || return 1
    row_menu "$name" || return 1
    scroll_to "Eigenschaften|Properties" 6 && ui tap "Eigenschaften|Properties" >/dev/null || return 1
    ui see "Allgemein|Basic"
}
image_properties() {
    open_properties images cat-snow.jpg || return 1
    ui tap "Bild|Image" >/dev/null || return 1
    eventually 15 eval 'ui texts | grep -qE "[0-9]+ × [0-9]+"'
}
video_properties() {
    open_properties videos bbb-720-10s.mp4 || return 1
    ui tap Video >/dev/null || return 1
    eventually 15 eval 'ui texts | grep -qF "1280 × 720"' || return 1
    ui texts | grep -qE '(^|[^0-9])0?0:10([^0-9]|$)'
}
check "cat-snow.jpg Properties opens its Image tab with pixel dimensions" image_properties
check "bbb-720-10s.mp4 Properties shows 1280 × 720 and about 10 seconds" video_properties

check "the Ordo crash count is unchanged after the real-file matrix" test "$(crashes)" = "$crash0"
check "the real videos add no ExoPlayer playback error" test \
    "$(a logcat -d | grep -c "ExoPlayerImplInternal.*Playback error")" = "$playback_errors0"
echo "INFO real-files: pushed and exercised list thumbnails, viewers, players, archives, extraction, ZIP creation and properties" >&3
echo "INFO selector uncertainty: thumbnailImage can prove the bound thumbnail view, but uninstrumented builds do not expose its decoded bitmap" >&3
finish
