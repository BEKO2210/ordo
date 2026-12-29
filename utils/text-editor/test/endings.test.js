// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// The one promise the app relies on: what the page reports is, character for character, the file's text with the line
// endings it had. The app keeps a mirror from the reported changes; here the mirror is a string.
import assert from "node:assert/strict"
import test from "node:test"
import { EditorSelection, EditorState } from "@codemirror/state"
import { copyLineDown, history, moveLineDown, moveLineUp, redo, undo } from "@codemirror/commands"
import { applyChanges, changesOf, endingsExtension, fileText, markOf, openDoc, realOffset, docOffset } from "../src/endings.js"

function open(raw) {
  const { doc, fields } = openDoc(raw)
  const editor = { state: EditorState.create({ doc, extensions: [fields, endingsExtension, history()] }), mirror: raw }
  editor.dispatch = tr => {
    editor.mirror = applyChanges(editor.mirror, changesOf(tr))
    editor.state = tr.state
    assert.equal(editor.mirror, fileText(editor.state))
    // What is written is read again as what was shown: the same lines.
    const again = openDoc(editor.mirror)
    const read = EditorState.create({ doc: again.doc, extensions: [again.fields] })
    assert.equal(markOf(read) + again.doc, markOf(editor.state) + editor.state.doc)
  }
  editor.edit = spec => editor.dispatch(editor.state.update(spec))
  editor.undo = () => undo(editor)
  editor.redo = () => redo(editor)
  assert.equal(fileText(editor.state), raw)
  return editor
}

test("a file keeps its text whatever it is made of", () => {
  for (const raw of ["", "a", "\n", "\r", "\r\n", "\n\r", "\r\r\n", "\n\n\r\n\r", "a\r\nb\nc\rd", "﻿a\r\n", "\0 \u0085\u000b\f\t",
    "\ud800a\udc00\n", "😀\r\n", "x".repeat(200000), "a\r\n".repeat(5000), "a\nb\r\n".repeat(3000)]) open(raw)
})

test("a new line gets the ending the file mostly has", () => {
  const crlf = open("a\r\nb\r\n")
  crlf.edit({ changes: { from: 1, insert: "\nneu" } })
  assert.equal(crlf.mirror, "a\r\nneu\r\nb\r\n")
  const mostlyLf = open("a\nb\nc\r\n")
  mostlyLf.edit({ changes: { from: 0, insert: "0\n" } })
  assert.equal(mostlyLf.mirror, "0\na\nb\nc\r\n")
  const none = open("a")
  none.edit({ changes: { from: 1, insert: "\n" } })
  assert.equal(none.mirror, "a\n")
  const mac = open("a\rb\r")
  mac.edit({ changes: { from: 1, insert: "\n" } })
  assert.equal(mac.mirror, "a\r\rb\r")
})

test("pasted text takes the file's endings", () => {
  const editor = open("a\nb\n")
  editor.edit({ changes: { from: 0, insert: editor.state.toText("1\r\n2\r3\n") } })
  assert.equal(editor.mirror, "1\n2\n3\na\nb\n")
})

test("an odd ending goes with its line break and comes back with undo", () => {
  const editor = open("a\nb\r\nc\nd\n")
  editor.edit({ changes: { from: 3, to: 4 } })
  assert.equal(editor.mirror, "a\nbc\nd\n")
  editor.undo()
  assert.equal(editor.mirror, "a\nb\r\nc\nd\n")
  editor.redo()
  assert.equal(editor.mirror, "a\nbc\nd\n")
  editor.undo()
  editor.edit({ changes: { from: 0, to: editor.state.doc.length } })
  assert.equal(editor.mirror, "")
  editor.undo()
  assert.equal(editor.mirror, "a\nb\r\nc\nd\n")
})

