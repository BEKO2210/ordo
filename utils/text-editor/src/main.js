// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// The writing surface of Ordo's text editor: CodeMirror in a page without network. The app (TextEditorPage.kt) holds the
// text and saves it; this page shows it and reports every change at once. Messages are JSON over one message port:
//   app:  open {generation, text, selection, nonce, look: {view, ...}}, look {look}, read {id}, replace {id, expected, text}, find {query, jump}, do {name, argument},
//         pictures {}
//   page: opened {text}, change {changes, length, selection, undo, redo}, text {text}, read {id, text}, found {...}, key {key}, link {address}
// Offsets and texts are the file's own, with its line endings. Every message of the page carries the generation it was
// opened with: what was typed into a text that has been replaced since does not count.
import { Compartment, EditorState } from "@codemirror/state"
import { Decoration, EditorView, highlightSpecialChars, keymap, lineNumbers, ViewPlugin } from "@codemirror/view"
import { defaultKeymap, history, historyKeymap, indentLess, indentMore, indentWithTab, redo, redoDepth, undo, undoDepth }
  from "@codemirror/commands"
import { bracketMatching, ensureSyntaxTree, indentUnit } from "@codemirror/language"
import { closeBrackets, closeBracketsKeymap, insertBracket } from "@codemirror/autocomplete"
import { closeSearchPanel, findNext, findPrevious, getSearchQuery, openSearchPanel, replaceAll, replaceNext, search,
  searchPanelOpen, SearchQuery, setSearchQuery } from "@codemirror/search"
import { changesOf, docOffset, endingsExtension, fileText, openDoc, realOffset } from "./endings.js"
import * as formats from "./formats.js"
import { codeColors, isMarkdown, languageOf } from "./languages.js"

// Above this many places at once (replace all) the whole text is cheaper than its changes.
const MAX_CHANGES = 100
const MAX_COUNTED = 1000

// CodeMirror handles Enter, Backspace and some typing on Android one frame late, and a page out of sight has no frames. So
// what waits for a frame can also be run at once: before the page says what it shows (answer).
const frame = window.requestAnimationFrame.bind(window)
const waiting = new Map()
let lastFrame = 0
window.requestAnimationFrame = run => {
  const id = ++lastFrame
  waiting.set(id, run)
  frame(time => runFrame(id, time))
  return id
}
window.cancelAnimationFrame = id => { waiting.delete(id) }
function runFrame(id, time) {
  const run = waiting.get(id)
  if (waiting.delete(id)) run(time)
}
function flushTyping() {
  // What runs may ask for another frame.
  for (let round = 0; round < 3 && waiting.size; round++) for (const id of [...waiting.keys()]) runFrame(id, performance.now())
}

let port = null
let view = null
let generation = 0
const look = new Compartment()

const send = message => port.postMessage(JSON.stringify({ generation, ...message }))
const selectionOf = state => {
  const { anchor, head } = state.selection.main
  return [realOffset(state, anchor), realOffset(state, head)]
}
const historyOf = state => ({ undo: undoDepth(state) > 0, redo: redoDepth(state) > 0 })

function report(update) {
  if (update.docChanged) {
    const changes = update.transactions.flatMap(changesOf)
    if (changes.length > MAX_CHANGES) send({ type: "text", text: fileText(update.state) })
    else send({ type: "change", changes, length: realOffset(update.state, update.state.doc.length) })
  }
  if (update.docChanged || update.selectionSet) {
    send({ type: "state", selection: selectionOf(update.state), ...historyOf(update.state) })
    if (searchPanelOpen(update.state)) countSoon()
  }
  if (update.docChanged && shown != "write") {
    clearTimeout(rendering)
    // A long text takes long: writing goes first.
    rendering = setTimeout(() => render(), Math.max(300, 3 * renderMillis))
  }
}

/** Each line of a text runs the way its own letters do. */
const lineDirections = ViewPlugin.fromClass(class {
  constructor(view) { this.decorations = this.lines(view) }
  update(update) { if (update.docChanged || update.viewportChanged) this.decorations = this.lines(update.view) }
  lines(view) {
    const lines = []
    for (const { from, to } of view.visibleRanges) for (let pos = from; pos <= to;) {
      const line = view.state.doc.lineAt(pos)
      if (!lines.length || lines[lines.length - 1].from < line.from) lines.push(lineDirections.auto.range(line.from))
      pos = line.to + 1
    }
    return Decoration.set(lines)
  }
}, { decorations: plugin => plugin.decorations })
lineDirections.auto = Decoration.line({ attributes: { dir: "auto" } })

