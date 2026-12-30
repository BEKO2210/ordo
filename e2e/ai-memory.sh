#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# What the AI commands cost on a real phone, per model: load time, time per command, the app's memory peak (PSS and VmHWM),
# what stays after unloading, and what happens when little memory is free (a clear message, no crash). Decides the
# limits in CommandModel (MIN_RAM_SMALL, WORK_BYTES*). Debug build only; nothing is downloaded: the files are pushed into
# the app's model folder and checked by hash as after a download. Every command stops at the preview; the only files
# written are its own three in Download/ordo-e2e-ai.
# Switching models deletes the other one from the app's folder (as in the app), so the 4B runs last and stays; a phone
# that already has the 4B is refused without MODEL_4B.
# farm: orient=once timeout=3600
# usage: [MODEL_2B=<Qwen3.5-2B-Q4_0.gguf> ADAPTER_2B=<ordo-commands-2b-1.gguf>] [MODEL_4B=<Qwen3.5-4B-Q4_0.gguf>]
#        [FILL=0] e2e/ai-memory.sh <serial>     (FILL=0: without the part that uses up the phone's memory)
. "$(dirname "$0")/lib.sh" "$@"
DEBUG=me.zhanghai.android.files.ai.DebugAiActivity
MODELS=/sdcard/Android/data/$PKG/files/models
D=/sdcard/Download/ordo-e2e-ai
FILLERS=()

is_debuggable || { echo "SKIP: not a debug build"; exit 0; }
[ -f "${MODEL_2B:-}" ] && [ -f "${ADAPTER_2B:-}" ] || [ -f "${MODEL_4B:-}" ] || { echo "SKIP: set MODEL_2B and ADAPTER_2B, or MODEL_4B"; exit 0; }
run_as() { a shell run-as "$PKG" "$@"; }
if [ ! -f "${MODEL_4B:-}" ] && run_as ls no_backup/command-model 2>/dev/null | grep -q 4b; then
    echo "SKIP: this phone has the 4B and the test would delete it; set MODEL_4B to put it back"; exit 0
fi

log() { a logcat -d -s CommandEngine:I | tr -d '\r'; }
wait_log() { local end=$((SECONDS + $2)); until log | grep -qE "$1"; do [ $SECONDS -ge "$end" ] && return 1; sleep 1; done; }
ms() { log | grep -oE "$1 [0-9]+ ms" | tail -1 | grep -oE '[0-9]+ ms' | cut -d' ' -f1; }
pid() { a shell pidof "$PKG" | tr -d '\r' | cut -d' ' -f1; }
mb() { echo $(($1 / 1024)); }
pss() { a shell dumpsys meminfo "$PKG" | grep -m1 -oE 'TOTAL PSS: +[0-9]+' | grep -oE '[0-9]+$'; }
status_kb() { run_as cat "/proc/$(pid)/status" | tr -d '\r' | awk -v k="$1:" '$1 == k { print $2 }'; }
available_kb() { a shell cat /proc/meminfo | tr -d '\r' | awk '/MemAvailable/ { print $2 }'; }
# The peak while commands run: PSS is polled (dumpsys takes about a second), VmHWM is the kernel's own peak.
watch_pss() { while :; do pss; sleep 1; done > "$1" 2>/dev/null; }

cleanup() {
    local p; for p in "${FILLERS[@]}"; do kill "$p" 2>/dev/null; done
    a shell "rm -rf $D"
    a shell am start -n "$PKG/$DEBUG" --es design "''"
} >/dev/null 2>&1
trap cleanup EXIT

open_sheet() { launch; ui tap assistantButton >/dev/null; ui wait commandEdit "${1:-60}" >/dev/null; }
# type_command TEXT: replaces what is in the field (ASCII: adb types no umlauts).
type_command() {
    ui tap commandEdit >/dev/null
    a shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; a shell input keyevent KEYCODE_DEL
    a shell input text "'${1// /%s}'"
    a shell input keyevent KEYCODE_ENTER
}

COMMANDS=("Verschiebe alle PDFs aus ordo-e2e-ai nach Documents" "copy the pdfs from ordo-e2e-ai to Backup/Neu"
    "Entferne alle APKs in ordo-e2e-ai" "Sortiere den Ordner ordo-e2e-ai nach Typ" "Zeig mir alle Bilder in Download"
    "Wie viele Fotos habe ich auf dem Handy?")

