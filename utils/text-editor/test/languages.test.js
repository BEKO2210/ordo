// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// Every language is found by the names of its files and colours what its files are made of.
import assert from "node:assert/strict"
import { mkdtempSync, rmSync } from "node:fs"
import { createRequire } from "node:module"
import { tmpdir } from "node:os"
import { join } from "node:path"
import test from "node:test"
import { buildSync } from "esbuild"

// Bundled like the page: the languages are required late, which Node does not know in a module.
const dir = mkdtempSync(join(tmpdir(), "ordo-text-"))
buildSync({
  absWorkingDir: join(import.meta.dirname, ".."), outfile: join(dir, "languages.cjs"), bundle: true, format: "cjs", conditions: ["import"],
  stdin: { contents: 'export * from "./src/languages.js"; export { highlightTree } from "@lezer/highlight"; ' +
    'export { EditorState } from "@codemirror/state"; export { ensureSyntaxTree } from "@codemirror/language"', resolveDir: join(import.meta.dirname, "..") }
})
const { codeStyle, EditorState, ensureSyntaxTree, highlightTree, isMarkdown, languageOf } = createRequire(import.meta.url)(join(dir, "languages.cjs"))
rmSync(dir, { recursive: true })

const colors = new Map(codeStyle.module.getRules().split("}").flatMap(rule =>
  rule.match(/\.(\S+) \{.*?color: var\(--(\w+)\)/)?.slice(1) ? [rule.match(/\.(\S+) \{.*?color: var\(--(\w+)\)/).slice(1)] : []))

/** The colour of each piece of [text] that has one. */
function colored(name, text) {
  const pieces = {}
  highlightTree(languageOf(name).parser.parse(text), codeStyle, (from, to, classes) => {
    for (const one of classes.split(" ")) if (colors.has(one)) pieces[text.slice(from, to)] = colors.get(one)
  })
  return pieces
}

const samples = {
  "a.js": ["// say\nfunction f() { return `x` + 12 }", { "// say": "comment", return: "keyword", "`x`": "string", 12: "number", f: "name" }],
  "a.ts": ["let a: string = 'x' as Foo", { let: "keyword", Foo: "type", "'x'": "string" }],
  "a.tsx": ["const a = <b c='d'>x</b>", { const: "keyword", b: "type", c: "name", "'d'": "string" }],
  "a.json": ['{"a": "b", "c": 1.5, "d": true}', { '"a"': "name", '"b"': "string", "1.5": "number", true: "keyword" }],
  "a.html": ["<p class=\"x\">y</p><script>let a</script><style>b { color: red }</style><!-- z -->",
    { p: "type", class: "name", '"x"': "string", let: "keyword", color: "name", "<!-- z -->": "comment" }],
  "a.svg": ["<a b=\"c\"/>", { a: "type", b: "name", '"c"': "string" }],
  "a.css": ["p { color: #fff } /* x */", { color: "name", "#fff": "number", "/* x */": "comment" }],
  "a.py": ["def f(): # x\n  return 'y'", { def: "keyword", f: "name", "# x": "comment", "'y'": "string" }],
  "A.java": ["class A { int b = 1; } // x", { class: "keyword", int: "type", 1: "number", "// x": "comment" }],
  "a.CPP": ["int main() { return 0; }", { return: "keyword", main: "name", 0: "number" }],
  "a.rs": ["fn f() { let a = \"x\"; }", { fn: "keyword", f: "name", '"x"': "string" }],
  "a.go": ["func f() { return 1 }", { func: "keyword", 1: "number" }],
  "a.php": ["<p><?php echo 'x'; // y\n?></p>", { echo: "keyword", "'x'": "string", p: "type" }],
  "a.sql": ["SELECT 'x' FROM a -- y", { SELECT: "keyword", "'x'": "string", "-- y": "comment" }],
  "a.yml": ["a: 'b' # c", { a: "name", "'b'": "string", "# c": "comment" }],
  "a.kt": ["fun f() = \"x\" // y", { fun: "keyword", '"x"': "string", "// y": "comment" }],
  "a.cs": ["return \"x\"; // y", { return: "keyword", '"x"': "string", "// y": "comment" }],
  "a.dart": ["return 'x'; // y", { return: "keyword", "// y": "comment" }],
  "build.gradle": ["def a = 'x' // y", { def: "keyword", "'x'": "string", "// y": "comment" }],
  "a.swift": ["func f() { } // y", { func: "keyword", "// y": "comment" }],
  "a.rb": ["def f # y\nend", { def: "keyword", "# y": "comment" }],
  "a.lua": ["local a = 'x' -- y", { local: "keyword", "'x'": "string", "-- y": "comment" }],
  ".bashrc": ["if true; then echo 'x'; fi # y", { if: "keyword", "'x'": "string", "# y": "comment" }],
  "a.ps1": ["function f { } # y", { function: "keyword", "# y": "comment" }],
  "a.toml": ["a = \"b\" # c", { a: "name", '"b"': "string", "# c": "comment" }],
  "a.ini": ["[x]\na=b\n; c", { "[x]": "type", a: "name", b: "string", "; c": "comment" }],
  "a.diff": ["-x\n+y\n", { "-x": "error", "+y": "string" }],
  "a.md": ["# T\n**b** `c` [l](http://x)\n```js\nlet a\n```\n> q", { T: "type", c: "name", l: "name", let: "keyword", q: "string" }]
}

test("each language colours its files", () => {
  for (const [name, [text, expected]] of Object.entries(samples)) {
    const pieces = colored(name, text)
    for (const [piece, color] of Object.entries(expected)) {
      const found = pieces[piece] ?? Object.entries(pieces).find(([key]) => key.trim() == piece || key.includes(piece))?.[1]
      assert.equal(found, color, `${name}: ${piece} in ${JSON.stringify(pieces)}`)
    }
  }
})

test("a name tells the language", () => {
  assert.equal(languageOf("a.KTS"), languageOf("b.kt"))
  assert.ok(isMarkdown(languageOf("README.md")))
  for (const name of ["", "a", "a.", "a.txt", "a.log", "kt", "a.kt.bak", "a.constructor", "a.__proto__"]) assert.equal(languageOf(name), null, name)
  assert.ok(!isMarkdown(languageOf("a.txt")))
})

// A file made to break a grammar: signs that open something, thousands of times, on one line and on many. The text has to open and to
// take a key; its colours may be missing.
const openers = ["(", "[", "{", "<a>", "$(", "$((", "${", "`${", "\"${", "\"$(", "/*", "> ", "- ", "**", "![", "\\", "'", "\"", "<div><script>", "#{", "<?php (", "`",
  "|", "@(", "? ", "x"]
for (const name of Object.keys(samples)) test("a hostile file cannot keep the text away: " + name, () => {
  for (const opener of openers) for (const [text, layout] of [[opener.repeat(5000), "one line"], [(opener + "\n").repeat(2000), "many"],
    ["$" + opener.repeat(20000), "a very long one"], ["$" + opener.repeat(9990 / opener.length), "one that is just coloured"]]) {
    const start = performance.now()
    let state = EditorState.create({ doc: text, extensions: [languageOf(name)] })
    state = state.update({ changes: { from: text.length, insert: "a" } }).state
    const millis = performance.now() - start
    assert.ok(millis < 1500, `${JSON.stringify(opener)} on ${layout}: ${millis} ms`)
    // As it goes on reading behind the text. What the colours themselves fail at, CodeMirror gives up by itself (page.html).
    ensureSyntaxTree(state, state.doc.length, name == "a.yml" ? 1500 : 30)
  }
})
