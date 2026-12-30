// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// Marks where the signs of a file cannot be right: a bracket without its other half, a tag that does not end, JSON that is none.
// It reads how a file is written and never whether the program works. A correct file must stay without a mark. The grammars are too
// simple for some correct lines, so in a language only a bracket too many or too few counts, and only in those where not one of hundreds
// of real files had it (test/checks.test.js). Of the others nothing is said.
import { ensureSyntaxTree } from "@codemirror/language"
import { linter, forEachDiagnostic, setDiagnosticsEffect } from "@codemirror/lint"
import { RangeSet, StateEffect, StateField } from "@codemirror/state"
import { EditorView, GutterMarker, gutterLineClass, showTooltip } from "@codemirror/view"
import { xmlParts } from "./formatted.js"

const MAX_LENGTH = 300000
const MAX_MARKS = 20
const PAUSE = 1000
const JSON_ENDINGS = "json webmanifest geojson har ipynb".split(" ")
const XML_ENDINGS = "xml xsd xsl xslt plist rss atom opml gpx kml svg xaml csproj pom".split(" ")
const TREE_ENDINGS = "java js mjs cjs css py pyi pyw go".split(" ")
const PAIRS = { ")": "(", "]": "[", "}": "{" }

/** A place needs a sign that can be underlined: the last one before it at the end of a line or of the file. */
function widened(state, from, to) {
  if (to > from && state.sliceDoc(from, to).trim()) return { from, to: Math.min(to, state.doc.lineAt(from).to) || to }
  const before = state.sliceDoc(Math.max(0, from - 2000), from).trimEnd().length + Math.max(0, from - 2000)
  return { from: Math.max(0, before - 1), to: Math.max(1, before) }
}

function jsonProblem(state, tree) {
  const text = state.doc.toString()
  if (!text.trim()) return []
  try {
    JSON.parse(text)
    return []
  } catch (error) {
    const [bracket] = bracketProblems(state, tree)
    if (bracket) return [bracket]
    const said = /at position (\d+)/.exec(error.message)
    let at = said ? Number(said[1]) : -1
    // Not every version says where.
    if (at < 0) tree.iterate({ enter: node => { if (at < 0 && node.type.isError) at = node.from } })
    return [{ from: at < 0 ? text.length : at, to: at < 0 ? text.length : at + 1, kind: "wrong" }]
  }
}

function xmlProblems(state) {
  const text = state.doc.toString(), open = [], problems = []
  const parts = xmlParts(text)
  if (parts.broken != null) return [{ from: parts.broken, to: parts.broken + 1, kind: "wrong" }]
  for (const { kind, from, to, name } of parts) {
    if (kind == "open") open.push({ from, to, name })
    if (kind != "close") continue
    // A matching end tag usually closes the top entry. Only unmatched ends scan the whole stack.
    let at = open.length - 1
    while (at >= 0 && open[at].name != name) at--
    if (at < 0) problems.push({ from, to, kind: "tagClose", name })
    else {
      for (let i = at + 1; i < open.length && problems.length < MAX_MARKS; i++) problems.push({ ...open[i], kind: "tagOpen" })
      open.length = at
    }
    if (problems.length >= MAX_MARKS) return problems
  }
  return [...problems, ...open.slice(0, MAX_MARKS - problems.length).map(tag => ({ ...tag, kind: "tagOpen" }))]
}

/** Brackets by the grammar, so none in a text or a comment. Only what is sure: one that is left over at the end. */
function bracketProblems(state, tree) {
  const open = [], problems = []
  tree.iterate({ enter: node => {
    if (node.type.isError || node.to - node.from != 1) return
    const sign = state.sliceDoc(node.from, node.to)
    if (node.name != sign || !"()[]{}".includes(sign)) return
    if (!PAIRS[sign]) open.push({ sign, from: node.from, to: node.to })
    else if (open.length && open[open.length - 1].sign == PAIRS[sign]) open.pop()
    else problems.push({ from: node.from, to: node.to, kind: "bracketClose" })
  } })
  return problems.length ? problems.slice(0, 1) : open.slice(-1).map(({ from, to }) => ({ from, to, kind: "bracketOpen" }))
}

function treeProblems(state, tree) {
  let isWrong = false, isMixed = false
  tree.iterate({ enter: node => {
    if (node.type.isError) isWrong = true
    if (node.name.startsWith("JSX")) isMixed = true
  } })
  return isWrong && !isMixed ? bracketProblems(state, tree) : []
}

/** What cannot be right in a file of this name: {from, to, kind, name}. */
export function problemsOf(state, label) {
  const ending = label.slice(label.lastIndexOf(".") + 1).toLowerCase(), { length } = state.doc
  const isXml = XML_ENDINGS.includes(ending), isJson = JSON_ENDINGS.includes(ending)
  if (length > MAX_LENGTH || !isXml && !isJson && !TREE_ENDINGS.includes(ending)) return []
  if (isXml) return xmlProblems(state).map(problem => ({ ...problem, ...widened(state, problem.from, problem.to) }))
  const tree = ensureSyntaxTree(state, length, 300)
  // The guard of languages.js gives an empty tree where a grammar broke.
  if (!tree || tree.length < length) return []
  return (isJson ? jsonProblem(state, tree) : treeProblems(state, tree)).map(problem => ({ ...problem, ...widened(state, problem.from, problem.to) }))
}

const problemLine = new class extends GutterMarker { elementClass = "cm-problem" }()
const problemLines = StateField.define({
  create: () => RangeSet.empty,
  update(lines, transaction) {
    lines = lines.map(transaction.changes)
    for (const effect of transaction.effects) if (effect.is(setDiagnosticsEffect)) {
      const starts = new Set(effect.value.map(({ from }) => transaction.state.doc.lineAt(from).from))
      lines = RangeSet.of([...starts].sort((a, b) => a - b).map(from => problemLine.range(from)))
    }
    return lines
  },
  provide: field => gutterLineClass.from(field)
})

const say = StateEffect.define()
const said = StateField.define({
  create: () => null,
  update(shown, transaction) {
    for (const effect of transaction.effects) if (effect.is(say)) return effect.value
    return transaction.docChanged ? null : shown
  },
  provide: field => showTooltip.from(field, shown => shown && {
    pos: shown.from, above: true,
    create() {
      const dom = document.createElement("div")
      dom.className = "cm-said"
      dom.setAttribute("role", "alert")
      dom.textContent = shown.message
      return { dom }
    }
  })
})

/** Tells what is wrong at [from] to [to], or takes the last words away. */
export function sayProblem(view, from, to = from) {
  let found = null
  forEachDiagnostic(view.state, (problem, start, end) => { if (!found && start <= to && end >= from) found = { from: start, message: problem.message } })
  if (found || view.state.field(said, false)) view.dispatch({ effects: say.of(found) })
  return !!found
}

/** [words] are the app's, by the kind of a problem; {name} stands for the name of a tag. */
export const checks = (label, words) => [
  problemLines, said,
  linter(view => problemsOf(view.state, label).map(({ from, to, kind, name }) =>
    ({ from, to, severity: "error", message: words[kind].replace("{name}", () => name) })), { delay: PAUSE, tooltipFilter: () => [] }),
  EditorView.domEventHandlers({ click(event, view) {
    const at = view.posAtCoords({ x: event.clientX, y: event.clientY })
    // A finger is wider than a letter.
    if (at != null) sayProblem(view, Math.max(0, at - 1), at + 1)
  } })
]