/** A tab where the file has tabs, else as many spaces as its least indented line. */
function indentOf(doc) {
  let spaces = 0
  for (const line of doc.iterLines(1, Math.min(doc.lines, 1000) + 1)) {
    if (line[0] == "\t") return "\t"
    const count = line.search(/[^ ]/)
    if (count > 1 && (!spaces || count < spaces)) spaces = count
  }
  return " ".repeat(spaces && spaces <= 8 ? spaces : 4)
}

const key = name => ({ key: { save: "Mod-s", find: "Mod-f", line: "Mod-g" }[name], preventDefault: true,
  run: () => { send({ type: "key", key: name }); return true } })

const theme = EditorView.theme({
  "&": { color: "var(--text)", fontSize: "var(--size)" },
  "&.cm-focused": { outline: "none" },
  ".cm-scroller": { fontFamily: "var(--font)", lineHeight: "1.5", overflow: "auto" },
  // At least the whole page: a tap below a short text starts to write.
  ".cm-content": { boxSizing: "border-box", minHeight: "100vh", caretColor: "var(--accent)",
    padding: "var(--top) 0 calc(var(--top) * 2)" },
  ".cm-line": { padding: "0 var(--right) 0 var(--left)" },
  // Opaque: without wrapping the text passes under it.
  ".cm-gutters": { backgroundColor: "var(--paper)", color: "var(--muted)", border: "none" },
  ".cm-lineNumbers .cm-gutterElement": { padding: "0 0 0 8px", minWidth: "28px", boxSizing: "border-box" },
  // The numbers may lie where the back gesture starts, the text may not.
  ".cm-gutters .cm-lineNumbers": { minWidth: "var(--gutter)" },
  "&.cm-focused .cm-matchingBracket": { backgroundColor: "var(--mark)", color: "inherit" },
  "&.cm-focused .cm-nonmatchingBracket": { backgroundColor: "transparent", color: "var(--error)" },
  ".cm-searchMatch": { backgroundColor: "var(--mark)" },
  ".cm-searchMatch-selected": { backgroundColor: "var(--accent)", color: "var(--paper)" },
  ".cm-specialChar": { color: "var(--error)" },
  // The app shows the search itself, and says the number of matches in the user's language.
  ".cm-panels, .cm-announced": { display: "none" }
})

/** Notes are written for people. Settings, which Android takes for plain text as well, are not; Markdown is, which not every Android knows. */
const isProse = ({ label, prose }) => {
  const language = languageOf(label)
  return language ? isMarkdown(language) : prose
}

function lookOf(looks) {
  const { label, readOnly, numbers, wrap } = looks, prose = isProse(looks)
  return [
    languageOf(label) ?? [],
    // Enter goes on with a list, Backspace takes its sign away.
    isMarkdown(languageOf(label)) ? keymap.of(require("@codemirror/lang-markdown").markdownKeymap) : [],
    EditorState.readOnly.of(readOnly),
    EditorView.editable.of(!readOnly),
    // The id lets the device tests find the field like the app's own one.
    EditorView.contentAttributes.of({ id: "textEdit", "aria-label": label, autocorrect: prose ? "on" : "off" }),
    numbers ? lineNumbers() : [],
    wrap ? EditorView.lineWrapping : [],
    prose ? [lineDirections, EditorView.perLineTextDirection.of(true)] : [closeBrackets(), bracketMatching()]
  ]
}

function dress(looks) {
  const { colors, dark, size, top, edge, left, right, numbers, rtl } = looks, prose = isProse(looks)
  const root = document.documentElement
  root.dir = rtl && prose ? "rtl" : "ltr"
  root.style.setProperty("--font", prose ? "sans-serif" : "monospace")
  root.style.setProperty("color-scheme", dark ? "dark" : "light")
  root.style.setProperty("--size", size + "px")
  root.style.setProperty("--top", top + "px")
  // The numbers fill the edge on their side.
  const besideNumbers = rtl && prose ? "right" : "left"
  root.style.setProperty("--gutter", (besideNumbers == "left" ? left : right) + "px")
  root.style.setProperty("--left", edge + (numbers && besideNumbers == "left" ? 0 : left) + "px")
  root.style.setProperty("--right", edge + (numbers && besideNumbers == "right" ? 0 : right) + "px")
  for (const name in colors) root.style.setProperty("--" + name, colors[name])
}