# measure LABEL DESIGN FILE...: pushes the files, loads, asks, measures, then the memory behaviour.
measure() {
    local label=$1 design=$2 f name i t times=() free before peak; shift 2
    echo "== $label"
    a shell am start -W -n "$PKG/$DEBUG" --es design "$design" >/dev/null; sleep 2
    a shell am force-stop "$PKG"
    a shell mkdir -p "$MODELS"
    for f in "$@"; do
        name=$(basename "$f" | tr 'A-Z' 'a-z')
        run_as ls no_backup/command-model 2>/dev/null | tr -d '\r' | grep -qx "$name" && continue
        push_checked "$f" "$MODELS/$name" || { fail "$label: $name pushed"; return; }
    done
    free=$(available_kb); a logcat -c
    check "$label: the sheet opens with the model" open_sheet 900
    if ! wait_log "prompt (read|state restored)|model not loaded" 300; then fail "$label: the model loads"; return; fi
    if log | grep -q "model not loaded"; then
        echo "  $(log | grep 'model not loaded' | tail -1 | sed 's/.*: model/model/')"
        type_command "${COMMANDS[0]}"
        check "$label: too little free memory is said in words" ui wait messageTitle 20
        check "$label: the app is alive" test -n "$(pid)"
        return
    fi
    echo "  free before: $(mb "$free") MB; load $(ms 'threads in') ms; prompt $(ms 'prompt read in') ms"
    before=$(mktemp); watch_pss "$before" & local watcher=$!
    for i in "${!COMMANDS[@]}"; do
        a logcat -c; type_command "${COMMANDS[$i]}"
        if wait_log "answer in" 180; then
            t=$(ms 'answer in'); times+=("$t"); echo "  $t ms  $(log | grep -oE 'answer in .*' | tail -1 | cut -d' ' -f5-)"
        else
            fail "$label: an answer to: ${COMMANDS[$i]}"
        fi
        sleep 2; ui has commandEdit || { a shell am force-stop "$PKG"; a logcat -c; open_sheet; wait_log "prompt (read|state restored)" 300; }
    done
    kill $watcher; wait $watcher 2>/dev/null
    peak=$(sort -n "$before" | tail -1); rm -f "$before"
    echo "RESULT $label: first ${times[0]:-?} ms, median $(printf '%s\n' "${times[@]}" | sort -n | sed -n "$((${#times[@]} / 2 + 1))p") ms," \
        "PSS peak $(mb "${peak:-0}") MB, VmHWM $(mb "$(status_kb VmHWM)") MB, anonymous $(mb "$(status_kb RssAnon)") MB"

    # Android asks for memory back: the model goes, the app stays, and the next command loads it again.
    a logcat -c; a shell am send-trim-memory "$PKG" RUNNING_CRITICAL
    check "$label: the model is unloaded when memory gets short" wait_log "model unloaded" 60
    echo "  $(log | grep -oE 'model unloaded.*' | tail -1); process $(pid)"
    # The log's numbers right after unloading still count the freed memory (Tab S9 Ultra, 30.12.2026: 2726 -> 2714 MB, 3 s
    # later 141 MB), so only what is there later counts. Screens may load pictures meanwhile: half a minute, then it is a leak.
    local gone=; for i in 3 6 9 12 15 18 21 24 27 30; do
        sleep 3; echo "  after about $i s: PSS $(mb "$(pss)") MB, anonymous $(mb "$(status_kb RssAnon)") MB, file pages $(mb "$(status_kb RssFile)") MB"
        [ "$(status_kb RssAnon)" -lt 1000000 ] && { gone=1; break; }
    done
    check "$label: its memory comes back" test -n "$gone"
    [ -n "$gone" ] || { a shell dumpsys meminfo "$PKG" | sed -n '/App Summary/,/TOTAL/p'; log | tail -5; echo "  in front: $(top)"; }
    if [ "$design" = small ]; then
        a shell am force-stop "$PKG"; a logcat -c; open_sheet; wait_log "prompt (read|state restored)" 300
        a shell input keyevent HOME
        check "$label: the model is unloaded in the background" wait_log "model unloaded" 60
    fi

    [ "${FILL:-1}" = 1 ] || return
    # Little memory free: `tail` holds what it reads until the end of the input, here zeros without a line break. About 1 GB
    # is left; Android closes other apps meanwhile, which is what a full phone does.
    a shell am force-stop "$PKG"; a logcat -c
    local fill=$(($(available_kb) - 1000000))
    if [ $fill -gt 0 ]; then
        a shell "(head -c $((fill * 1024)) /dev/zero; sleep 90) | tail -n 1 | wc -c" >/dev/null & FILLERS+=($!)
        sleep 20; echo "  free with a full memory: $(mb "$(available_kb)") MB"
        check "$label: the sheet opens with little memory" open_sheet 60
        type_command "${COMMANDS[0]}"
        if wait_log "model not loaded" 30; then
            check "$label: the message names the memory" ui wait messageTitle 20
            pass "$label: nothing was loaded that does not fit"
        else
            echo "  Android freed enough: $(log | tail -1)"
        fi
        check "$label: the app is alive with little memory" test -n "$(pid)"
        wait "${FILLERS[-1]}" 2>/dev/null; FILLERS=()
    fi
}

wake; grant
echo "$(a shell getprop ro.product.model | tr -d '\r'), Android $(a shell getprop ro.build.version.release | tr -d '\r')," \
    "MemTotal $(mb "$(a shell cat /proc/meminfo | awk '/MemTotal/ { print $2 }')") MB"
a shell "mkdir -p $D; echo a > $D/ordoai_a.pdf; echo b > $D/ordoai_b.apk; echo c > $D/ordoai_c.txt"
listing=$(a shell ls "$D")
[ -f "${MODEL_2B:-}" ] && [ -f "${ADAPTER_2B:-}" ] && measure "2B" small "$MODEL_2B" "$ADAPTER_2B"
[ -f "${MODEL_4B:-}" ] && measure "4B" guarded "$MODEL_4B"
check "nothing changed on disk without a confirm" test "$(a shell ls "$D")" = "$listing"
check "no crash" test "$(crashes)" = 0
finish
