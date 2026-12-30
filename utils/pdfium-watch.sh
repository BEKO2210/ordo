#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Opens an issue when Chrome's stable version for Android is newer than the PDFium that Ordo ships, or notes the newer number
# in the one that is open. Ends with an error when it cannot tell, so that silence always means "up to date".
# usage: utils/pdfium-watch.sh [--dry-run]   (needs gh and python3)
set -euo pipefail
cd "$(dirname "$0")/.."
ours=$(grep -oP "^def pdfiumVersion = '\K[0-9]+" app/build.gradle)
stable=$(curl -fsS --retry 3 "https://chromiumdash.appspot.com/fetch_releases?channel=Stable&platform=Android&num=1" |
    python3 -I -c 'import json, sys; print(json.load(sys.stdin)[0]["version"])')
build=$(cut -d. -f3 <<<"$stable")
[[ $ours =~ ^[0-9]{4,}$ && $build =~ ^[0-9]{4,}$ ]] || { echo "Cannot compare '$ours' with '$stable'" >&2; exit 1; }
echo "Ordo: $ours, Chrome $stable: $build"
[ "$build" -gt "$ours" ] || exit 0
title="PDFium $ours is older than stable Chrome"
body="Chrome $stable for Android contains PDFium $build, Ordo ships $ours. Packages: https://github.com/bblanchon/pdfium-binaries/releases
Before the update: \`gh attestation verify <package> --repo bblanchon/pdfium-binaries\`, then the number and the sums in \`app/build.gradle\`."
[ "${1:-}" != --dry-run ] || { printf '%s\n%s\n' "$title" "$body"; exit 0; }
open=$(gh issue list --state open --search "\"$title\" in:title" --json number -q '.[0].number // empty')
if [ -n "$open" ]; then gh issue edit "$open" --body "$body"; else gh issue create --title "$title" --body "$body"; fi