// Markdown as it reads, made on its first use. [shown] is what is on the screen: "write", "read" or "both".
let looks = null, nonce = "", preview = null, shown = "write", rendering = 0, renderMillis = 0
// The document whose preview is on the screen: what is tapped there was read in it.
let rendered = null
const pane = document.createElement("div")
// How far down one was, from 0 to 1, and where the preview came to stand for that.
let place = 0, placeRead = 0

function render(then = () => {}) {
  clearTimeout(rendering)
  const start = performance.now(), { doc } = view.state
  preview.show(doc.toString(), looks, () => {
    rendered = doc
    renderMillis = performance.now() - start
    then()
  })
}

/** Shows the text, its preview or both. Behind the preview the text stays as it is, with its cursor and what can be undone. */
function arrange() {
  const before = shown, root = document.documentElement
  shown = isMarkdown(languageOf(looks.label)) && looks.view || "write"
  if (shown != "write") {
    preview = preview ?? require("./preview.js").createPreview({ parent: document.body, nonce, toggle: toggleTask,
      follow: address => send({ type: "link", address }) })
    const { edge, left, right } = looks, isBeside = side => shown == "both" && side == (root.dir == "rtl" ? "right" : "left")
    preview.dress([...Array.from(root.style).map(name => [name, root.style.getPropertyValue(name)]),
      // No numbers fill the edge here, but the text can lie beside it.
      ["--left", edge + (isBeside("left") ? 0 : left) + "px"], ["--right", edge + (isBeside("right") ? 0 : right) + "px"]])
  }
  if (before != "read") place = view.posAtCoords({ x: innerWidth / 2, y: 1 }, false) / Math.max(1, view.state.doc.length)
  else if (preview.place != placeRead) place = preview.place
  document.body.style.display = shown == "both" ? "flex" : "block"
  Object.assign(pane.style, { display: shown == "read" ? "none" : "block", flex: "1 1 0", minWidth: "0", height: shown == "both" ? "100vh" : "" })
  view.dom.style.height = shown == "both" ? "100%" : ""
  if (preview) Object.assign(preview.frame.style, { display: shown == "write" ? "none" : "block", flex: "1 1 0", minWidth: "0", order: "1" })
  if (shown != "write") {
    render(() => {
      if (before != shown) preview.place = place
      placeRead = preview.place
    })
  }
  if (before == "read" && shown != "read") {
    view.dispatch({ effects: EditorView.scrollIntoView(Math.floor(place * view.state.doc.length), { y: "start" }) })
    view.focus()
  }
}

/** Ticks a task, the [index]th of [count] in the preview. Nothing is written unless it is the preview of this very text, with the same tasks. */
function toggleTask(index, checked, count) {
  if (rendered != view.state.doc) return
  const { state } = view, tree = ensureSyntaxTree(state, state.doc.length, 1000), tasks = []
  if (state.readOnly || !tree) return
  tree.iterate({ enter: node => { if (node.name == "TaskMarker") tasks.push(node.from + 1) } })
  const from = tasks[index]
  if (tasks.length != count || (state.sliceDoc(from, from + 1) != " ") != checked) return
  view.dispatch({ changes: { from, to: from + 1, insert: checked ? " " : "x" }, userEvent: "input" })
  render()
}

function open(message) {
  const { text, selection } = message
  looks = message.look
  nonce = message.nonce
  dress(looks)
  const { doc, fields } = openDoc(text)
  let state = EditorState.create({
    doc,
    extensions: [
      fields, endingsExtension, history(), highlightSpecialChars(), theme, codeColors, look.of(lookOf(looks)),
      indentUnit.of(indentOf(doc)), search({ createPanel: () => ({ dom: document.createElement("div") }) }),
      keymap.of(["save", "find", "line"].map(key)),
      keymap.of([...closeBracketsKeymap, ...defaultKeymap, ...historyKeymap, indentWithTab]),
      // CodeMirror would read a file that is dropped here.
      EditorView.domEventHandlers({ drop: event => !!event.dataTransfer && event.dataTransfer.files.length > 0 }),
      EditorView.cspNonce.of(nonce), EditorView.updateListener.of(report)
    ]
  })
  state = state.update({ selection: { anchor: docOffset(state, selection[0]), head: docOffset(state, selection[1]) } }).state
  // A new one each time: with setState the buffer of Android's keyboard would still hold the text before.
  if (view) view.destroy()
  view = new EditorView({ state, parent: pane })
  shown = "write"
  arrange()
  view.dispatch({ effects: EditorView.scrollIntoView(view.state.selection.main.head, { y: "center" }) })
  view.focus()
  send({ type: "opened", text: fileText(view.state) })
}

