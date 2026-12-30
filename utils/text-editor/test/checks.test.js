// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// What is marked as wrong, and that a correct file never is. The files in ../samples/ are written for this test; on 30.12.2026 each checked
// language was also read from up to 800 files of other projects without a single mark, which is why Rust, C, PHP, TypeScript and JSX,
// where some had one, are not checked.
import assert from "node:assert/strict"
import { readdirSync, readFileSync } from "node:fs"
import { join } from "node:path"
import test from "node:test"
import { bundled } from "./bundled.js"

const { codeStyle, EditorState, highlightTree, languageOf, problemsOf } = bundled(`export * from "./src/languages.js"; export * from "./src/checks.js";
  export { highlightTree } from "@lezer/highlight"; export { EditorState } from "@codemirror/state"`)
const samples = readdirSync(join(import.meta.dirname, "../samples"))
const read = name => readFileSync(join(import.meta.dirname, "../samples", name), "utf8")
const problems = (name, text) => {
  const state = EditorState.create({ doc: text, extensions: [languageOf(name) ?? []] })
  return problemsOf(state, name).map(({ from, to, kind, name }) => [kind, state.doc.lineAt(from).number, state.sliceDoc(from, to), name].filter(part => part != null))
}

for (const name of samples) test("a correct file has no mark: " + name, () => assert.deepEqual(problems(name, read(name)), []))

const inks = new Map(codeStyle.module.getRules().split("}").flatMap(rule => {
  const found = rule.match(/\.(\S+) \{.*?color: var\(--(\w+)\)/)
  return found ? [found.slice(1)] : []
}))
for (const name of samples) test("words, texts, numbers and comments differ: " + name, () => {
  const text = read(name), used = new Set()
  highlightTree(languageOf(name).parser.parse(text), codeStyle, (from, to, classes) => classes.split(" ").forEach(one => used.add(inks.get(one))))
  // JSON knows no comments; in XML and HTML a name and a tag stand for the words, and a number is a text there.
  const wanted = name.endsWith(".json") ? ["keyword", "string", "number", "name"] : /xml|html/.test(name) ? ["type", "name", "string", "comment"]
    : /css|yml/.test(name) ? ["string", "comment", "name"] : name.endsWith(".sh") ? ["keyword", "string", "comment", "name"] : ["keyword", "string", "number", "comment"]
  assert.deepEqual(wanted.filter(ink => !used.has(ink)), [], [...used].join())
})

test("what is missing is said where it is sure", () => {
  assert.deepEqual(problems("a.java", "class A {\n  int f(int a) { return (a + 1; }\n}\n"), [["bracketClose", 2, "}"]])
  assert.deepEqual(problems("a.java", "class A {\n  void f() {\n  }\n"), [["bracketOpen", 1, "{"]])
  assert.deepEqual(problems("a.js", "f(1))\n"), [["bracketClose", 1, ")"]])
  assert.deepEqual(problems("a.py", "a = [1, 2\n"), [["bracketOpen", 1, "["]])
  // Something is wrong here too, but not surely what: nothing is said.
  assert.deepEqual(problems("a.js", "let let = = 1\n"), [])
  // JSX with a comment in it is more than this grammar reads.
  assert.deepEqual(problems("a.js", "const a = (<b>{/* x */}</b>);\n"), [])
})

test("JSON as JSON.parse reads it", () => {
  assert.deepEqual(problems("a.json", '{\n  "a": [1, 2\n}\n'), [["bracketClose", 3, "}"]])
  assert.deepEqual(problems("a.json", '{"a": 1'), [["bracketOpen", 1, "{"]])
  assert.deepEqual(problems("a.json", '{\n  "a": 1,\n}\n').map(([kind, line]) => [kind, line]), [["wrong", 3]])
  assert.deepEqual(problems("a.json", '{"a": tru}').map(([kind, line]) => [kind, line]), [["wrong", 1]])
  assert.deepEqual(problems("a.json", " \n"), [])
})

test("XML: tags that do not end or never began", () => {
  assert.deepEqual(problems("a.xml", "<a>\n  <b>\n</a>\n"), [["tagOpen", 2, "<b>", "b"]])
  assert.deepEqual(problems("a.xml", "<a>\n</b>\n</a>\n"), [["tagClose", 2, "</b>", "b"]])
  assert.deepEqual(problems("a.xml", "<a>\n<b/>\n"), [["tagOpen", 1, "<a>", "a"]])
  assert.deepEqual(problems("a.xml", "<a>\n<b c='\n</a>\n"), [["wrong", 2, "<"]])
})

test("a file made to be slow, or a very large one, is let be", () => {
  assert.deepEqual(problems("a.xml", "<a>".repeat(30000) + "</a>".repeat(30000)), [])
  assert.equal(problems("a.xml", "<a>".repeat(30000) + "</b>".repeat(30000)).length, 20)
  for (const [name, text] of [["a.json", "[".repeat(290000)], ["a.xml", "<a>".repeat(90000)], ["a.java", "(".repeat(290000)], ["a.xml", "<!--".repeat(70000)],
    ["a.json", " ".repeat(400000) + "x"]]) {
    const start = performance.now()
    problems(name, text)
    assert.ok(performance.now() - start < 3000, `${name}: ${performance.now() - start} ms`)
  }
})
