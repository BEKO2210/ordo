#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: needs=net timeout=3600 orient=once
# Picture editor's AI tool on a real device, WRITES: creates /storage/emulated/0/ordo-e2e-ai with a 3 MP JPEG (a.jpg:
# an orange vase on a plain wall and a small dark ball as the distractor, drawn by Pillow on the host) and downloads
# the picture models from Hugging Face over Wi-Fi (Tab S9 Ultra ~340 MB, smaller devices less). Picture models of an
# earlier run are deleted first, so every model goes through the download dialog; the suite ends with the app's own
# "Remove AI models" and its cleanup deletes whatever is left (run-as), so no picture model stays on the device.
# Each step accepts the download dialog, waits until the model's files sit checked in the app's private folder, runs
# the step and checks its copy next to the original; it prints INFO lines with the download, run and save seconds and
# the peak PSS of Ordo (dumpsys meminfo every 2 s while the model runs):
#  1 Tap to select (MobileSAM): a tap on the vase turns "Save cut-out" on; a-freigestellt.png has alpha, the vase
#    opaque, the corners clear.
#  2 Find subject (BiRefNet_lite from 6 GB of memory, u2netp below): the same for a-freigestellt-2.png.
#  3 Remove object (MI-GAN): a stroke over the ball; a-entfernt.jpg differs from a.jpg only around the stroke, and the
#    ball is gone (it now looks like the wall).
#  4 "Best quality" (LaMa) only where the switch is offered (8 GB); otherwise its hint must say why. a-entfernt-2.jpg
#    as in 3.
#  5 Upscale ×4 (Real-ESRGAN): a-x4.jpg is four times the input capped at 2 MP (1632 × 1224 → 6528 × 4896) and looks
#    like the original.
#  6 "Remove AI models" with its confirmation empties the models folder.
# Needs a debug build (the models folder is app-private) and Pillow on the host. An offline download is not tested.
. "$(dirname "$0")/lib.sh" "$@"
is_debuggable || { echo "SKIP: needs a debug build"; exit 0; }
python3 -c "import PIL" 2>/dev/null || { echo "SKIP image AI (Pillow is missing on the host)"; exit 0; }
DIR=/storage/emulated/0/ordo-e2e-ai
VIEWER=me.zhanghai.android.files.viewer.image.ImageViewerActivity
MODELS=no_backup/image-ai-models
EXT=/storage/emulated/0/Android/data/$PKG/files/models
# File name and size of every model part, read from the app's own pinning, so a new model version needs no edit here.
declare -A SIZE
while read -r n s; do SIZE[$n]=${s//_/}; done < <(sed -n 's/.*part("\([^"]*\.onnx\)", "[^"]*", \([0-9_]*\)L.*/\1 \2/p' \
    "$HERE/../app/src/main/java/me/zhanghai/android/files/editor/image/ai/ImageAiModel.kt")
[ "${#SIZE[@]}" -ge 7 ] || { echo "ABORT: model sizes not found in ImageAiModel.kt"; exit 3; }
NAMES="${!SIZE[*]}"
tmp=$(mktemp -d)
PSS_PID=""
# drop_models: every picture model, its download and its download ids; never the command model next to them.
# shortcut: a DownloadManager job still running when the suite stops finishes into $EXT; the next run deletes it.
drop_models() { a shell "run-as $PKG sh -c 'rm -rf $MODELS shared_prefs/image_ai_models.xml; cd $EXT 2>/dev/null && rm -f $NAMES'" >/dev/null 2>&1; }
cleanup() {
    [ -z "$PSS_PID" ] || kill "$PSS_PID" 2>/dev/null
    a shell am force-stop "$PKG"
    drop_models
    a shell "rm -rf $DIR"; rm -rf "$tmp"
}
trap cleanup EXIT

# One file for the picture and its checks, so both use the same geometry.
cat > "$tmp/pic.py" <<'PY'
import math
import sys
from PIL import Image, ImageChops, ImageDraw, ImageStat

