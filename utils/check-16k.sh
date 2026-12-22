#!/bin/bash
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Checks Google Play's 16 KB page rule on a built APK or AAB:
# every lib/arm64-v8a/*.so has LOAD segments aligned to at least 2**14, GNU_RELRO 16 KB rules
# from the page-sizes guide, and in an APK every
# uncompressed .so is zip-aligned to 16 KB (compressed ones, as with useLegacyPackaging, pass).
# usage: utils/check-16k.sh app/build/outputs/apk/beta/app-beta.apk   (needs the NDK and build-tools)
set -euo pipefail
f=$(realpath "${1:?usage: $0 <app.apk|app.aab>}")
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
readelf=$(ls "$sdk"/ndk/*/toolchains/llvm/prebuilt/*/bin/llvm-readelf | tail -1)
zipalign=$(ls "$sdk"/build-tools/*/zipalign | sort -V | tail -1)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
unzip -q "$f" '*lib/arm64-v8a/*.so' -d "$tmp"
# Page-sizes guide ("Check the RELRO security flag"): compliant when there is no GNU_RELRO, its end
# (VirtAddr+MemSiz) is 16 KB aligned, or no writable data shares the 16 KB page after it: nothing of the
# containing LOAD segment lies past the RELRO end, and no other writable LOAD starts before the next
# 16 KB boundary (lld pads RELRO MemSiz past its LOAD end, as in the guide's example 4).
check_relro() {
    awk '
        # Portable hex parsing: mawk has no strtonum.
        function hex(s,   i, v) { s = tolower(s); sub(/^0x/, "", s); v = 0
            for (i = 1; i <= length(s); i++) v = v * 16 + index("0123456789abcdef", substr(s, i, 1)) - 1
            return v }
        $1 == "GNU_RELRO" { rv = hex($3); rm = hex($6); has = 1 }
        $1 == "LOAD" { n++; lv[n] = hex($3); lm[n] = hex($6); lw[n] = ($7 ~ /W/) }
        END {
            if (!has) exit 0
            re = rv + rm
            if (re % 16384 == 0) exit 0
            page = re - re % 16384 + 16384
            for (i = 1; i <= n; i++) {
                le = lv[i] + lm[i]
                if (lv[i] <= rv && rv < le && le > re) exit 1
                if (lw[i] && lv[i] >= re && lv[i] < page) exit 1
            }
            exit 0
        }
    '
}
fail=0
while read -r so; do
    ok=OK; aligns=$("$readelf" -lW "$so" | awk '$1 == "LOAD" { print $NF }' | sort -u)
    for a in $aligns; do (( a >= 16384 )) || ok=FAIL; done
  relro=OK
  if ! "$readelf" -lW "$so" | check_relro; then relro=FAIL; ok=FAIL; fi
    [ $ok = OK ] || fail=1
    echo "$ok  LOAD align" $aligns " RELRO $relro  ${so#"$tmp"/}"
done < <(find "$tmp" -name '*.so' | sort)
if [[ $f == *.apk ]]; then
    "$zipalign" -c -P 16 -v 4 "$f" | grep 'lib/arm64-v8a/' || true
    "$zipalign" -c -P 16 4 "$f" && echo "OK  zip alignment (zipalign -c -P 16)" || { echo "FAIL  zip alignment"; fail=1; }
fi
[ $fail = 0 ] && echo "16 KB: OK" || { echo "16 KB: FAIL"; exit 1; }