function find({ query, jump }) {
  if (!query) {
    closeSearchPanel(view)
    return
  }
  if (!searchPanelOpen(view.state)) openSearchPanel(view)
  view.dispatch({ effects: setSearchQuery.of(new SearchQuery({ ...query, literal: !query.regexp })) })
  // From where the selection starts, so that the match grows with the word typed instead of running ahead.
  if (jump && getSearchQuery(view.state).valid) {
    view.dispatch({ selection: { anchor: view.state.selection.main.from } })
    findNext(view)
  }
  countSoon()
}

let counting = 0
function countSoon() {
  clearTimeout(counting)
  counting = setTimeout(() => {
    if (!searchPanelOpen(view.state)) return
    const query = getSearchQuery(view.state)
    const { from, to } = view.state.selection.main
    let count = 0, index = 0
    if (query.valid) {
      const matches = query.getCursor(view.state)
      for (let match = matches.next(); !match.done && count <= MAX_COUNTED; match = matches.next()) {
        count++
        if (match.value.from == from && match.value.to == to) index = count
      }
    }
    send({ type: "found", valid: query.valid || !query.search, index, count: Math.min(count, MAX_COUNTED), more: count > MAX_COUNTED })
  }, 50)
}

const commands = {
  undo, redo, ...formats,
  next: findNext, previous: findPrevious, replace: replaceNext,
  replaceAll(view) {
    // CodeMirror would turn a selection inside a replaced match around (from > to).
    view.dispatch({ selection: { anchor: view.state.selection.main.from } })
    replaceAll(view)
  },
  indent: view => view.state.selection.main.empty
    ? view.dispatch(view.state.replaceSelection(view.state.facet(indentUnit))) : indentMore(view),
  outdent: indentLess,
  insert: (view, text) => view.dispatch(insertBracket(view.state, text) ??
    view.state.update(view.state.replaceSelection(text), { scrollIntoView: true, userEvent: "input.type" })),
  line(view, number) {
    const line = view.state.doc.line(Math.max(1, Math.min(number, view.state.doc.lines)))
    view.dispatch({ selection: { anchor: line.from }, effects: EditorView.scrollIntoView(line.from, { y: "center" }) })
    view.focus()
  },
  focus: view => view.focus()
}

/** All that is shown, with the last key in it. */
function answer(id) {
  flushTyping()
  send({ type: "read", id, text: fileText(view.state) })
}

/** The app has written [text] for [expected] ("?" for what the encoding lacks). Shown only if nothing else was typed since. */
function replace({ id, expected, text }) {
  flushTyping()
  const { doc } = view.state
  const lines = openDoc(text).doc
  if (fileText(view.state) == expected && lines.lines == doc.lines) {
    const changes = []
    for (let n = 1; n <= doc.lines; n++) {
      const line = doc.line(n), written = lines.line(n).text
      if (line.text != written) changes.push({ from: line.from, to: line.to, insert: written })
    }
    view.dispatch({ changes })
  }
  answer(id)
}

function receive(message) {
  if (message.type == "open") {
    generation = message.generation
    open(message)
  } else if (view) switch (message.type) {
    case "look":
      looks = message.look
      dress(looks)
      view.dispatch({ effects: look.reconfigure(lookOf(looks)) })
      arrange()
      break
    case "read": answer(message.id); break
    case "replace": replace(message); break
    case "find": find(message); break
    case "pictures":
      // One of them may have gone into the vault.
      if (preview) preview.forgetPictures()
      if (preview && shown != "write") render()
      break
    case "do": commands[message.name](view, message.argument)
  }
}

document.body.style.margin = "0"
document.body.append(pane)

// The keyboard came up: the line that is written stays in sight.
let height = innerHeight
addEventListener("resize", () => {
  if (innerHeight < height && view && view.hasFocus) {
    view.dispatch({ effects: EditorView.scrollIntoView(view.state.selection.main.head, { yMargin: 24 }) })
  }
  height = innerHeight
})

// The app is the first and only one to hand over a port.
addEventListener("message", event => {
  if (port || !event.ports[0]) return
  port = event.ports[0]
  port.onmessage = ({ data }) => receive(JSON.parse(data))
})
