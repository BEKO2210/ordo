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

/** A byte order mark at the start of the file, or "". It is no part of the document: nobody sees it, so nobody may delete it by accident. */
const mark = Facet.define({ combine: values => values[0] ?? "" })
export const markOf = state => state.facet(mark)

/** How new line breaks are written: like most of the file. */
const usual = Facet.define({ combine: values => values[0] ?? "\n" })

const restoreEnding = StateEffect.define({
  map({ from, text }, changes) {
    const start = changes.mapPos(from, 1, MapMode.TrackAfter)
    return start == null ? undefined : { from: start, text }
  }
})

const oddEndings = StateField.define({
  create: () => ({ odd: RangeSet.empty, written: RangeSet.empty }),
  update(value, tr) {
    let { odd } = value
    if (tr.docChanged) odd = odd.map(tr.changes)
    const add = tr.effects.filter(e => e.is(restoreEnding))
      .map(e => ENDINGS[e.value.text].range(e.value.from))
    if (add.length) odd = odd.update({ add, sort: true })
    return tr.docChanged || add.length ? { odd, written: writtenEndings(tr.newDoc, odd, tr.startState.facet(usual)) } : value
  }
})

/**
 * How the odd breaks are written. A \r with a \n right after it, the empty line's own break, would be read as one break again:
 * it is written \r\n as long as they touch. One of the two is always odd.
 */
function writtenEndings(doc, odd, most) {
  if (!odd.size) return odd
  const written = []
  const touches = pos => pos >= 0 && pos < doc.length && doc.sliceString(pos, pos + 1) == "\n"
  let last = -1, lastText = ""
  const add = (pos, text) => {
    // The break right before this one: odd too and added last, or a usual one.
    if (text == "\n" && touches(pos - 1)) {
      const before = last == pos - 1 ? lastText : most
      if (before == "\r") {
        if (last == pos - 1) written.pop()
        written.push(ENDINGS["\r\n"].range(pos - 1))
      }
    }
    written.push(ENDINGS[text].range(pos))
    last = pos
    lastText = text
  }
  for (const cursor = odd.iter(); cursor.value; cursor.next()) {
    if (last >= 0 && last < cursor.from - 1) closeLast()
    add(cursor.from, cursor.value.text)
  }
  if (last >= 0) closeLast()
  return RangeSet.of(written)

  // An odd \r before a usual \n.
  function closeLast() {
    if (lastText == "\r" && most == "\n" && touches(last + 1)) {
      written.pop()
      written.push(ENDINGS["\r\n"].range(last))
    }
  }
}

/** The history keeps the endings a change removes. */
export const endingsExtension = invertedEffects.of(tr => {
  const removed = []
  const { odd } = tr.startState.field(oddEndings)
  if (odd.size) tr.changes.iterChangedRanges((from, to) => odd.between(from, to, (start, _, ending) => {
    if (start < to) removed.push(restoreEnding.of({ from: start, text: ending.text }))
  }))
  return removed
})

/** The document for the file's text, and the state fields that go with it. */
export function openDoc(file) {
  const raw = file.replace(/^\ufeff/, "")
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
  return { doc: Text.of(lines), fields: [mark.of(file.slice(0, file.length - raw.length)), usual.of(most), oddEndings.init(() => {
    // Read from a file, no two breaks touch in a way that needs care.
    const read = RangeSet.of(odd)
    return { odd: read, written: read }
  })] }
}

/** All of the file's text. */
export const fileText = state => markOf(state) + realText(state)

/** The file's text between two places of the document. */
function realText(state, from = 0, to = state.doc.length) {
  const most = state.facet(usual)
  let text = "", pos = from
  state.field(oddEndings).written.between(from, to, (start, _, ending) => {
    if (start == to) return
    text += state.doc.sliceString(pos, start, most) + ending.text
    pos = start + 1
  })
  return text + state.doc.sliceString(pos, to, most)
}

/** Where a place of the document lies in the file's text. */
export function realOffset(state, pos) {
  const extra = state.facet(usual).length - 1
  let offset = markOf(state).length + pos + (state.doc.lineAt(pos).number - 1) * extra
  state.field(oddEndings).written.between(0, pos, (start, _, ending) => {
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
  tr.changes.iterChanges((fromA, toA, fromB, toB) => {
    // The break before the place may be written differently now (writtenEndings).
    const before = fromA && tr.startState.field(oddEndings).odd.size + tr.state.field(oddEndings).odd.size &&
      tr.startState.doc.sliceString(fromA - 1, fromA) == "\n" ? 1 : 0
    changes.push([realOffset(tr.startState, fromA - before), realOffset(tr.startState, toA), realText(tr.state, fromB - before, toB)])
  })
  return changes.reverse()
}

export const applyChanges = (text, changes) =>
  changes.reduce((result, [from, to, insert]) => result.slice(0, from) + insert + result.slice(to), text)
