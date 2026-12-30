// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
import { mkdtempSync, rmSync } from "node:fs"
import { createRequire } from "node:module"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { buildSync } from "esbuild"

/** What [contents] exports, bundled like the page: the languages are required late, which Node does not know in a module. */
export function bundled(contents) {
  const dir = mkdtempSync(join(tmpdir(), "ordo-text-")), outfile = join(dir, "bundled.cjs"), root = join(import.meta.dirname, "..")
  try {
    buildSync({ absWorkingDir: root, outfile, bundle: true, format: "cjs", conditions: ["import"], stdin: { contents, resolveDir: root } })
    return createRequire(import.meta.url)(outfile)
  } finally {
    rmSync(dir, { recursive: true })
  }
}
