# Contributing

Bug reports and pull requests are welcome. Keep a change small and follow the code around it. Report security
problems as described in [SECURITY.md](SECURITY.md), not in a public issue.

How the code is put together: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Prerequisites

- JDK 21. The CI workflow (`.github/workflows/android.yml`) installs Temurin 21. The modules compile Java 11
  bytecode (`sourceCompatibility` and `targetCompatibility` in `app/build.gradle`, `llm/build.gradle` and
  `ffmpeg/build.gradle`).
- The Android SDK. Versions in the build files:
  - `app/build.gradle`: `compileSdk` 37 with `compileSdkMinor` 2, `buildToolsVersion` 37.0.0, `minSdk` 24,
    `targetSdk` 36, `ndkVersion` `30.0.16248370`.
  - `llm/build.gradle`: `compileSdk` 37, `minSdk` 24, the same NDK. Native ABIs are `arm64-v8a` and `x86_64`.
  - `ffmpeg/build.gradle`: `compileSdk` 37, `minSdk` 24.
- The Gradle wrapper is Gradle 9.6.0 (`gradle/wrapper/gradle-wrapper.properties`).
- llama.cpp is a git submodule (`llm/src/main/cpp/llama.cpp`, see `.gitmodules`). A clone without it needs:

```sh
git submodule update --init llm/src/main/cpp/llama.cpp
```

`README.md` states that Gradle downloads the NDK and CMake the native libraries need. CI also installs
`ndk;30.0.16248370` with `sdkmanager`.

## Debug APK

```sh
./gradlew assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`.

## Unit tests

```sh
./gradlew :app:testDebugUnitTest
```

Limit the run with `--tests` and a class or method pattern:

```sh
./gradlew :app:testDebugUnitTest --tests me.zhanghai.android.files.backup.RestoreTest
./gradlew :app:testDebugUnitTest --tests me.zhanghai.android.files.backup.RestoreTest.canonicalCheckRejectsExistingSymlinkOutsideStorageRoot
```

## Lint

CI runs `lintVitalRelease` (`.github/workflows/android.yml`, job `lint`). That is the lint check for a pull
request. `lintDebug` is not.

```sh
./gradlew lintVitalRelease
```

## Device tests

Scripts live in `e2e/`. `e2e/run.sh` runs one device and prints a summary:

```sh
e2e/run.sh [--write] <adb serial>
```

Without `--write` only tests that change nothing run. With `--write` the tests that create and delete their own
files run too. Use `--write` only on a device whose owner has agreed.

`e2e/run.sh` does not run every script. Its header lists `ai-guarded`, `ai-real`, `image-ai`, `monkey`,
`filejob-safety`, `file-search-options` and `settings-more` as outside the runner, with the reason for each.
See `e2e/README.md`.

## Commits and pull requests

- A fix comes with a test. For a bug, add a failing test first, then the fix.
- New logic has a unit test. `./gradlew :app:testDebugUnitTest` is the app suite.
- A change that alters what users see or what the app does updates `README.md` and the docs in `docs/` in the
  same change. `DocsConsistencyTest` checks the key facts against the code.
- User-visible store notes go in `fastlane/metadata/android/` for `en-US`, `de-DE`, `zh-CN` and `zh-TW`
  (`changelogs/default.txt`, and the title and description files when those change).
- New strings go in `app/src/main/res/values/`, `values-de/`, `values-zh-rCN/` and `values-zh-rTW/`. Ordo is
  fully translated into English, German, Simplified Chinese and Traditional Chinese (Taiwan). Other locales
  come from Material Files and do not cover the newer screens yet.
- `docs/ROADMAP.md` is generated. Do not edit its status by hand (`AGENTS.md`).
