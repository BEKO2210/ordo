#!/bin/bash
# Copyright (c) 2026 Belkis Aslani; SPDX-License-Identifier: Apache-2.0
# build.sh: builds the helper app to build/phone-hand.apk with the SDK's own tools, no Gradle (needs ANDROID_HOME, Java 17+)
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; T=$SDK/build-tools/36.0.0; J=$SDK/platforms/android-36/android.jar
mkdir -p build/classes
javac -nowarn --release 11 -cp "$J" -d build/classes src/io/github/beko2210/phonehand/*.java
"$T/d8" --min-api 26 --lib "$J" --output build build/classes/io/github/beko2210/phonehand/*.class
"$T/aapt2" link -o build/raw.apk --manifest AndroidManifest.xml -I "$J"
(cd build && zip -q raw.apk classes.dex)
"$T/zipalign" -f 4 build/raw.apk build/phone-hand.apk
K=$HOME/.android/debug.keystore # the key Gradle makes on its first build
[ -f "$K" ] || { mkdir -p "${K%/*}"; keytool -genkeypair -keystore "$K" -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"; }
"$T/apksigner" sign --ks "$K" --ks-pass pass:android build/phone-hand.apk
ls -l build/phone-hand.apk
