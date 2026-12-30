// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// What the bar writes into a Markdown file. Each command is a function of the view, like CodeMirror's own, and a second tap takes
// back what the first one did.
import { EditorSelection } from "@codemirror/state"

const write = (view, spec) => view.dispatch(view.state.update(spec, { scrollIntoView: true, userEvent: "input" }))

/** The word at the cursor, or what is selected without the space around it: "** a**" would not be bold. */
function wordsOf(state, range) {
  const { from, to } = range.empty ? state.wordAt(range.head) ?? range : range
  const text = state.sliceDoc(from, to), words = text.trim()
  const start = words ? from + text.indexOf(words) : from
  return { from: start, to: start + words.length, words }
}

/** Puts [mark] around the words, or takes it away. */
const around = mark => view => {
  const { state } = view, { length } = mark
  // One star is slanted, two are bold, three are both.
  const isMark = stars => length == 1 ? stars.length % 2 == 1 : stars.length >= 2
  const first = text => /^\**/.exec(text)[0], last = text => /\**$/.exec(text)[0]
  write(view, state.changeByRange(range => {
    const { from, to, words } = wordsOf(state, range)
    const outside = isMark(last(state.sliceDoc(Math.max(0, from - 3), from))) && isMark(first(state.sliceDoc(to, to + 3)))
    if (outside) return {
      changes: [{ from: from - length, to: from }, { from: to, to: to + length }],
      range: EditorSelection.range(range.anchor - length, range.head - length)
    }
    if (words.length > 2 * length && isMark(first(words)) && isMark(last(words))) return {
      changes: [{ from, to: from + length }, { from: to - length, to }],
      range: EditorSelection.range(from, to - 2 * length)
    }
    return {
      changes: [{ from, insert: mark }, { from: to, insert: mark }],
      range: range.empty ? EditorSelection.cursor(range.head + length) : EditorSelection.range(from + length, to + length)
    }
  }))
}

export const bold = around("**")
export const italic = around("*")

/** Gives each line selected the start that [startOf] makes of the one it has, "  - [x] " of "  - [x] milk". Empty lines stay. */
function startLines(view, pattern, startOf) {
  const { state } = view, { main } = state.selection
  const first = state.doc.lineAt(main.from).number, last = state.doc.lineAt(main.to).number
  let lines = []
  for (let number = first; number <= last; number++) lines.push(state.doc.line(number))
  if (lines.length > 1) lines = lines.filter(line => line.text.trim())
  if (!lines.length) return
  const starts = lines.map(line => pattern.exec(line.text)[0])
  const next = startOf(starts)
  const changes = state.changes(lines.map((line, i) => ({ from: line.from, to: line.from + starts[i].length, insert: next(starts[i]) })))
  // Behind the new start, not before it.
  write(view, { changes, selection: state.selection.map(changes, 1) })
}

export const heading = view => startLines(view, /^(#{1,6}\s+)?/, ([start]) => {
  const level = start.trim().length
  const next = level < 3 ? "#".repeat(level + 1) + " " : ""
  return () => next
})

const POINT = /^\s*((?:[-*+]|\d+[.)])\s+(\[[ xX]\]\s+)?)?/
const points = (wanted, start) => view => startLines(view, POINT, starts => {
  const all = starts.every(start => wanted.test(start))
  return old => /^\s*/.exec(old)[0] + (all ? "" : start)
})
export const bullets = points(/^\s*(?:[-*+]|\d+[.)])\s+$/, "- ")
export const tasks = points(/\[[ xX]\]\s+$/, "- [ ] ")

export const quote = view => startLines(view, /^(\s*>\s?)?/, starts => {
  const all = starts.every(start => start)
  return old => all ? "" : old || "> "
})

/** Puts [text] on lines of its own, with an empty one before it, and the cursor [at] in it. */
function insertBelow(view, text, at) {
  const { state } = view, line = state.doc.lineAt(state.selection.main.head), before = line.text.trim() ? "\n\n" : ""
  const from = line.text.trim() ? line.to : line.from
  write(view, { changes: { from, to: line.to, insert: state.toText(before + text) }, selection: { anchor: from + before.length + at } })
}

export const rule = view => insertBelow(view, "---\n", 4)

/** Around the lines that are selected, or a new one. */
export function codeBlock(view) {
  const { state } = view, { main } = state.selection
  if (main.empty) return insertBelow(view, "```\n\n```\n", 4)
  const from = state.doc.lineAt(main.from).from, to = state.doc.lineAt(main.to).to
  // A fence in the lines needs a longer one around them.
  let length = 3
  for (const [run] of state.sliceDoc(from, to).matchAll(/^ *`{3,}/gm)) length = Math.max(length, run.trim().length + 1)
  const fence = "`".repeat(length)
  write(view, { changes: [{ from, insert: state.toText(fence + "\n") }, { from: to, insert: state.toText("\n" + fence) }] })
}

export function link(view) {
  const { state } = view, { from, to, words } = wordsOf(state, state.selection.main)
  const isAddress = /^(https?:\/\/|www\.)\S+$/.test(words)
  const insert = isAddress ? `[](${words})` : `[${words}](https://)`
  // Where something is still missing: the name of an address, the address of a name.
  const cursor = from + (isAddress || !words ? 1 : insert.length - 1)
  write(view, { changes: { from, to, insert }, selection: { anchor: cursor } })
}

// A table starts after an empty line, or it would belong to the paragraph above.
export const table = view => insertBelow(view, "|  |  |\n| --- | --- |\n|  |  |\n", 2)
