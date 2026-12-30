#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Installs the locked packages, runs the page's tests and checks that app/src/main/assets/text-editor is what this source
# builds to. With --write it puts the build there instead. Needs Node and, for the packages, the network; the app's own
# build needs neither.
set -euo pipefail
cd "$(dirname "$0")"
assets=../../app/src/main/assets/text-editor
npm ci --ignore-scripts --no-audit --no-fund
# With as little room for calls in calls as an old phone has.
node --stack-size=500 --test
[ "${1:-}" = --write ] && { mkdir -p "$assets"; node build.mjs; test/page.sh; exit; }
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
node build.mjs "$out"
diff -r "$out" "$assets" >/dev/null && { echo "The built page matches its source."; test/page.sh; exit; }
echo "The built page does not match its source: run utils/text-editor/check.sh --write" >&2
exit 1
