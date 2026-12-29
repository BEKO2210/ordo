// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// CodeMirror counts a line break as one character and forgets how it was written. Here that is remembered, also through
// undo, so that the file's own text and its offsets ("real") can be told from the document at any time.
import { Facet, MapMode, RangeSet, RangeValue, StateEffect, StateField, Text } from "@codemirror/state"
import { invertedEffects } from "@codemirror/commands"

const BREAK = /\r\n?|\n/g

/** A line break written differently from most in the file, noted right before the break's one character. */
class Ending extends RangeValue {
  constructor(text) { super(); this.text = text }
  eq(other) { return this.text == other.text }
}
// It stays with its break when text is put before it, and goes when the break is replaced, also by text with breaks.
Ending.prototype.startSide = Ending.prototype.endSide = 1
Ending.prototype.mapMode = MapMode.TrackAfter
const ENDINGS = { "\n": new Ending("\n"), "\r\n": new Ending("\r\n"), "\r": new Ending("\r") }

/** How new line breaks are written: like most of the file. */
const usual = Facet.define({ combine: values => values[0] ?? "\n" })

const restoreEnding = StateEffect.define({
  map({ from, text }, changes) {
    const start = changes.mapPos(from, 1, MapMode.TrackAfter)
    return start == null ? undefined : { from: start, text }
  }
})

const oddEndings = StateField.define({
  create: () => RangeSet.empty,
  update(odd, tr) {
    if (tr.docChanged) odd = odd.map(tr.changes)
    const add = tr.effects.filter(e => e.is(restoreEnding))
      .map(e => ENDINGS[e.value.text].range(e.value.from))
    return add.length ? odd.update({ add, sort: true }) : odd
  }
})

/** The history keeps the endings a change removes. */
export const endingsExtension = invertedEffects.of(tr => {
  const removed = []
  const odd = tr.startState.field(oddEndings)
  if (odd.size) tr.changes.iterChangedRanges((from, to) => odd.between(from, to, (start, _, ending) => {
    if (start < to) removed.push(restoreEnding.of({ from: start, text: ending.text }))
  }))
  return removed
})

/** The document for the file's text, and the state fields that go with it. */
export function openDoc(raw) {
  const breaks = raw.match(BREAK) ?? []
  const counts = { "\n": 0, "\r\n": 0, "\r": 0 }
  for (const text of breaks) counts[text]++
  const most = Object.keys(counts).reduce((a, b) => counts[b] > counts[a] ? b : a)
  const lines = raw.split(/\r\n?|\n/)
  const odd = []
  let pos = 0
  breaks.forEach((text, i) => {
    pos += lines[i].length
    if (text != most) odd.push(ENDINGS[text].range(pos))
    pos++
  })
  return { doc: Text.of(lines), fields: [usual.of(most), oddEndings.init(() => RangeSet.of(odd))] }
}

/** The file's text between two places of the document. */
export function realText(state, from = 0, to = state.doc.length) {
  const most = state.facet(usual)
  let text = "", pos = from
  state.field(oddEndings).between(from, to, (start, _, ending) => {
    if (start == to) return
    text += state.doc.sliceString(pos, start, most) + ending.text
    pos = start + 1
  })
  return text + state.doc.sliceString(pos, to, most)
}

/** Where a place of the document lies in the file's text. */
export function realOffset(state, pos) {
  const extra = state.facet(usual).length - 1
  let offset = pos + (state.doc.lineAt(pos).number - 1) * extra
  state.field(oddEndings).between(0, pos, (start, _, ending) => {
    if (start < pos) offset += ending.text.length - 1 - extra
  })
  return offset
}

/** The reverse; a place inside a line break is the end of its line. */
export function docOffset(state, offset) {
  let low = 0, high = state.doc.length
  while (low < high) {
    const middle = (low + high + 1) >> 1
    if (realOffset(state, middle) <= offset) low = middle
    else high = middle - 1
  }
  return low
}

/** What a transaction did to the file's text, last place first: each [from, to, text] can be applied as it stands. */
export function changesOf(tr) {
  const changes = []
  tr.changes.iterChanges((fromA, toA, fromB, toB) => changes.push([
    realOffset(tr.startState, fromA), realOffset(tr.startState, toA), realText(tr.state, fromB, toB)
  ]))
  return changes.reverse()
}

export const applyChanges = (text, changes) =>
  changes.reduce((result, [from, to, insert]) => result.slice(0, from) + insert + result.slice(to), text)
