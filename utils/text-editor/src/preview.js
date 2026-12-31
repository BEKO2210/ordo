// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// Markdown as it reads, JSON and XML with their indents, tables as tables (formatted.js). A file may come from anyone, so what it asks for is not trusted. The HTML made of it is parsed in a document
// without a window, where nothing runs and nothing loads. From there only the elements and attributes named below are made anew, one
// by one and never again as HTML, in a frame in which no script runs. Pictures are asked of the app, which only gives those beside
// the file; a link is only told to the app when it is tapped.
import { highlightCode } from "@lezer/highlight"
import { Marked } from "marked"
import { prettyJson, prettyXml, rowsOf } from "./formatted.js"
import { byWord, codeStyle, formatOf, languageOf } from "./languages.js"

const marked = new Marked({ gfm: true, async: false })
marked.use({ renderer: { checkbox: ({ checked }) => `<input type="checkbox" data-task${checked ? " checked" : ""}> ` } })
const ELEMENTS = new Set(("a abbr b blockquote br code dd del details div dl dt em h1 h2 h3 h4 h5 h6 hr i img input ins kbd li mark ol p pre q s " +
  "samp small span strong sub summary sup table tbody td tfoot th thead tr u ul").split(" "))
const ATTRIBUTES = new Set("align alt checked colspan data-task height open rowspan start title width".split(" "))
// Of any other element the text stays, but what is in these was never meant to be read.
const BLOCKS = new Set("dd dt h1 h2 h3 h4 h5 h6 li p summary td th".split(" "))
const GONE = new Set("iframe math noscript object script style svg template title".split(" "))

// Above this the colours and the rows would keep a phone busy for seconds.
const MAX_COLORED = 200000
const MAX_ROWS = 2000

const STYLE = `
html { background: var(--paper); color: var(--text); font: var(--size)/var(--leading, 1.6) sans-serif; -webkit-text-size-adjust: none }
body { box-sizing: border-box; margin: 0; padding: var(--top) var(--right) calc(var(--top) * 2) var(--left);
  overflow-wrap: anywhere }
::selection { color: var(--text); background-color: var(--mark) }
body > :first-child { margin-top: 0 }
h1, h2, h3, h4, h5, h6 { line-height: 1.25; margin: 1.4em 0 .5em }
h1 { font-size: 1.7em } h2 { font-size: 1.4em } h3 { font-size: 1.2em } h4, h5, h6 { font-size: 1em }
p, ul, ol, pre, blockquote, table, dl, details { margin: 0 0 1em }
li > ul, li > ol { margin: 0 }
ul, ol { padding-inline-start: 1.6em }
a[href], a[data-unseen] { color: var(--name); text-decoration: underline }
code, pre, kbd, samp { font-family: monospace; font-size: .92em }
code, kbd { background: var(--shade); border-radius: 5px; padding: .1em .3em; -webkit-box-decoration-break: clone }
pre { background: var(--shade); border-radius: 13px; overflow-x: auto; padding: 13px; direction: ltr; tab-size: 4; text-align: left }
pre code { background: none; padding: 0; overflow-wrap: normal }
blockquote { border-inline-start: 3px solid var(--accent); margin-inline: 0; padding-inline-start: 13px }
blockquote > :last-child { margin-bottom: 0 }
.table { margin: 0 0 1em; overflow-x: auto }
table { border-collapse: collapse; line-height: 1.4; margin: 0 }
td, th { border: 1px solid var(--line); font-size: .93em; hyphens: auto; min-width: 2em; padding: 5px 6px; vertical-align: top }
th { background: var(--shade); text-align: start }
/* A file that is code or a table all through: a line stays a line, and the whole page is moved instead. */
.source { background: none; border-radius: 0; line-height: var(--leading, 1.5); margin: 0; overflow: visible; padding: 0 var(--right) 0 0; width: max-content }
hr { border: 0; border-top: 1px solid var(--line); margin: 2em 0 }
img { height: auto; max-width: 100% }
mark { background: var(--mark); color: inherit }
.missing { color: var(--muted); font-style: italic }
li.task { list-style: none; margin-inline-start: -1.6em; min-height: 48px; box-sizing: border-box; padding: 8px 0 }
li.task > p { margin: 0 }
li.task > input, li.task > p > input { accent-color: var(--accent); height: 21px; margin: 0 8px 0 0; vertical-align: -4px; width: 21px }
summary { min-height: 48px }
`