W, H = 2000, 1500                 # 3 MP: the upscaler's 2 MP cap applies
VASE = (0.40, 0.56)               # centre of the vase's body, fractions of W and H
BALL = (0.82, 0.22, 24)           # the distractor: centre (fractions) and radius in pixels
STROKE = 0.04                     # the eraser stroke runs from the ball's centre ± this fraction of W
BRUSH = 0.08 * min(W, H) / 2      # stroke radius: the editor's default brush (0.08 of the short side)
MAX_INPUT = 2_000_000             # ImageAi.UPSCALE_MAX_INPUT


def make(path):
    img = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(img)
    for y in range(H):            # a plain wall, a little lighter at the top
        v = 232 - 22 * y // H
        d.line([(0, y), (W, y)], fill=(v, v - 3, v - 8))
    cx, cy = VASE[0] * W, VASE[1] * H
    d.rectangle([cx - 90, cy - 560, cx + 90, cy - 300], fill=(196, 86, 38))   # neck
    d.ellipse([cx - 130, cy - 590, cx + 130, cy - 530], fill=(210, 100, 48))  # rim
    for i in range(60):           # body, lit from the upper left
        k = i / 59
        rx, ry, ox, oy = 320 * (1 - k), 400 * (1 - k), -90 * k, -120 * k
        d.ellipse([cx + ox - rx, cy + oy - ry, cx + ox + rx, cy + oy + ry],
                  fill=(int(190 + 55 * k), int(80 + 70 * k), int(35 + 45 * k)))
    bx, by, r = BALL[0] * W, BALL[1] * H, BALL[2]
    d.ellipse([bx - r, by - r, bx + r, by + r], fill=(35, 45, 120))
    img.save(path, "JPEG", quality=92)


def cutout(orig, out):
    alpha = out.convert("RGBA").getchannel("A")
    centre = alpha.getpixel((int(VASE[0] * W), int(VASE[1] * H)))
    corners = [alpha.getpixel((int(fx * W), int(fy * H))) for fx, fy in ((.04, .04), (.96, .96), (.04, .96))]
    clear = sum(alpha.histogram()[:128]) / (W * H)
    print(f"{out.mode} {out.size[0]}x{out.size[1]}, alpha vase {centre}, corners {corners}, clear {clear:.0%}")
    return (out.size == (W, H) and (out.mode in ("RGBA", "LA", "PA") or "transparency" in out.info)
            and centre >= 200 and max(corners) <= 40 and .6 <= clear <= .97)


