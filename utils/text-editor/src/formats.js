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

const MARK = "**"
export function bold(view) {
  const { state } = view
  write(view, state.changeByRange(range => {
    const { from, to, words } = wordsOf(state, range)
    const outside = state.sliceDoc(from - MARK.length, from) == MARK && state.sliceDoc(to, to + MARK.length) == MARK
    if (outside) return {
      changes: [{ from: from - MARK.length, to: from }, { from: to, to: to + MARK.length }],
      range: EditorSelection.range(range.anchor - MARK.length, range.head - MARK.length)
    }
    if (words.length > 2 * MARK.length && words.startsWith(MARK) && words.endsWith(MARK)) return {
      changes: [{ from, to: from + MARK.length }, { from: to - MARK.length, to }],
      range: EditorSelection.range(from, to - 2 * MARK.length)
    }
    return {
      changes: [{ from, insert: MARK }, { from: to, insert: MARK }],
      range: range.empty ? EditorSelection.cursor(range.head + MARK.length) : EditorSelection.range(from + MARK.length, to + MARK.length)
    }
  }))
}

/** Gives each line selected the start that [startOf] makes of the one it has, "  - [x] " of "  - [x] milk". Empty lines stay. */
function startLines(view, pattern, startOf) {
  const { state } = view, { main } = state.selection
  const first = state.doc.lineAt(main.from).number, last = state.doc.lineAt(main.to).number
  let lines = []
  for (let number = first; number <= last; number++) lines.push(state.doc.line(number))
  if (lines.length > 1) lines = lines.filter(line => line.text.trim())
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

export function link(view) {
  const { state } = view, { from, to, words } = wordsOf(state, state.selection.main)
  const isAddress = /^(https?:\/\/|www\.)\S+$/.test(words)
  const insert = isAddress ? `[](${words})` : `[${words}](https://)`
  // Where something is still missing: the name of an address, the address of a name.
  const cursor = from + (isAddress || !words ? 1 : insert.length - 1)
  write(view, { changes: { from, to, insert }, selection: { anchor: cursor } })
}

export function table(view) {
  const { state } = view, line = state.doc.lineAt(state.selection.main.head)
  // A table starts after an empty line, or it would belong to the paragraph above.
  const before = line.text.trim() ? "\n\n" : "", cells = "|  |  |", at = line.text.trim() ? line.to : line.from
  write(view, {
    changes: { from: at, to: line.to, insert: state.toText(`${before}${cells}\n| --- | --- |\n${cells}\n`) },
    selection: { anchor: at + before.length + 2 }
  })
}
