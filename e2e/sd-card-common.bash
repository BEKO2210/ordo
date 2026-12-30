# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# Shared by sd-card-old-android.sh and sd-card-crash.sh. Source it after lib.sh. Not a suite.
SDK=$(a shell getprop ro.build.version.sdk | tr -d '\r')
is_emulator && [ "${SDK:-0}" -ge 24 ] && [ "$SDK" -le 29 ] || { echo "SKIP needs an emulator with Android 7 to 10 (API ${SDK:-?})"; exit 0; }
# Before Android 10 dumpsys has another name for it, which ui.py does not know either: it taps after our own guard.
# Between two screens it names none for a moment.
top() {
    local t
    for _ in 1 2 3 4 5 6; do
        t=$(a shell "dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity'" | grep -o 'com[^ }]*') && break
        sleep 0.5
    done
    echo "$t"
}
export E2E_TAP_ANY=1
tap() { guard; ui tap "$@" >/dev/null; }

virtual=0
card_id() { a shell sm list-volumes public | tr -d '\r' | awk '$2 == "mounted" { print $3; exit }'; }
# Sets UUID. Android 8 to 10 get a virtual card if none is there; remove_virtual_card in the EXIT trap.
insert_card() {
    if [ -z "$(card_id)" ] && [ "$SDK" -ge 26 ]; then
        virtual=1
        a shell sm set-virtual-disk true
        eventually 20 eval '[ -n "$(a shell sm list-disks | tr -d "\r")" ]' || { echo "ABORT: no virtual disk"; exit 1; }
        [ -n "$(card_id)" ] || a shell sm partition "$(a shell sm list-disks | tr -d '\r' | head -1)" public
        eventually 60 eval '[ -n "$(card_id)" ]'
    fi
    UUID=$(card_id)
    [ -n "$UUID" ] || { echo "ABORT: no SD card (Android 7: give the emulator one)"; exit 1; }
}
remove_virtual_card() { [ "$virtual" = 0 ] || a shell sm set-virtual-disk false; }
# Ordo as after the installation, with the storage permission and without the welcome pages.
fresh_ordo() {
    a shell pm clear "$PKG" >/dev/null
    a shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE
    a shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE
    # After cleared data the welcome pages come a moment after the home screen.
    open_app; eventually 15 on home.OnboardingActivity; ui wait skipButton 20 >/dev/null; skip_onboarding || exit 1; guard
}
# Yes to Ordo's dialog in front, then to the system's question.
allow_card() {
    tap button1; sleep 3
    # Outside of Ordo from here on: only the system's own question, which this test opened itself.
    if [ "$SDK" -ge 29 ]; then
        ui tap "Zugriff auf .* erlauben|Allow access to .*|Diesen Ordner verwenden|Use this folder|USE THIS FOLDER|SELECT|Select" >/dev/null 2>&1 ||
            ui tap action_menu_select >/dev/null 2>&1 || ui tap button1 >/dev/null
        sleep 2
    fi
    ui tap "Zulassen|ZULASSEN|Allow|ALLOW" button1 >/dev/null || { echo "INFO the system screen:"; ui texts; }
}
