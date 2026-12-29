// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// Bundles the page into the folder given (default: the app's assets). The same input gives the same bytes.
import { readFileSync, writeFileSync } from "node:fs"
import { dirname, join } from "node:path"
import { fileURLToPath } from "node:url"
import { gzipSync } from "node:zlib"
import { build } from "esbuild"

const here = dirname(fileURLToPath(import.meta.url))
const out = process.argv[2] ?? join(here, "../../app/src/main/assets/text-editor")
const result = await build({
  absWorkingDir: here, entryPoints: ["src/main.js"], outfile: join(out, "editor.js"), bundle: true, minify: true, format: "iife",
  // Same as MIN_CHROMIUM in TextEditorPage.kt.
  target: "chrome80",
  // Also for the languages, which are required late: their other form would bring a second CodeMirror along.
  conditions: ["import"], legalComments: "none", metafile: true,
  banner: { js: "// Built from utils/text-editor by its check.sh, do not edit. CodeMirror and Lezer: MIT License, Marijn Haverbeke and others. marked: MIT License, MarkedJS, Christopher Jeffrey." }
})
const twice = Object.keys(result.metafile.inputs).filter(path => path.endsWith(".cjs"))
if (twice.length) throw new Error("bundled in two forms: " + twice)
writeFileSync(join(out, "index.html"), readFileSync(join(here, "src/index.html")))
const packages = new Set(Object.keys(result.metafile.inputs).flatMap(path => path.match(/node_modules\/((?:@[^/]+\/)?[^/]+)/)?.[1] ?? []))
const script = readFileSync(join(out, "editor.js"))
console.log(`${script.length} bytes, ${gzipSync(script, { level: 9 }).length} compressed; ${[...packages].sort().join(" ")}`)
