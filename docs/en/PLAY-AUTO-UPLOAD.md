<sub>[Deutsch](../PLAY-AUTO-UPLOAD.md) · [English](../en/PLAY-AUTO-UPLOAD.md)</sub>

# Automatic upload to Google Play

After every change on `main`, GitHub Actions builds the signed app bundle (AAB) and uploads it to
**closed testing** on Google Play. Testers get the new version without anyone uploading anything.

- Workflow: [`.github/workflows/play-internal.yml`](../../.github/workflows/play-internal.yml)
- Store texts (manual only): [`.github/workflows/play-listing.yml`](../../.github/workflows/play-listing.yml)
- Enter secrets: [`utils/play-secrets.sh`](../../utils/play-secrets.sh)

## Flow

| Step | What happens |
|---|---|
| Trigger | Push to `main` (that is, every merged pull request), except when it only changes `docs/**`, `*.md`, `utils/**` or `e2e/**` (the website, the docs and device tests do not change the app; an upload would restart Google's review), or by hand: *Actions › Play closed testing › Run workflow* |
| Build | Checkout with submodules (llama.cpp), JDK 21, Gradle cache; the Android Gradle Plugin downloads NDK 30 and CMake itself |
| Check | `./gradlew testDebugUnitTest`, then `:app:bundleRelease`, then `utils/check-16k.sh` on the AAB. If something fails, nothing is uploaded |
| Sign | Upload key from the secret `ORDO_UPLOAD_KEYSTORE_BASE64`, passwords from secrets (`signing.gradle` reads `STORE_FILE`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) |
| Upload | [`r0adkll/upload-google-play`](https://github.com/r0adkll/upload-google-play) v1.1.5 (pinned by commit SHA) uploads the AAB, the R8 mapping and the release notes to the track `alpha` |

A run takes about 15 to 25 minutes (the PR build with llama.cpp currently takes about 8 minutes without a cache).
Uploads run one after another, never at the same time.

### Version number (versionCode)

Google Play accepts each `versionCode` only once, and testers only get higher numbers. The workflow therefore sets
**`versionCode = 100000 + the workflow run number`** (`github.run_number`) and passes that to Gradle
(`-PversionCodeOverride`). The `versionName` stays the one from `app/build.gradle` (for example `0.8.0`).

Why this, and not “ask Play for the highest number and add 1”: the run number goes up with every run, needs no
extra API call, and cannot drift apart from the state at Play. The offset of 100000 sits far above
the manually maintained numbers (`versionCode 17` in `app/build.gradle`), which apply to local builds.

Keep in mind:

- After the first automatic upload, do not upload locally built bundles with a smaller number any more; testers
  would not get them. For production, release a tested version in Play Console from closed testing
  (same `versionCode`).
- If the workflow file is renamed, the run number starts over. Then raise the offset in the workflow
  (for example to 200000).
- Runs without an upload (check runs, pull requests) consume numbers too. Gaps do not bother Play.

### Release notes (“What’s new”)

For each language (`de-DE`, `en-US`) the workflow takes the first file that exists:

1. `fastlane/metadata/android/<language>/changelogs/<versionCode>.txt`
2. `fastlane/metadata/android/<language>/changelogs/default.txt` (applies to every upload until it is changed)
3. otherwise “Neue Testversion 0.8.0 (100042).” or “New test build 0.8.0 (100042).”

At most 500 characters per language (Google Play's limit).

### Without an upload (check run)

- *Run workflow* with **Upload to Google Play** unchecked only builds and checks.
- Pull requests that change this workflow also run only as a check run.
- If the secrets are missing (for example in forks, or before setup is finished), the run signs with a
  throwaway key, uploads nothing and shows a warning instead of an error.

## One-time setup

### 1. Upload the first bundle by hand

Google allows uploads through the API only once the app exists in Play Console and **the first AAB was uploaded by hand**:
*Play Console › Ordo › Test and release › Testing › Closed testing ›
Alpha* (or your own closed track) *› Create new release*. Only then does the workflow take over.

As long as the app has never been reviewed and published (status “Draft”), the API only accepts releases with
status `draft`. Until then, set the repo variable `PLAY_RELEASE_STATUS` to `draft` (see step 5) and
send the releases for review in Play Console yourself. After the first release, delete the variable again.

### 2. Google Cloud project and Play API

1. Open <https://console.cloud.google.com>, at the top *Select a project › New project*, for example `ordo-play`.
2. *APIs & Services › Library*, search for **Google Play Android Developer API**, *Enable*.

### 3. Service account and JSON key

1. *IAM & Admin › Service accounts › Create service account*, name for example `ordo-play-upload`. It needs no roles in the
   Cloud project; *Done*.
2. Open the new service account › *Keys* tab › *Add key › Create new key ›
   JSON*. The file is downloaded. It is a password: never put it in the repo, and delete it after step 5.
3. Copy the service account's email address (`ordo-play-upload@<project>.iam.gserviceaccount.com`).

### 4. Grant the service account access in Play Console

1. *Play Console* (home page, not inside the app) *› Users and permissions › Invite new users*.
2. Enter the service account's email address.
3. Tab *App permissions › Add app › Ordo*, and there check only **Release apps to testing tracks**.
   For the store-text workflow, also check **Manage store presence**.
4. *Invite user*. It can take a few minutes to a few hours before the permission reaches the API.

### 5. GitHub secrets and variables

| Secret | Contents |
|---|---|
| `PLAY_SERVICE_ACCOUNT_JSON` | Contents of the JSON file from step 3 |
| `ORDO_UPLOAD_KEYSTORE_BASE64` | Upload keystore (`upload.jks`) as Base64 |
| `ORDO_STORE_PASSWORD` | Keystore password |
| `ORDO_KEY_ALIAS` | Alias of the upload key |
| `ORDO_KEY_PASSWORD` | Key password (for PKCS12, the same as the keystore password) |

The easiest way is the helper script; it checks the JSON and the keystore, prints no values, and writes everything with
`gh secret set` (a logged-in `gh` with admin rights on the repo is required):

```bash
ORDO_KEYSTORE=/path/to/upload.jks ORDO_KEY_ALIAS=<alias> \
ORDO_STORE_PASSWORD="$(<password from the password manager>)" \
  utils/play-secrets.sh ~/Downloads/<service-account>.json
shred -u ~/Downloads/<service-account>.json
```

Instead of `ORDO_KEYSTORE`, `ORDO_UPLOAD_KEYSTORE_BASE64` with the already encoded keystore also works. By hand it works
via *GitHub › Repo › Settings › Secrets and variables › Actions › New repository secret*.

Optional repo variables (*Settings › Secrets and variables › Actions › Variables tab*):

| Variable | Default | Used for |
|---|---|---|
| `PLAY_TRACK` | `alpha` | Name of the closed track. `alpha` is the default track “Closed testing”; a track you create yourself is named as it was named in Play Console |
| `PLAY_RELEASE_STATUS` | `completed` | `draft` while the app has never been published (see step 1) |

### 6. Test

*Actions › Play closed testing › Run workflow* (branch `main`, upload checked). The log of the step
*Upload to Google Play* shows the uploaded `versionCode`; in Play Console the release appears under
*Closed testing*.

## Upload store texts

The texts in `fastlane/metadata/android/{de-DE,en-US}/` (title, short description and full description) go to
Play only by hand: *Actions › Play store listing › Run workflow*. By default **Only validate** is checked; Google
then only checks and changes nothing. For a real upload, clear the check. The workflow uses `fastlane supply`
2.241.2. It does not upload images and screenshots (`SUPPLY_SKIP_UPLOAD_IMAGES`, `SUPPLY_SKIP_UPLOAD_SCREENSHOTS`):
The files in `fastlane/metadata/android/<language>/images/` go into Play Console by hand
(*Store presence › Main store listing*). They are produced with `utils/store-images/` (the steps are in the `README.md` there):
`demo_media.py` (demo files only), `capture.sh` (captures on the device, only while Ordo is in the foreground), `compose.py` (frames
and headings from `shots.json`: order, crop, heading per language, color), `check.py`
(Play rules).

## Refresh the README images

`utils/readme-shots-refresh.sh <debug apk>` runs on the machine with the emulator (pop-os), after a green
nightly run. With `utils/readme-shots.sh` it takes fresh pictures of `origin/main` (its own emulator, sample
data only), and with `utils/readme-shots-sync.py` it takes only the PNGs that visibly changed into `docs/screenshots/`
and opens a pull request `bot/readme-shots-<date>` for that; if nothing changed, nothing happens. The README
links these files directly, and after the merge it shows the new pictures.

If a Maestro flow fails and `E2E_ISSUE=<number>` is set, `e2e/maestro/run.sh` comments on the issue with
the flow, the device and the path of the last screenshot on the test machine. Pictures of failures are never
committed.

## Troubleshooting

| Message | Cause |
|---|---|
| Warning “Upload skipped: GitHub secrets … missing” | Secrets are missing or empty, step 5 |
| `The caller does not have permission` | Service account not granted in Play Console, or not yet, step 4 |
| `Package not found: com.beko2210.ordo` | App still without a first AAB, step 1 |
| `Only releases with status draft may be created on draft app` | Set `PLAY_RELEASE_STATUS=draft`, step 1 |
| `APK specifies a version code that has already been used` | Run repeated (same run number); start a new run instead of *Re-run* |
| `The Android App Bundle was signed with the wrong key` | Wrong keystore in the secret; it must be the upload key stored in Play Console |
| `16 KB: FAIL` | A native library is not aligned to 16 KB pages; the upload does not happen |

## APK on GitHub releases

Publishing a GitHub release starts the workflow **Release APK** (`.github/workflows/release-apk.yml`). It builds the
optimized APK from the release tag, signs it and attaches `ordo-<version>.apk` with its SHA-256. For an existing
release: Actions → Release APK → Run workflow → tag.

- The APK is always signed with the same key (alias `ordo-github`), so each release installs over the one before.
  It is a different key than Google Play uses; switching between the Play version and the GitHub APK needs an uninstall.
- The key is in the repository secrets `ORDO_GITHUB_KEYSTORE_BASE64` and `ORDO_GITHUB_KEY_PASSWORD`. The backup is in
  the private vault under `ORDO_GITHUB_KEYSTORE_B64` and `ORDO_GITHUB_KEY_PASSWORD`. If the key is lost, users of the
  GitHub APK have to uninstall once.
- The workflow refuses an APK that is debuggable, contains LeakCanary or carries another certificate.
