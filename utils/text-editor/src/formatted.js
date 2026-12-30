// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// JSON, XML and tables as they are easier to read. Only for the eyes: what comes out of here is shown and never saved. Every value stands
// there with the very signs it has in the file. Text that is not written correctly gives null and is shown as it is.

const STEP = "  "

export function prettyJson(text) {
  if (text[0] == "\ufeff") text = text.slice(1)
  try { JSON.parse(text) } catch (e) { return null }
  let out = "", depth = 0
  const line = () => "\n" + STEP.repeat(depth)
  const tokens = text.match(/"[^"\\]*(?:\\.[^"\\]*)*"|[{}[\],:]|[^\s{}[\],:"]+/g)
  tokens.forEach((token, i) => {
    if (token == "{" || token == "[") {
      depth++
      out += token
      if (!"}]".includes(tokens[i + 1])) out += line()
    } else if (token == "}" || token == "]") {
      depth--
      out += ("{[".includes(tokens[i - 1]) ? "" : line()) + token
    } else out += token == "," ? token + line() : token == ":" ? ": " : token
  })
  return out
}

/** The parts of an XML text: {kind: "text", "open", "close", "empty" or "other", from, to, name}. One that does not end is where they are [broken]. */
export function xmlParts(text) {
  const parts = []
  const behind = (sign, from) => {
    const at = text.indexOf(sign, from)
    return at < 0 ? -1 : at + sign.length
  }
  for (let from = 0, to; from < text.length; from = to) {
    let kind = "other", name
    if (text[from] != "<") {
      kind = "text"
      to = text.indexOf("<", from)
      if (to < 0) to = text.length
    } else if (text.startsWith("<!--", from)) to = behind("-->", from + 4)
    else if (text.startsWith("<![CDATA[", from)) {
      kind = "text"
      to = behind("]]>", from)
    } else if (text.startsWith("<?", from)) to = behind("?>", from)
    else {
      // A ">" may stand in the quotes of an attribute, and a list in brackets within <!DOCTYPE>.
      let quote = "", depth = 0
      for (to = from + 1; to < text.length; to++) {
        const sign = text[to]
        if (quote) quote = sign == quote ? "" : quote
        else if (sign == '"' || sign == "'") quote = sign
        else if (sign == "[") depth++
        else if (sign == "]") depth--
        else if (sign == ">" && depth <= 0) break
      }
      to = to < text.length ? to + 1 : -1
      name = /[^\s/>]*/.exec(text.slice(from + (text[from + 1] == "/" ? 2 : 1), Math.min(to, from + 300)))[0]
      if (text[from + 1] != "!") kind = text[from + 1] == "/" ? "close" : text[to - 2] == "/" ? "empty" : "open"
    }
    if (to < 0) {
      parts.broken = from
      break
    }
    parts.push({ kind, from, to, name })
  }
  return parts
}

export function prettyXml(text) {
  if (text[0] == "\ufeff") text = text.slice(1)
  const parts = xmlParts(text), open = []
  if (parts.broken != null) return null
  for (const part of parts) {
    const { kind, from, to } = part, parent = open[open.length - 1]
    part.isBlank = kind == "text" && !text.slice(from, to).trim()
    if (kind == "close" && open.pop()?.name != part.name) return null
    // Where words and tags are mixed every space may count.
    if (kind == "text" && !part.isBlank && parent) parent.isMixed = true
    if (kind != "open") continue
    if (/\sxml:space\s*=\s*["']preserve/.test(text.slice(from, to))) part.isMixed = true
    open.push(part)
  }
  if (open.length) return null
  let out = "", depth = 0, mixed = 0
  parts.forEach(({ kind, from, to, isBlank, isMixed }, i) => {
    const source = text.slice(from, to)
    if (mixed) {
      if (kind == "open") mixed++
      if (kind == "close") mixed--
      out += source
      if (!mixed) depth--
      return
    }
    if (isBlank) return
    if (kind == "close") depth--
    const isEmpty = kind == "close" && parts[i - 1].kind == "open"
    if (out && !isEmpty) out += "\n" + STEP.repeat(depth)
    // The attributes on lines of their own move along with their tag.
    out += kind == "open" || kind == "empty"
      ? source.replace(/"[^"]*"|'[^']*'|\s*\n\s*/g, piece => piece.trim() ? piece : "\n" + STEP.repeat(depth + 2)) : source.trim()
    if (kind == "open") depth++
    if (isMixed) mixed = 1
  })
  return out
}

/** The rows of a table, [max] at most; the sign between its cells is the one that the first row has most of. */
export function rowsOf(text, name, max) {
  if (text[0] == "\ufeff") text = text.slice(1)
  const said = /^sep=(.)\r?\n/i.exec(text)
  if (said) text = text.slice(said[0].length)
  const first = /^(?:"[^"]*"|[^"\r\n])*/.exec(text)[0].replace(/"[^"]*"/g, "")
  const sign = said ? said[1] : /\.tsv$/i.test(name) ? "\t"
    : [",", ";", "\t"].reduce((best, sign) => first.split(sign).length > first.split(best).length ? sign : best)
  const rows = []
  let row = [], at = 0
  while (at < text.length && rows.length < max) {
    let cell = ""
    if (text[at] == '"') {
      for (at++; at < text.length; at++) {
        if (text[at] != '"') {
          const end = text.indexOf('"', at)
          cell += text.slice(at, end < 0 ? text.length : end)
          at = (end < 0 ? text.length : end) - 1
        } else if (text[at + 1] == '"') cell += text[at++]
        else break
      }
      at++
    }
    let end = at
    while (end < text.length && text[end] != sign && text[end] != "\n" && text[end] != "\r") end++
    row.push(cell + text.slice(at, end))
    at = end + 1
    if (text[end] == sign && at < text.length) continue
    if (text[end] == sign) row.push("")
    if (text[end] == "\r" && text[at] == "\n") at++
    if (row.length > 1 || row[0]) rows.push(row)
    row = []
  }
  return { rows, isAll: at >= text.length }
}