def erase(orig, out):
    out = out.convert("RGB")
    if out.size != (W, H):
        print(f"size {out.size}")
        return False
    bx, by, r = BALL[0] * W, BALL[1] * H, BALL[2]
    margin = 32                   # JPEG blocks and the stroke's start lying a screen pixel or two off
    box = (bx - STROKE * W - BRUSH - margin, by - BRUSH - margin, bx + STROKE * W + BRUSH + margin, by + BRUSH + margin)
    diff = ImageChops.difference(orig, out).convert("L")
    blocks = diff.resize((W // 32, H // 32), Image.BOX)   # one pixel per 32 × 32 block: its mean difference
    outside = max(blocks.getpixel((i, j)) for i in range(W // 32) for j in range(H // 32)
                  if not (i * 32 < box[2] and i * 32 + 32 > box[0] and j * 32 < box[3] and j * 32 + 32 > box[1]))
    ball = (int(bx - r * .7), int(by - r * .7), int(bx + r * .7), int(by + r * .7))
    changed = ImageStat.Stat(diff.crop(ball)).mean[0]
    wall = ImageStat.Stat(orig.crop((ball[0], int(box[3]) + 8, ball[2], int(box[3]) + 8 + ball[3] - ball[1]))).mean
    now = ImageStat.Stat(out.crop(ball)).mean
    off = max(abs(a - b) for a, b in zip(now, wall))
    print(f"outside the stroke max block difference {outside}, ball changed by {changed:.0f}, ball vs wall {off:.0f}")
    return outside < 12 and changed > 40 and off < 25


def upscale(orig, out):
    w, h = W, H
    if W * H > MAX_INPUT:         # ImageAiMath.upscaleInputSize
        f = math.sqrt(MAX_INPUT / (W * H))
        w, h = max(1, math.floor(W * f)), max(1, math.floor(H * f))
    alike = sum(ImageStat.Stat(ImageChops.difference(orig, out.convert("RGB").resize((W, H)))).mean) / 3
    print(f"{out.size[0]}x{out.size[1]}, expected {4 * w}x{4 * h}, mean difference to the original {alike:.1f}")
    return out.size == (4 * w, 4 * h) and alike < 12


if sys.argv[1] == "make":
    make(sys.argv[2])
elif sys.argv[1] == "point":          # point FX FY X1 Y1 X2 Y2: screen spot of a picture spot in a fitCenter view
    fx, fy, x1, y1, x2, y2 = map(float, sys.argv[2:8])
    s = min((x2 - x1) / W, (y2 - y1) / H)
    print(int(x1 + ((x2 - x1) - W * s) / 2 + fx * W * s), int(y1 + ((y2 - y1) - H * s) / 2 + fy * H * s))
elif sys.argv[1] == "where":          # where vase|ball|stroke-start|stroke-end: the fractions of that spot
    bx, by = BALL[0], BALL[1]
    print(*{"vase": VASE, "ball": (bx, by), "stroke-start": (bx - STROKE, by), "stroke-end": (bx + STROKE, by)}[sys.argv[2]])
else:
    orig = Image.open(sys.argv[2]).convert("RGB")
    sys.exit(0 if {"cutout": cutout, "erase": erase, "upscale": upscale}[sys.argv[1]](orig, Image.open(sys.argv[3])) else 1)
PY
pic() { python3 -I "$tmp/pic.py" "$@"; }
pic make "$tmp/a.jpg" || { echo "ABORT: the test picture could not be made"; exit 3; }
a shell "rm -rf $DIR; mkdir -p $DIR"
push_checked "$tmp/a.jpg" "$DIR/a.jpg" || { echo "ABORT: push failed"; exit 3; }

wake; grant; a logcat -b crash -c
a shell am force-stop "$PKG"
drop_models
MEM_KB=$(a shell cat /proc/meminfo | awk '/^MemTotal/ { print $2 }')
# ImageAiModel.autoCutout: BiRefNet from 5 GB of totalMem (MemTotal), u2netp below.
if [ "$((MEM_KB * 1024))" -ge 5000000000 ]; then SUBJECT_MODEL=birefnet-lite.onnx; else SUBJECT_MODEL=u2netp.onnx; fi
echo "INFO memory $((MEM_KB / 1024)) MB, subject model $SUBJECT_MODEL"

# --- helpers, the tool row ones as in image-editor.sh
hswipe() {
    local x1 y1 x2 y2 y w
    guard
    read -r x1 y1 x2 y2 < <(ui hscrollbounds "$1")
    [ -n "${y2:-}" ] || return 1
    w=$((x2 - x1)); y=$(((y1 + y2) / 2))
    if [ "$2" = left ]; then a shell input swipe $((x1 + w * 8 / 10)) "$y" $((x1 + w * 2 / 10)) "$y" 350
    else a shell input swipe $((x1 + w * 2 / 10)) "$y" $((x1 + w * 8 / 10)) "$y" 350; fi
    sleep 0.5
}
# vswipe LABEL up|down: inside the vertical tool rail a landscape phone shows beside the picture (no toolScroll row).
vswipe() {
    local x1 y1 x2 y2 x h
    guard
    read -r x1 y1 x2 y2 < <(ui bounds "$1" | head -1)
    [ -n "${y2:-}" ] || return 1
    h=$((y2 - y1)); x=$(((x1 + x2) / 2))
    if [ "$2" = up ]; then a shell input swipe "$x" $((y1 + h * 8 / 10)) "$x" $((y1 + h * 2 / 10)) 350
    else a shell input swipe "$x" $((y1 + h * 2 / 10)) "$x" $((y1 + h * 8 / 10)) 350; fi
    sleep 0.5
}
reveal() {
    local i
    ui has "$1" && return 0
    if [ "$2" = toolScroll ] && ! ui has toolScroll && ui has "Werkzeuge|Tools"; then
        for i in 1 2 3 4; do vswipe "Werkzeuge|Tools" up; ui has "$1" && return 0; done
        for i in 1 2 3 4 5 6 7 8; do vswipe "Werkzeuge|Tools" down; ui has "$1" && return 0; done
        return 1
    fi
    for i in 1 2 3 4; do hswipe "$2" left; ui has "$1" && return 0; done
    for i in 1 2 3 4 5 6 7 8; do hswipe "$2" right; ui has "$1" && return 0; done
    return 1
}
# In a tool of the new design its own bar stands in the dock's place; X leads back to the AI studio.
to_dock() { ui has toolScroll || ui has "Werkzeuge|Tools" || { ui tap "Abbrechen|Cancel" >/dev/null; sleep 1; }; }
NEW=""
tool() { to_dock; reveal "$1" toolScroll && ui tap "$1" >/dev/null && sleep 1.5; }
# A step: a chip of the classic design, a card of the AI studio in the new one.
chip() { [ -z "$NEW" ] || to_dock; reveal "$1" choiceScroll && ui tap "$1" >/dev/null && sleep 1; }
open_editor() {
    a shell am force-stop "$PKG"
    a shell am start -W -a android.intent.action.VIEW -d "file://$DIR/a.jpg" -t image/jpeg -n "$PKG/$VIEWER" >/dev/null
    wait_on viewer.image.ImageViewerActivity 8 && guard || return 1
    ui wait "Bearbeiten|Edit" 8 >/dev/null && ui tap "Bearbeiten|Edit" >/dev/null || return 1
    wait_on editor.image.ImageEditorActivity 8 && ui wait "Zuschnitt|Crop" 10 >/dev/null && sleep 1.5
}
shot() { [ -z "${E2E_SHOTS:-}" ] || screenshot "$E2E_SHOTS/image-ai-$1.png" >/dev/null; }
now() { date +%s%3N; }
since() { awk -v t="$1" -v n="$(now)" 'BEGIN { printf "%.1f", (n - t) / 1000 }'; }
# applog: the app's own times since the last `a logcat -c` (ImageEditorViewModel logs them under ImageAi). The clock
# above also counts the screen reads around the dialog (~2.4 s per uiautomator dump), so "save" there is mostly them.
applog() { a logcat -d -s ImageAi:I | tr -d '\r' | sed -n 's/^.*ImageAi *: //p' | paste -sd ';'; }
# screen SPOT: "x y" on screen of a spot of the picture (pic.py where), inside the preview's fitCenter frame.
screen() {
    local x1 y1 x2 y2
    read -r x1 y1 x2 y2 < <(ui bounds preview preview | head -1)
    [ -n "${y2:-}" ] || return 1
    # shellcheck disable=SC2046 # two numbers
    pic point $(pic where "$1") "$x1" "$y1" "$x2" "$y2"
}
tap_vase() { local x y; read -r x y < <(screen vase) && [ -n "$y" ] && guard && a shell input tap "$x" "$y"; }
stroke_ball() {
    local x1 y1 x2 y2
    read -r x1 y1 < <(screen stroke-start) && read -r x2 y2 < <(screen stroke-end) && [ -n "$y2" ] || return 1
    guard; a shell input swipe "$x1" "$y1" "$x2" "$y2" 500; sleep 0.8
}
# ask: the download question's "Download (<size>)" button, up to 15 s; ask_after CMD: CMD, and once more if no question
# came (a tap before the picture was ready goes nowhere).
ask() {
    local end=$((SECONDS + 15))
    until ASK=$(ui texts | sed -n 's/^\(\(Herunterladen\|Download\) ([^|]*)\)|.*/\1/p' | head -1); [ -n "$ASK" ]; do
        [ $SECONDS -ge $end ] && return 1; sleep 1
    done
}
ask_after() { { "$@" && ask; } || { sleep 2; "$@" && ask; }; }
# models_present NAME...: each part at its full size in the private folder: a copy only gets its name there after its
# SHA-256 matched (ImageAiModels.adopt), so this is "downloaded and checked".
models_present() {
    local have n; have=$(a shell "run-as $PKG sh -c 'cd $MODELS 2>/dev/null && stat -c \"%n %s\" *'" | tr -d '\r')
    for n in "$@"; do grep -qx "$n ${SIZE[$n]}" <<<"$have" || return 1; done
}
# download MODEL...: Wi-Fi only (the dialog's main button); DL_SECS from the tap to the checked files.
download() {
    local t
    ui tap "$ASK" >/dev/null || return 1
    t=$(now)
    eventually 900 models_present "$@" || return 1
    DL_SECS=$(since "$t")
}
# Peak PSS while a model runs: dumpsys meminfo every 2 s in the background; pss_stop sets PEAK, the maximum in MB.
pss_start() {
    PSS_FILE=$tmp/pss-$1; : > "$PSS_FILE"
    ( while :; do
        a shell dumpsys meminfo "$PKG" 2>/dev/null | awk '/TOTAL PSS:/ { print $3; exit } /^ *TOTAL +[0-9]/ { print $2; exit }' >> "$PSS_FILE"
        command sleep 2
    done ) &
    PSS_PID=$!
}
pss_stop() {
    kill "$PSS_PID" 2>/dev/null; wait "$PSS_PID" 2>/dev/null; PSS_PID=""
    PEAK=$(sort -n "$PSS_FILE" | tail -1 | awk '{ printf "%d", $1 / 1024 }')
}
SAVE="Freistellen|Cut out"
cutout_ready() { ui has "$SAVE" && ! ui disabled "$SAVE"; }
# exported S: the "Copy exported" dialog of a finished step (up to S seconds), closed with Cancel.
# The new design shows the result on the photo; its tick keeps the copy.
exported() {
    if [ -n "$NEW" ]; then ui wait "Fertig|Done" "$1" >/dev/null && ui tap "Fertig|Done" >/dev/null && sleep 1.5
    else ui wait "Kopie exportiert|Copy exported" "$1" >/dev/null && ui tap "Abbrechen|Cancel" >/dev/null && sleep 1; fi
}
# verify NAME MODE FILE: FILE pulled from the test folder and checked by pic.py MODE; its measures as an INFO line.
verify() {
    local out rc
    a pull "$DIR/$3" "$tmp/$3" >/dev/null 2>&1 || { fail "$1 ($3 is missing)"; return; }
    out=$(pic "$2" "$tmp/a.jpg" "$tmp/$3"); rc=$?
    echo "INFO $3: $out"
    check "$1" test "$rc" = 0
}

# ---- 1 Cut-out by tap (MobileSAM)
check_or_abort "the editor opens from the viewer's Edit button" open_editor
check_or_abort "the AI tool opens" tool "KI|AI"
if ui wait "Die Bild-KI braucht ein 64-Bit-Gerät.|The picture AI needs a 64-bit device." 3; then
    echo "SKIP image AI (no 64-bit runtime on this device)"; finish
fi
ui has "KI-Werkzeuge|AI tools" && NEW=1
# The new design opens the AI studio first, which offers this step as a card; in the classic one it is chosen already.
chip "Antippen|Tap to select|Ausschneiden|Cut out" >/dev/null
check "Tap to select is the first mode, with its hint" ui wait "Tipp an, was bleiben soll. Jedes Antippen erweitert die Auswahl.|Tap what you want to keep. Each tap adds to the selection.|Tippe an, was bleiben soll|Tap what should stay" 6
check "Save cut-out waits for a selection" eval 'ui disabled "$SAVE" || { [ -n "$NEW" ] && ! ui has "$SAVE"; }'
check_or_abort "a tap on the vase asks to download MobileSAM" ask_after tap_vase
check_or_abort "MobileSAM downloads and passes its check" download mobilesam-encoder.onnx mobilesam-decoder.onnx
a logcat -c; pss_start tap; t=$(now)
check_or_abort "the tap selects the vase (Save cut-out turns on)" eventually 300 cutout_ready
run=$(since "$t"); shot tap; t=$(now)
ui tap "$SAVE" >/dev/null
check_or_abort "the cut-out is saved" exported 180
pss_stop; echo "INFO image-ai tap (MobileSAM): download+check $DL_SECS s, mask $run s, save $(since "$t") s, peak PSS $PEAK MB"
echo "INFO image-ai tap app: $(applog)"
verify "a-freigestellt.png: alpha, the vase kept, the wall clear" cutout a-freigestellt.png

# ---- 2 Cut-out of the main subject (BiRefNet_lite or u2netp)
check_or_abort "Find subject asks to download its model" ask_after chip "Motiv finden|Find subject|Hintergrund entfernen|Remove background"
check_or_abort "$SUBJECT_MODEL downloads and passes its check" download "$SUBJECT_MODEL"
a logcat -c; pss_start subject; t=$(now)
check_or_abort "the subject is found (Save cut-out turns on)" eventually 300 cutout_ready
run=$(since "$t"); shot subject; t=$(now)
said_why() { ui texts | grep -qE "dafür braucht es mindestens|but this needs at least"; }
if [ "$SUBJECT_MODEL" = u2netp.onnx ]; then
    # Classic keeps the memory explanation and model management in the info sheet.
    [ -n "$NEW" ] || { ui tap "Details" >/dev/null; sleep 0.7; }
    [ -z "$NEW" ] || { ui tap "Hintergrund entfernen: Weitere Optionen|Remove background: More options" >/dev/null; sleep 0.7; }
    [ -z "$NEW" ] || { ui tap "Beste Qualität|Best quality" >/dev/null; sleep 0.7; }
    check "the hint names the quick version" said_why
    back 0.7
fi
ui tap "$SAVE" >/dev/null
check_or_abort "the subject cut-out is saved" exported 180
pss_stop; echo "INFO image-ai subject (${SUBJECT_MODEL%.onnx}): download+check $DL_SECS s, mask $run s, save $(since "$t") s, peak PSS $PEAK MB"
echo "INFO image-ai subject app: $(applog)"
verify "a-freigestellt-2.png: alpha, the vase kept, the wall clear" cutout a-freigestellt-2.png

# ---- 3 Object eraser (MI-GAN), 4 with Best quality (LaMa) where offered
check_or_abort "Remove object opens with its hint" eval 'chip "Objekt entfernen|Remove object" && ui wait "Mal über das, was verschwinden soll.|Paint over what should disappear.|Objekt übermalen|Paint over the object|Male über das, was weg soll|Paint over what should go" 6'
# erase_with MODEL RESULT: a stroke over the ball, Remove, the download, the copy.
erase_with() {
    check "a stroke over the ball is accepted" stroke_ball
    [ -n "$NEW" ] || check "the short instruction leaves after painting" eval '! ui has "Objekt übermalen|Paint over the object"'
    shot "erase-${1%.onnx}"
    check_or_abort "Remove asks to download ${1%.onnx}" ask_after ui tap "Entfernen|Remove"
    check_or_abort "${1%.onnx} downloads and passes its check" download "$1"
    a logcat -c; pss_start "$1"; t=$(now)
    check_or_abort "the ball is removed and the copy saved" exported 300
    pss_stop; echo "INFO image-ai eraser (${1%.onnx}): download+check $DL_SECS s, remove+save $(since "$t") s, peak PSS $PEAK MB"
    echo "INFO image-ai eraser (${1%.onnx}) app: $(applog)"
    verify "$2: only the stroke's area changed, the ball is gone" erase "$2"
}
erase_with migan-512.onnx a-entfernt.jpg
QUALITY="Beste Qualität|Best quality"
# Too little memory for it: the same short name in the new design's menu, and a tap says why.
[ -z "$NEW" ] || QUALITY="Beste Qualität (dauert länger)|Best quality (takes longer)"
# In the new design it is an entry of the step's own menu.
quality_menu() {
    if [ -z "$NEW" ]; then ui tap "Details" >/dev/null
    else ui tap "Objekt entfernen: Weitere Optionen|Remove object: More options" >/dev/null; fi
    sleep 0.7
}
[ -z "$NEW" ] || chip "Objekt entfernen|Remove object"
quality_menu
if ui has "$QUALITY"; then
    ui tap "$QUALITY" >/dev/null; sleep 0.5
    [ -z "$NEW" ] || quality_menu
    check "Best quality turns on" ui checked "$QUALITY"
    back 0.7
    erase_with lama-512.onnx a-entfernt-2.jpg
else
    [ -z "$NEW" ] || { ui tap "Beste Qualität|Best quality" >/dev/null; sleep 0.7; }
    check "without Best quality its hint says why" said_why
    back 0.7
    echo "SKIP eraser Best quality (LaMa): not offered below 8 GB"
fi

# ---- 5 Upscale ×4 (Real-ESRGAN)
check_or_abort "Upscale ×4 opens with its hint" eval 'chip "Vergrößern ×4|Upscale ×4" && ui wait "4× größer, bis 32 MP|4× larger, up to 32 MP|Vergrößert das Bild auf das Vierfache, bis 32 Megapixel.|Enlarges the picture 4×, up to 32 megapixels." 6'
check_or_abort "Upscale asks to download Real-ESRGAN" ask_after ui tap "Vergrößern|Upscale"
check_or_abort "Real-ESRGAN downloads and passes its check" download realesr-general-x4v3.onnx
a logcat -c; pss_start upscale; t=$(now)
check_or_abort "the upscaled copy is saved" exported 900
pss_stop; echo "INFO image-ai upscale (Real-ESRGAN): download+check $DL_SECS s, upscale+save $(since "$t") s, peak PSS $PEAK MB"
echo "INFO image-ai upscale app: $(applog)"
verify "a-x4.jpg is four times the capped input and looks like the original" upscale a-x4.jpg

# ---- 6 Remove AI models (in Tap mode: its panel has no other "Remove" button)
chip "Antippen|Tap to select|Ausschneiden|Cut out" >/dev/null
# The new design has it in the editor's own menu, which is there while no tool is open.
if [ -z "$NEW" ]; then ui tap "Details" >/dev/null; sleep 0.7; else to_dock; fi
ui texts | grep -qE "KI-Modelle entfernen|Remove AI models" || { ui tap "Weitere Optionen|More options" >/dev/null; sleep 0.7; }
REMOVE=$(ui texts | sed -n 's/^\(\(KI-Modelle entfernen\|Remove AI models\) ([^|]*)\)|.*/\1/p' | head -1)
echo "INFO remove button: ${REMOVE:-none}"
check_or_abort "the AI panel offers to remove the models with their size" test -n "$REMOVE"
check_or_abort "it asks first" eval 'ui tap "$REMOVE" >/dev/null && ui wait "KI-Modell entfernen|Remove AI model" 6'
ui tap "Entfernen|Remove" >/dev/null
models_gone() { [ -z "$(a shell "run-as $PKG sh -c 'ls -A $MODELS 2>/dev/null; cd $EXT 2>/dev/null && ls $NAMES 2>/dev/null'" | tr -d '\r')" ]; }
check "the models folder is empty afterwards" eventually 15 models_gone
check "the panel stays open" on editor.image.ImageEditorActivity
finish
