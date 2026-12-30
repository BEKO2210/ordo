#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Runs test/page.html against the built page in a browser (obscura).
set -euo pipefail
cd "$(dirname "$0")"
command -v obscura >/dev/null || { echo "SKIP the page test: no obscura"; exit 0; }
dir=$(mktemp -d); trap 'kill $server 2>/dev/null; rm -rf "$dir"' EXIT
cp page.html ../../../app/src/main/assets/text-editor/editor.js "$dir"
mkdir "$dir/picture"
echo iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg== | base64 -d > "$dir/picture/a.png"
python3 -u -m http.server 0 --bind 127.0.0.1 --directory "$dir" > "$dir/log" 2>/dev/null & server=$!
until port=$(sed -n 's/.*port \([0-9]*\).*/\1/p' "$dir/log") && [ -n "$port" ]; do sleep 0.1; done
failed=0
run() {
    local title
    title=$(obscura --allow-private-network fetch --wait "$3" --dump html "http://127.0.0.1:$port/page.html$2" 2>/dev/null |
        sed -n 's/.*<title>\(PASS\|FAIL.*\)<\/title>.*/\1/p')
    echo "page test, $1: ${title:-FAIL no title}"; [ "$title" = PASS ] || failed=1
}
run commands "" 45
run "Android key without a frame" "?android" 9
run "Android keyboard buffer" "?android-context" 9
exit $failed
