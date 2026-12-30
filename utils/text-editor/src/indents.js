// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// How a file is indented, and the fine lines that show it.
import { countColumn } from "@codemirror/state"
import { indentUnit } from "@codemirror/language"
import { Decoration, ViewPlugin } from "@codemirror/view"

/** A tab where the file has tabs, else as many spaces as its least indented line. */
export function indentOf(doc) {
  let spaces = 0
  for (const line of doc.iterLines(1, Math.min(doc.lines, 1000) + 1)) {
    if (line[0] == "\t") return "\t"
    const count = line.search(/[^ ]/)
    if (count > 1 && (!spaces || count < spaces)) spaces = count
  }
  return " ".repeat(spaces && spaces <= 8 ? spaces : 4)
}

/** How wide a tab is: as the file says to other editors in its first or last lines ("vim: ts=8", "tab-width: 2"), else 4. */
export function tabOf(doc) {
  const { lines } = doc
  for (let n = 1; n <= lines; n = n == 5 && lines > 10 ? lines - 4 : n + 1) {
    const said = /(?:\b(?:vim?|ex):.*\b(?:ts|tabstop)=|-\*-.*\btab-width:\s*|^\W*tab-width:\s*)(\d+)/i.exec(doc.line(n).text.slice(0, 300))
    if (said && said[1] >= 1 && said[1] <= 16) return Number(said[1])
  }
  return 4
}

const MAX_COLUMN = 200
const BLANKS_CROSSED = 50

/** Each step of the indent gets a line; they go on through empty lines within a block. */
export const indentLines = ViewPlugin.fromClass(class {
  constructor(view) { this.decorations = this.lines(view) }
  update(update) {
    if (update.docChanged || update.viewportChanged) this.decorations = this.lines(update.view)
  }
  lines(view) {
    const { state } = view, unit = state.facet(indentUnit), step = countColumn(unit, state.tabSize)
    const indentAt = number => {
      const { text } = state.doc.line(number), end = text.search(/\S/)
      return end < 0 ? -1 : Math.min(MAX_COLUMN, countColumn(text.slice(0, end), state.tabSize))
    }
    /** The next indent there is from [number] on, in the direction of [by]. */
    const near = (number, by) => {
      for (let i = 0; i < BLANKS_CROSSED && number >= 1 && number <= state.doc.lines; i++, number += by) {
        const indent = indentAt(number)
        if (indent >= 0) return indent
      }
      return 0
    }
    const lines = []
    let last = 0
    for (const { from, to } of view.visibleRanges) for (let pos = from; pos <= to;) {
      const line = state.doc.lineAt(pos)
      let indent = indentAt(line.number)
      if (indent < 0) indent = Math.min(near(line.number - 1, -1), near(line.number + 1, 1))
      // Only whole steps: a comment that is one space further in is on no step of its own.
      indent -= indent % step
      if (indent > 0 && line.from >= last) {
        lines.push(Decoration.line({ class: "cm-indented", attributes: { style: `--indent: ${indent}ch; --step: ${step}ch` } }).range(line.from))
        last = line.from + 1
      }
      pos = line.to + 1
    }
    return Decoration.set(lines)
  }
}, { decorations: plugin => plugin.decorations })
