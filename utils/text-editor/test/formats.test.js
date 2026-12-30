// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// The Markdown bar. "|" is the cursor, "<" and ">" are the ends of a selection.
import assert from "node:assert/strict"
import test from "node:test"
import { EditorState } from "@codemirror/state"
import { bold, bullets, codeBlock, heading, italic, link, quote, rule, table, tasks } from "../src/formats.js"

function after(command, marked, times = 1) {
  const places = [...marked.matchAll(/[|<>]/g)].map((match, i) => match.index - i)
  const view = { state: EditorState.create({ doc: marked.replace(/[|<>]/g, ""), selection: { anchor: places[0], head: places[1] ?? places[0] } }) }
  view.dispatch = tr => { view.state = tr.state }
  while (times--) command(view)
  const { from, to, empty } = view.state.selection.main, text = view.state.doc.toString()
  return empty ? text.slice(0, from) + "|" + text.slice(from) : text.slice(0, from) + "<" + text.slice(from, to) + ">" + text.slice(to)
}
const all = (command, cases) => { for (const [before, wanted, times] of cases) assert.equal(after(command, before, times), wanted, before) }

test("bold and back", () => all(bold, [
  ["a |b", "a **|b**"], ["a <b c> d", "a **<b c>** d"], ["a <b c> d", "a <b c> d", 2], ["<a b >\n", "**<a b>** \n"],
  ["mi|lk", "**mi|lk**"], ["mi|lk", "mi|lk", 2], ["|", "**|**"], ["|", "|", 2], ["x <**a**> y", "x <a> y"]
]))

test("slanted beside bold", () => {
  all(italic, [["mi|lk", "*mi|lk*"], ["mi|lk", "mi|lk", 2], ["**mi|lk**", "***mi|lk***"], ["***mi|lk***", "**mi|lk**"], ["x <*a*> y", "x <a> y"]])
  all(bold, [["*mi|lk*", "***mi|lk***"], ["***mi|lk***", "*mi|lk*"]])
})

test("quotes, a rule and a block of code", () => {
  const fences = ("```\n").repeat(150000)
  assert.equal(after(codeBlock, "<" + fences + ">"), "````\n<" + fences + ">\n````")
  all(quote, [["mi|lk", "> mi|lk"], ["mi|lk", "mi|lk", 2], ["<a\n\nb>", "> <a\n\n> b>"]])
  all(rule, [["|", "---\n|"], ["te|xt", "text\n\n---\n|"]])
  all(codeBlock, [["|", "```\n|\n```\n"], ["te|xt", "text\n\n```\n|\n```\n"], ["<a\nb>", "```\n<a\nb>\n```"]])
})

test("headings go round", () => all(heading, [
  ["mi|lk", "# mi|lk"], ["mi|lk", "### mi|lk", 3], ["mi|lk", "mi|lk", 4], ["|", "# |"], ["##### a|", "a|"], ["<  \n  >", "<  \n  >"], ["<a\n\nb>", "# <a\n\n# b>"]
]))

test("points and tasks", () => {
  all(bullets, [["mi|lk", "- mi|lk"], ["mi|lk", "mi|lk", 2], ["  1. a|", "  a|"], ["- [x] a|", "- a|"], ["<a\n\n  - b>", "- <a\n\n  - b>"], ["  |", "  - |"]])
  all(tasks, [["mi|lk", "- [ ] mi|lk"], ["- mi|lk", "- [ ] mi|lk"], ["- [x] a|", "a|"], ["<a\nb>", "- [ ] <a\n- [ ] b>"], ["|", "- [ ] |"]])
})

test("a link says what is missing", () => all(link, [
  ["|", "[|](https://)"], ["mi|lk", "[milk](https://|)"], ["<two words>", "[two words](https://|)"], ["<https://a.b/c>", "[|](https://a.b/c)"]
]))

// The cursor is in the first of its fields.
test("a table stands on its own", () => all(table, [
  ["|", "| | |  |\n| --- | --- |\n|  |  |\n"], ["te|xt\nmore", "text\n\n| | |  |\n| --- | --- |\n|  |  |\n\nmore"]
]))
