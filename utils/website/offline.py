# SPDX-License-Identifier: GPL-3.0-or-later
"""Local browser checks. All URLs resolve to files, even for workers and fonts."""
import os
from pathlib import Path
from urllib.parse import unquote, urlsplit

HERE = Path(__file__).resolve().parent
SHOTS = HERE / ".shots"
DOCS = HERE.parents[1] / "docs"
BASE = "https://ordo.invalid/ordo/"


def launch(pw):
    # Allow a preinstalled Chromium even if the Python binding is newer/older.
    shells = Path.home().glob(".cache/ms-playwright/chromium_headless_shell-*/**/chrome-headless-shell")
    shell = os.environ.get("CHROMIUM") or max(shells, default=None)
    return pw.chromium.launch(executable_path=shell, args=[
        "--disable-background-networking", "--disable-features=MediaRouter,OptimizationHints",
        "--host-resolver-rules=MAP * ~NOTFOUND", "--disable-component-update",
    ])


def context(browser, before=False, **kwargs):
    ctx = browser.new_context(offline=True, service_workers="block", **kwargs)

    def serve(route):
        url = route.request.url
        if not url.startswith(BASE):
            route.abort()
            return
        name = unquote(urlsplit(url[len(BASE):]).path)
        if not name or name.endswith("/"):
            name += "index.html"
        root = SHOTS / "before" if before and name.endswith((".html", ".js", ".css")) else DOCS
        path = (root / name).resolve()
        if path.is_relative_to(root) and path.is_file():
            route.fulfill(path=path)
        else:
            route.fulfill(status=404, body="")

    ctx.route("**/*", serve)
    return ctx
