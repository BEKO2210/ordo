#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Downloads the universal APK Google Play generated from an uploaded bundle, signed and processed as Play serves it.

Play changes a bundle after the upload (its own translations, its installer check). On 23 December 2026 that made
Ordo 1.3.3 and 1.3.4 impossible to install, and nothing on our side saw it: the bundle we built was fine. The upload
workflow therefore installs what Play made of it on an emulator before anyone promotes the build.

Env: PLAY_SERVICE_ACCOUNT_JSON (service account key).
Usage: play_generated_apk.py <versionCode> <output.apk>
https://developers.google.com/android-publisher/api-ref/rest/v3/generatedapks
"""
import json
import os
import shutil
import sys
import time
import urllib.error
import urllib.request

PACKAGE = "com.beko2210.ordo"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/generatedApks"


def token():
    from google.oauth2 import service_account  # pip install google-auth
    from google.auth.transport.requests import Request
    info = json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"])
    creds = service_account.Credentials.from_service_account_info(
        info, scopes=["https://www.googleapis.com/auth/androidpublisher"])
    creds.refresh(Request())
    return creds.token


def universal_download_id(listing):
    """The download id of the universal APK in a generatedApks.list answer, or None while Play is still at work."""
    for generated in listing.get("generatedApks", []):
        universal = generated.get("generatedUniversalApk")
        if universal and universal.get("downloadId"):
            return universal["downloadId"]
    return None


def main(version_code, output):
    headers = {"Authorization": f"Bearer {token()}"}
    download_id = None
    # Play needs a moment after the upload before the generated APKs exist.
    for attempt in range(20):
        try:
            with urllib.request.urlopen(urllib.request.Request(f"{API}/{version_code}", headers=headers), timeout=60) as r:
                download_id = universal_download_id(json.load(r))
        except urllib.error.HTTPError as e:
            if e.code not in (404, 409, 500, 503):
                raise
        if download_id:
            break
        print(f"not generated yet, attempt {attempt + 1}", flush=True)
        time.sleep(30)
    if not download_id:
        sys.exit(f"Play generated no universal APK for {version_code}")
    url = f"{API}/{version_code}/downloads/{download_id}:download?alt=media"
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=600) as r, open(output, "wb") as f:
        shutil.copyfileobj(r, f)
    print(f"{output}: {os.path.getsize(output)} bytes")


def self_test():
    assert universal_download_id({}) is None
    assert universal_download_id({"generatedApks": [{"generatedSplitApks": [{"downloadId": "s"}]}]}) is None
    assert universal_download_id({"generatedApks": [{"generatedUniversalApk": {"downloadId": "u1"}}]}) == "u1"
    print("ok")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        main(sys.argv[1], sys.argv[2])
    else:
        sys.exit(__doc__)
