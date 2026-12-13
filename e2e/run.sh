#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Runs Ordo's device tests against one device and prints a summary.
#   e2e/run.sh [--write] <adb serial>
# Without --write only tests that change nothing run. With --write the tests that create and delete their own
# files run too (never on a device whose owner has not agreed).
cd "$(dirname "$0")" || exit 1
write=0; [ "${1:-}" = "--write" ] && { write=1; shift; }
serial=${1:?usage: e2e/run.sh [--write] <adb serial>}
tests="first-run smoke settings-visual settings-search category-search back-navigation bars-replay home-header header-position home-pull drawer selection-more tablet-landscape analysis ai-show-guard ai-sheet-handle documents-provider a11y-scan"
[ "$write" = 1 ] && tests="$tests stress-delete backup-restore copy-unreadable home-auto-refresh recent-delete audio-player cast klang klang-landscape klang-stress music-formats image-formats music-library mini-player-home launcher-icons icon-colors ai-show pick-file no-midword-breaks player-seek player-stage2 video-player video-network video-sound video-dialog-isolate video-subtitles video-background video-library video-seek video-picture video-picture-adjust video-detailplus video-menus sheets-polish copy-replace ftp-server-fd video-notification ftp-server-defaults backup-self-include vault-secure-flag text-editor-atomic-save back-from-quick-access trash-alias delete-permanent-setting trash-empty trash-retention delete-permanent-list extract-open-with folder-color ai-preview-setting image-viewer vault-no-plaintext video-crawl music-audiobook-position video-back-window move-cut-paste move-to-picker move-folder-tree move-conflict move-cancel rename-file rename-batch create-new sort-view vault-roundtrip archive-roundtrip archive-extract-full player-delete apps-overview open-apk-file file-properties text-editor-foreign-path provider-confinement share-open-with trash-double-tap archive-name file-row-overflow visual-tour"
# Not in the runner (selftest.sh fails for a suite in none of the three lists):
#   ai-guarded, ai-real  need the pinned 4B model pushed from the host (MODEL=) on an emulator with a debug build; minutes of CPU per answer
#   monkey               twenty minutes of random input; only through FARM_NIGHT=1 e2e/farm.sh
#   filejob-safety       force-stops the app in the middle of file jobs; only through FARM_NIGHT=1 (or E2E_FILEJOB=1 alone)
#   real-files           needs the external downloaded corpus at CORPUS; lead-operated on the Galaxy A15
#   video-formats        full codec/container/quality matrix takes about an hour; lead-operated in ONLY= parts
not_in_runner="ai-guarded ai-real monkey filejob-safety real-files video-formats"
failed=0
for t in $tests; do
    echo "== $t"
    ./$t.sh "$serial"; code=$?
    [ $code = 2 ] && { echo "run stopped: another app is in front"; exit 2; }
    [ $code = 0 ] || failed=$((failed + 1))
done
echo "== $(echo $tests | wc -w) tests, $failed failed"
[ "$failed" = 0 ]
