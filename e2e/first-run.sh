#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: orient=once
# First run after a fresh install: the welcome pages appear, Skip closes them, the home screen then shows its
# categories and the storage card, and the next start goes straight home. Then once more from the start, page by page:
# the look chosen on the second page is the one of the home screen and of the settings, the stage turns its pictures by
# hand and by itself, and "Watch the tour" in the settings opens the tour again without its page about access. Clears
# Ordo's data twice, so it runs only on an emulator; a real device prints SKIP and is left untouched.
. "$(dirname "$0")/lib.sh" "$@"
is_emulator || { echo "SKIP first-run: clears Ordo's data, runs only on an emulator"; exit 0; }
a shell pm clear "$PKG" >/dev/null
open_app
guard
check "a fresh start shows the welcome pages" wait_on home.OnboardingActivity 10
a shell input keyevent BACK; sleep 1
check "Back on the first page leaves Ordo" eval '! on home.OnboardingActivity && ! on home.HomeActivity'
open_app
guard
check "and the welcome pages come again" wait_on home.OnboardingActivity 10
check "the welcome pages can be skipped" ui has "Überspringen|Skip"
skip_onboarding
guard
check "skipping opens the home screen" on home.HomeActivity
check "home shows categories" ui wait "Audio" 10
check "home shows a storage card" ui wait analyzeButton 12
launch
check "the next start goes straight home" on home.HomeActivity

NEXT="Weiter|Next"
a shell pm clear "$PKG" >/dev/null
open_app
guard
check_or_abort "a second fresh start shows the welcome pages" wait_on home.OnboardingActivity 10
ui tap "$NEXT" >/dev/null
check_or_abort "the second page asks for the look" ui wait "Wähle dein Aussehen|Choose your look" 5
check "the new look can be chosen" ui tap "tourLookNew"
check "the colour worlds belong to the new look" ui wait "Ordo-Farben|Ordo colours" 3
ui tap "$NEXT" >/dev/null
check_or_abort "the third page shows what Ordo can do" ui wait "stage" 5
ui tap stage >/dev/null; ui tap stage >/dev/null
check "a tap on the stage goes on, to the assistant and what it needs" ui see "sceneNote"
if [ "$(a shell settings get global animator_duration_scale | tr -d '\r')" = 0 ]; then
    echo "SKIP the pictures go on by themselves (animations are off on this device)"
else
    check "the pictures go on by themselves" ui wait "Der Tresor verschlüsselt deine Dateien und öffnet nur mit deiner Bildschirmsperre.|The vault encrypts your files and only opens with your screen lock." 10
fi
ui tap "$NEXT" >/dev/null
check_or_abort "the fourth page is about access" ui wait "Zugriff auf deine Dateien|Access to your files" 5
ui tap "$NEXT" >/dev/null
# With animations off the last page waits for its button.
wait_on home.HomeActivity 6 || ui tap "Los geht’s|Let’s go" >/dev/null
check "the last page opens the home screen" wait_on home.HomeActivity 6
guard
check "home shows its categories in the new look" ui wait "Audio" 10
launch
a shell am start -n "$PKG/me.zhanghai.android.files.settings.SettingsActivity" >/dev/null 2>&1
check_or_abort "the settings open" wait_on settings.SettingsActivity 5
ui tap "Aussehen|Appearance" >/dev/null
check "the settings know the chosen look" ui wait "Neu: farbig und klar|New: colourful and clear" 5
check_or_abort "the tour can be watched again" ui tap "Tour ansehen|Watch the tour"
check_or_abort "it opens" wait_on home.OnboardingActivity 5
check "it leaves out the page about access" ui wait "Seite 1 von 4|Page 1 of 4" 5
ui tap "Überspringen|Skip" >/dev/null
check "skipping goes back to the settings" wait_on settings.SettingsActivity 5
finish
