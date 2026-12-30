// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// How wide a tab is, and that Enter goes on where the language would.
import assert from "node:assert/strict"
import test from "node:test"
import { bundled } from "./bundled.js"

const { EditorState, indentUnit, insertNewlineAndIndent, languageOf, tabOf, toggleComment } = bundled(`export * from "./src/languages.js"; export * from "./src/indents.js";
  export { EditorState } from "@codemirror/state"; export { indentUnit } from "@codemirror/language"; export { insertNewlineAndIndent, toggleComment } from "@codemirror/commands"`)
const after = (command, name, marked) => {
  const at = marked.indexOf("|")
  const view = { state: EditorState.create({ doc: marked.replace("|", ""), selection: { anchor: at }, extensions: [languageOf(name) ?? [], indentUnit.of("    ")] }) }
  view.dispatch = tr => { view.state = tr.state }
  command(view)
  const { head } = view.state.selection.main, text = view.state.doc.toString()
  return text.slice(0, head) + "|" + text.slice(head)
}

test("the file says how wide a tab is", () => {
  const tab = text => tabOf(EditorState.create({ doc: text }).doc)
  assert.equal(tab("a\n\tb\n"), 4)
  assert.equal(tab("# vim: set ts=8 sw=2:\na"), 8)
  assert.equal(tab("a\n".repeat(50) + "/* vim: tabstop=2 */"), 2)
  assert.equal(tab("// -*- mode: c; tab-width: 3 -*-"), 3)
  assert.equal(tab("a\n".repeat(20) + "# vim: ts=8\n" + "a\n".repeat(20)), 4)
  assert.equal(tab("// vim: ts=99"), 4)
})

test("Enter goes on where the language would", () => {
  for (const [name, start] of Object.entries({ "a.kt": "fun f() {", "a.java": "class A {", "a.js": "function f() {", "a.ts": "function f() {",
    "a.cpp": "int f() {", "a.rs": "fn f() {", "a.go": "func f() {", "a.php": "<?php\nfunction f() {", "a.css": "a {", "a.sh": "    a" })) {
    assert.equal(after(insertNewlineAndIndent, name, start + "|"), start + "\n    |", name)
  }
  assert.equal(after(insertNewlineAndIndent, "a.py", "def f():|"), "def f():\n    |")
  assert.equal(after(insertNewlineAndIndent, "a.json", '{"a": [|]}'), '{"a": [\n    |\n]}')
  assert.equal(after(insertNewlineAndIndent, "a.xml", "<a>|"), "<a>\n    |")
  assert.equal(after(insertNewlineAndIndent, "a.txt", "    a|"), "    a\n    |")
})

test("a comment and back", () => {
  for (const [name, commented] of [["a.kt", "// a|"], ["a.py", "# a|"], ["a.xml", "<!-- a| -->"], ["a.css", "/* a| */"], ["a.sql", "-- a|"], ["a.sh", "# a|"]]) {
    assert.equal(after(toggleComment, name, "a|"), commented, name)
    assert.equal(after(toggleComment, name, commented), "a|", name)
  }
  assert.equal(after(toggleComment, "a.json", "a|"), "a|")
})