/** The name the app is asked for a picture by, or null for one that is not beside the file or below. */
export function pictureName(src) {
  if (!src || /^([a-z][a-z0-9+.-]*:|[\\/#?])/i.test(src)) return null
  let name
  try { name = decodeURIComponent(src.replace(/[?#].*/, "")) } catch (e) { return null }
  const parts = name.replace(/^(\.\/)+/, "").split("/")
  return parts.every(part => part && part != "." && part != ".." && !/[\\\0]/.test(part)) ? parts.join("/") : null
}

/** As headings are linked to on the web: "## Zum Start!" is "#zum-start". */
export const anchorOf = text => text.trim().toLowerCase().replace(/[^\p{L}\p{N}\p{M}_ -]/gu, "").replace(/ /g, "-")

// Same as in TextEditorLinks.kt.
const UNSEEN = /[\p{C}\p{Z}\\]/u

/** Puts [code] into [parent], with the colours of its [language] if it has one. */
function putCode(parent, code, language) {
  const { ownerDocument } = parent
  if (!language || code.length > MAX_COLORED) return parent.append(code)
  highlightCode(code, language.parser.parse(code), codeStyle, (text, classes) => {
    if (!classes) return parent.append(text)
    const span = ownerDocument.createElement("span")
    span.className = classes
    span.textContent = text
    parent.append(span)
  }, () => parent.append("\n"))
}

/**
 * Up to four columns share the width of the page, and what is in them wraps between words where it can. More columns, or a page that is
 * moved sideways anyway, get the room that their words need.
 */
function fitColumns(table) {
  const rows = [...table.querySelectorAll("tr")], heads = [...(rows[0]?.children ?? [])]
  // Bound the rectangular scan even for a very wide first row followed by short rows.
  if (heads.length * rows.length > 50000) return
  heads.forEach((head, i) => {
    let longest = 2
    for (const { children } of rows) for (const word of (children[i]?.textContent ?? "").split(/\s+/)) longest = Math.max(longest, word.length)
    const most = heads.length > 4 ? "9em" : `((100vw - var(--left) - var(--right)) / ${heads.length} - 14px)`
    head.style.minWidth = `min(${Math.ceil(longest * 6.5 + 3) / 10}em, ${most})`
  })
}

/** Makes anew in [parent] what may be there of [nodes]. */
function copyInto(parent, nodes) {
  const { ownerDocument } = parent
  for (const node of nodes) {
    if (node.nodeType == Node.TEXT_NODE) parent.append(ownerDocument.createTextNode(node.data))
    const name = node.localName
    if (node.nodeType != Node.ELEMENT_NODE || GONE.has(name)) continue
    if (!ELEMENTS.has(name)) {
      copyInto(parent, node.childNodes)
      continue
    }
    const element = ownerDocument.createElement(name)
    for (const { name, value } of Array.from(node.attributes)) if (ATTRIBUTES.has(name)) element.setAttribute(name, value)
    const address = node.getAttribute(name == "img" ? "src" : "href") ?? ""
    if (name == "a" && /^(https?:|mailto:|#)/i.test(address)) {
      // Signs that are not seen, or turn the text around, make an address read like another one. It is only said that it is one.
      if (UNSEEN.test(address)) element.dataset.unseen = ""
      else element.setAttribute("href", address)
    }
    if (name == "img") element.dataset.name = address
    if (name == "input") {
      if (!node.hasAttribute("data-task")) continue
      element.type = "checkbox"
    }
    // Each runs the way its own letters do.
    if (BLOCKS.has(name)) element.dir = "auto"
    const language = name == "code" && parent.localName == "pre" && /(?:^|\s)language-(\S+)/.exec(node.className)
    if (language) putCode(element, node.textContent, byWord(language[1]))
    else copyInto(element, node.childNodes)
    if (name != "table") parent.append(element)
    else {
      fitColumns(element)
      // What does not fit is moved in a frame of its own, and the page around it stays.
      const box = ownerDocument.createElement("div")
      box.className = "table"
      box.append(element)
      parent.append(box)
    }
  }
}

function missing(img) {
  const note = img.ownerDocument.createElement("span")
  note.className = "missing"
  note.textContent = img.alt || img.dataset.name || ""
  img.replaceWith(note)
}

/** [toggle] gets the number of a task and what it was, [follow] the address of a link that was tapped. */
export function createPreview({ parent, nonce, toggle, follow }) {
  const frame = document.createElement("iframe")
  // Same origin, or this page could not put anything into it; without allow-scripts nothing in it ever runs.
  frame.setAttribute("sandbox", "allow-same-origin")
  frame.style.cssText = "border: 0; display: none; height: 100vh; width: 100%"
  parent.append(frame)
  const inside = frame.contentDocument
  const style = inside.createElement("style")
  style.setAttribute("nonce", nonce)
  style.textContent = STYLE + codeStyle.module.getRules()
  inside.head.append(style)
  let canToggle = false, working = 0, asked = ""

  inside.addEventListener("click", event => {
    const target = event.target, link = target.closest("a"), item = target.closest("li")
    if (link || target.matches("input")) event.preventDefault()
    if (link) {
      const address = link.getAttribute("href")
      // The app has the words for it.
      if (link.dataset.unseen != null) return follow("")
      if (!address) return
      if (address[0] != "#") return follow(address)
      let name = address.slice(1)
      try { name = decodeURIComponent(name) } catch (e) { /* as it stands */ }
      for (const heading of inside.querySelectorAll("h1, h2, h3, h4, h5, h6")) if (anchorOf(heading.textContent) == name.toLowerCase()) {
        return heading.scrollIntoView()
      }
    } else if (item && item.className == "task" && canToggle && !target.closest("summary")) {
      const boxes = [...inside.querySelectorAll("input")], box = item.querySelector("input")
      toggle(boxes.indexOf(box), box.hasAttribute("checked"), boxes.length)
    }
  })
  inside.addEventListener("error", event => { if (event.target.tagName == "IMG") missing(event.target) }, true)

  function putRows(page, text, { label, words }) {
    const parsed = rowsOf(text, label, MAX_ROWS)
    if (!parsed) {
      const source = inside.createElement("pre")
      source.className = "source"
      source.textContent = text
      page.append(source)
      return
    }
    const table = inside.createElement("table"), { rows, isAll } = parsed
    rows.forEach((cells, i) => {
      const row = inside.createElement("tr")
      table.append(row)
      for (const cell of cells) {
        const element = inside.createElement(i ? "td" : "th")
        element.dir = "auto"
        element.textContent = cell
        row.append(element)
      }
    })
    fitColumns(table)
    page.append(table)
    if (isAll) return
    const note = inside.createElement("p")
    note.className = "missing"
    note.textContent = words.more
    page.append(note)
  }

  function put(page, { readOnly, label }) {
    canToggle = !readOnly
    for (const input of page.querySelectorAll("input")) {
      const item = input.closest("li")
      if (!item) continue
      item.className = "task"
      input.disabled = readOnly
      input.setAttribute("aria-label", item.textContent.trim().split("\n")[0])
    }
    // A picture already there stays, or each letter typed beside the preview would load all of them again.
    const loaded = new Map([...inside.images].map(img => [img.dataset.name + img.alt, img])), pictures = []
    for (const img of page.querySelectorAll("img")) {
      const name = pictureName(img.dataset.name), key = img.dataset.name + img.alt
      if (!name) missing(img)
      else if (loaded.has(key)) {
        img.replaceWith(loaded.get(key))
        loaded.delete(key)
      } else pictures.push(() => { img.src = location.origin + "/picture/" + encodeURIComponent(name) + asked })
    }
    inside.documentElement.dir = document.documentElement.dir
    // Where a long word may be parted in a narrow column.
    inside.documentElement.lang = navigator.language
    frame.title = label
    inside.body.replaceChildren(page)
    for (const load of pictures) load()
  }

  return {
    frame,
    dress(properties) {
      for (const [name, value] of properties) inside.documentElement.style.setProperty(name, value)
    },
    /** Shows [text], at once or, if it is long, in slices, so that the app gets its answers in between; [then] runs when it is there. */
    show(text, looks, then) {
      clearTimeout(working)
      const page = inside.createDocumentFragment(), format = formatOf(looks.label)
      if (format != "markdown") {
        if (format == "table") putRows(page, text, looks)
        else {
          const source = inside.createElement("pre")
          source.className = "source"
          let pretty = null
          // Too deep is as good as written wrongly: it is shown as it stands there.
          try { pretty = format == "json" ? prettyJson(text) : prettyXml(text) } catch (e) { /* as it is */ }
          putCode(source, pretty ?? text, languageOf(looks.label))
          page.append(source)
        }
        put(page, looks)
        return then()
      }
      let nodes
      try {
        nodes = [...new DOMParser().parseFromString(marked.parse(text), "text/html").body.childNodes]
      } catch (e) {
        // A thousand quotes in each other are no text to read, but still one to see.
        nodes = [document.createTextNode(text)]
      }
      let next = 0
      const work = () => {
        const end = performance.now() + 50
        try {
          while (next < nodes.length && performance.now() < end) copyInto(page, [nodes[next++]])
          if (next < nodes.length) {
            working = setTimeout(work)
            return
          }
          put(page, looks)
        } catch (e) {
          inside.body.replaceChildren(text)
        }
        then()
      }
      work()
    },
    /** The pictures go at once, and each one is asked of the app again when it is shown next: the browser would remember the address. */
    forgetPictures() {
      asked = "?" + (Number(asked.slice(1)) + 1)
      for (const img of [...inside.images]) img.remove()
    },
    /** How far down it is scrolled, from 0 to 1. */
    get place() {
      const root = inside.documentElement
      return root.scrollHeight > root.clientHeight ? root.scrollTop / root.scrollHeight : 0
    },
    set place(part) { inside.documentElement.scrollTop = part * inside.documentElement.scrollHeight }
  }
}
