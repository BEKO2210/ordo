#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# run.sh <serial> [flow.yaml|dir]: Maestro flows against Ordo Dev on a whitelisted test device only.
# ORDO_TEST_SERIALS: space-separated serial prefixes that may be driven (no default: nothing runs without it).
# Maestro installs its driver apps (dev.mobile.maestro*) on the device; they are removed afterwards.
set -uo pipefail
S=$1; F=${2:-$(dirname "$0")}
ok=""; for p in ${ORDO_TEST_SERIALS:-}; do case "$S" in "$p"*) ok=1 ;; esac; done
[ -n "$ok" ] || { echo "REFUSED: $S is not in ORDO_TEST_SERIALS"; exit 2; }
if grep -rhE '^appId:' "$F" | grep -qv 'com.beko2210.ordo.dev$'; then echo "REFUSED: a flow targets another app"; exit 2; fi
MAESTRO=${MAESTRO:-$HOME/.maestro-cli/maestro/bin/maestro}
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
adb -s "$S" shell cmd statusbar send-disable-flag statusbar-expansion
"$MAESTRO" --device "$S" test "$F"; rc=$?
adb -s "$S" shell cmd statusbar send-disable-flag none
for p in dev.mobile.maestro dev.mobile.maestro.test; do adb -s "$S" uninstall "$p" >/dev/null 2>&1; done
exit $rc