test("two breaks that meet stay two", () => {
  // \r and \n beside each other would be read as one break, and the empty line between them would be gone.
  for (const [raw, from, written] of [["a\rb\nc", 2, "a\r\n\nc"], ["1\r2\r3\rb\n", 6, "1\r2\r3\r\n\n"],
    ["1\n2\n3\rb\n", 6, "1\n2\n3\r\n\n"], ["\r\rb\n", 2, "\r\r\n\n"], ["\rb\r\n", 1, "\r\r\n"]]) {
    const editor = open(raw)
    editor.edit({ changes: { from, to: from + 1 } })
    assert.equal(editor.mirror, written)
    editor.edit({ changes: { from, insert: "x" } })
    assert.equal(editor.mirror, raw.replace("b", "x"), "each is written as before once they are apart")
    editor.undo()
    editor.undo()
    assert.equal(editor.mirror, raw)
  }
})

test("the byte order mark is not shown and cannot be deleted", () => {
  const editor = open("\ufeffeins\r\nzwei")
  assert.equal(editor.state.doc.toString(), "eins\nzwei")
  assert.equal(realOffset(editor.state, 0), 1)
  assert.equal(docOffset(editor.state, 0), 0)
  assert.equal(docOffset(editor.state, 1), 0)
  editor.edit({ changes: { from: 0, insert: "x" } })
  assert.equal(editor.mirror, "\ufeffxeins\r\nzwei")
  editor.edit({ changes: { from: 0, to: editor.state.doc.length } })
  assert.equal(editor.mirror, "\ufeff")
  editor.undo()
  assert.equal(editor.mirror, "\ufeffeins\r\nzwei")
})

test("offsets go there and back", () => {
  const raw = "a\r\nbb\nc\r\n\r\r\ne"
  const { state } = open(raw)
  for (let pos = 0; pos <= state.doc.length; pos++) assert.equal(docOffset(state, realOffset(state, pos)), pos)
  assert.equal(realOffset(state, state.doc.length), raw.length)
  // Between \r and \n there is no place in the document: the line's end.
  assert.equal(docOffset(state, 2), 1)
})

// A small generator with a seed: a failure names the round to repeat.
function random(seed) {
  let a = seed
  return n => {
    a = (a + 0x6d2b79f5) | 0
    let t = Math.imul(a ^ (a >>> 15), 1 | a)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) % n
  }
}

test("any editing, undo and redo keep the mirror exact, and undoing all brings the file back", () => {
  const PIECES = ["a", "bc", "\n", "\r\n", "\r", "ä", "😀", "\t", " ", "\n\n", "\r\n\r\n", "﻿"]
  for (let round = 0; round < 1500; round++) {
    const pick = random(round)
    const text = () => Array.from({ length: pick(8) }, () => PIECES[pick(PIECES.length)]).join("")
    const raw = Array.from({ length: pick(6) }, text).join("")
    const editor = open(raw)
    try {
      for (let step = 0; step < 25; step++) {
        const length = editor.state.doc.length
        const at = () => pick(length + 1)
        switch (pick(9)) {
          case 0: editor.undo(); break
          case 1: editor.redo(); break
          case 2: editor.edit({ selection: EditorSelection.single(at(), at()) }); break
          case 3: moveLineDown(editor); break
          case 4: moveLineUp(editor); break
          case 5: copyLineDown(editor); break
          case 6: {
            // Several places at once, as "replace all" does. CodeMirror turns a selection inside a replaced place
            // around (from > to), so there is none, there as here.
            editor.edit({ selection: { anchor: 0 } })
            const cuts = [at(), at(), at(), at()].sort((x, y) => x - y)
            editor.edit({ changes: [{ from: cuts[0], to: cuts[1], insert: editor.state.toText(text()) },
              { from: cuts[2], to: cuts[3], insert: editor.state.toText(text()) }] })
            break
          }
          default: {
            const [from, to] = [at(), at()].sort((x, y) => x - y)
            editor.edit({ selection: { anchor: from } })
            editor.edit({ changes: { from, to: pick(2) ? from : to, insert: editor.state.toText(text()) }, userEvent: "input.type" })
          }
        }
      }
      while (editor.undo());
      assert.equal(editor.mirror, raw)
      while (editor.redo());
    } catch (e) {
      e.message = `round ${round}, ${JSON.stringify(raw)}: ${e.message}`
      throw e
    }
  }
})
