// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
// Which language a file is written in, by its name, and how its parts are coloured. Only the grammars come from CodeMirror's
// language packages: no completions, no brackets or tags that are written by themselves.
import { HighlightStyle, StreamLanguage, syntaxHighlighting } from "@codemirror/language"
import { NodeType, Tree } from "@lezer/common"
import { tags } from "@lezer/highlight"

/** A line longer than this is no text a person wrote. The simple grammars take seconds for one, so it stays without colours. */
const MAX_LINE = 10000

const mode = parser => StreamLanguage.define({ ...parser, token(stream, state) {
  if (stream.string.length <= MAX_LINE) return parser.token(stream, state)
  stream.skipToEnd()
  return null
} })

/** What the Markdown grammar reads: a line that is too long is an empty one to it. */
const withoutLongLines = input => ({
  length: input.length, lineChunks: input.lineChunks,
  chunk(from) {
    const text = input.chunk(from)
    return text.length > MAX_LINE ? " ".repeat(text.length) : text
  },
  read: (from, to) => to - from > MAX_LINE ? " ".repeat(to - from) : input.read(from, to)
})

/**
 * Some grammars call themselves for every bracket, and a file made for that breaks them. That must not take the text away: it stays,
 * without colours.
 */
function guarded(language) {
  const { parser } = language, create = parser.createParse.bind(parser)
  parser.createParse = (input, fragments, ranges) => {
    const parse = create(input, fragments, ranges)
    return {
      advance() {
        try { return parse.advance() } catch (e) { return new Tree(NodeType.none, [], [], ranges[ranges.length - 1].to - ranges[0].from) }
      },
      stopAt(pos) { parse.stopAt(pos) },
      get parsedPos() { return parse.parsedPos },
      get stoppedAt() { return parse.stoppedAt }
    }
  }
  return language
}

// The endings of file names, then what else a block of code in Markdown calls the language. Each is required on its first use:
// setting up all of them takes longer than opening a file.
const KNOWN = [
  ["md markdown mkd mdown", () => {
    const { markdown, markdownLanguage } = require("@codemirror/lang-markdown")
    const { language } = markdown({ base: markdownLanguage, codeLanguages: byWord, addKeymap: false, completeHTMLTags: false })
    const { parser } = language, create = parser.createParse.bind(parser)
    parser.createParse = (input, fragments, ranges) => create(withoutLongLines(input), fragments, ranges)
    return language
  }],
  ["js mjs cjs jsx es6 javascript", () => require("@codemirror/lang-javascript").jsxLanguage],
  ["ts mts cts typescript", () => require("@codemirror/lang-javascript").typescriptLanguage],
  ["tsx", () => require("@codemirror/lang-javascript").tsxLanguage],
  ["json jsonc json5 webmanifest geojson ipynb har", () => require("@codemirror/lang-json").jsonLanguage],
  ["html htm xhtml vue svelte", () => require("@codemirror/lang-html").htmlLanguage],
  ["xml svg xsd xsl xslt plist rss atom opml gpx kml xaml csproj pom", () => require("@codemirror/lang-xml").xmlLanguage],
  ["css scss less", () => require("@codemirror/lang-css").cssLanguage],
  ["py pyw pyi py3 pyx wsgi python", () => require("@codemirror/lang-python").pythonLanguage],
  ["java", () => require("@codemirror/lang-java").javaLanguage],
  ["c h cc cpp cxx hpp hh hxx ino c++", () => require("@codemirror/lang-cpp").cppLanguage],
  ["rs rust", () => require("@codemirror/lang-rust").rustLanguage],
  ["go golang", () => require("@codemirror/lang-go").goLanguage],
  ["php phtml", () => require("@codemirror/lang-php").php().language],
  ["sql", () => require("@codemirror/lang-sql").StandardSQL.language],
  ["yaml yml", () => require("@codemirror/lang-yaml").yamlLanguage],
  ["kt kts kotlin", () => mode(require("@codemirror/legacy-modes/mode/clike").kotlin)],
  ["cs csharp", () => mode(require("@codemirror/legacy-modes/mode/clike").csharp)],
  ["dart", () => mode(require("@codemirror/legacy-modes/mode/clike").dart)],
  ["gradle groovy", () => mode(require("@codemirror/legacy-modes/mode/groovy").groovy)],
  ["swift", () => mode(require("@codemirror/legacy-modes/mode/swift").swift)],
  ["rb rake gemspec ruby", () => mode(require("@codemirror/legacy-modes/mode/ruby").ruby)],
  ["lua", () => mode(require("@codemirror/legacy-modes/mode/lua").lua)],
  ["sh bash zsh ksh ash bashrc zshrc bash_profile profile shell", () => mode(require("@codemirror/legacy-modes/mode/shell").shell)],
  ["ps1 psm1 psd1 powershell", () => mode(require("@codemirror/legacy-modes/mode/powershell").powerShell)],
  ["toml", () => mode(require("@codemirror/legacy-modes/mode/toml").toml)],
  ["ini cfg conf properties prop env editorconfig gitconfig desktop service",
    () => mode(require("@codemirror/legacy-modes/mode/properties").properties)],
  ["diff patch", () => mode(require("@codemirror/legacy-modes/mode/diff").diff)]
]
const makers = new Map(KNOWN.flatMap(([words, make]) => {
  let made
  return words.split(" ").map(word => [word, () => made ?? (made = guarded(make()))])
}))
export const byWord = word => makers.get(word.toLowerCase())?.() ?? null

/** The language of the file [name], or null. A name that is all ending counts as well, like ".bashrc". */
export const languageOf = name => name.includes(".") ? byWord(name.slice(name.lastIndexOf(".") + 1)) : null

const FORMATS = {
  markdown: "md markdown mkd mdown", json: "json webmanifest geojson har ipynb",
  xml: "xml svg xsd xsl xslt plist rss atom opml gpx kml xaml csproj pom", table: "csv tsv"
}

/** How the file [name] can be shown beside its plain text, or undefined. Same as in TextEditorKind.kt. */
export const formatOf = name => {
  const ending = name.slice(name.lastIndexOf(".") + 1).toLowerCase()
  return name.includes(".") ? Object.keys(FORMATS).find(format => FORMATS[format].split(" ").includes(ending)) : undefined
}

export const isMarkdown = language => language != null && language == byWord("md")

/** The colours are the app's, which keeps them readable on its paper (CodeColors.kt). Only the last line that names a tag counts. */
export const codeStyle = HighlightStyle.define([
  { tag: [tags.keyword, tags.operatorKeyword, tags.modifier, tags.self, tags.null, tags.bool, tags.atom, tags.unit], color: "var(--keyword)" },
  { tag: [tags.string, tags.special(tags.string), tags.regexp, tags.character, tags.attributeValue, tags.inserted, tags.quote],
    color: "var(--string)" },
  { tag: [tags.number, tags.escape, tags.color, tags.constant(tags.name), tags.standard(tags.name)], color: "var(--number)" },
  { tag: tags.comment, color: "var(--comment)", fontStyle: "italic" },
  { tag: [tags.meta, tags.contentSeparator, tags.labelName], color: "var(--comment)" },
  { tag: [tags.typeName, tags.className, tags.namespace, tags.tagName], color: "var(--type)" },
  { tag: [tags.function(tags.variableName), tags.function(tags.propertyName), tags.definition(tags.variableName), tags.definition(tags.propertyName),
    tags.propertyName, tags.attributeName, tags.macroName, tags.url], color: "var(--name)" },
  { tag: [tags.deleted, tags.invalid], color: "var(--error)" },
  { tag: tags.heading, color: "var(--type)", fontWeight: "bold" },
  // Only Markdown says which one it is.
  { tag: tags.heading1, color: "var(--type)", fontWeight: "bold", fontSize: "1.5em" },
  { tag: tags.heading2, color: "var(--type)", fontWeight: "bold", fontSize: "1.3em" },
  { tag: tags.heading3, color: "var(--type)", fontWeight: "bold", fontSize: "1.15em" },
  { tag: tags.link, color: "var(--name)", textDecoration: "underline" },
  { tag: tags.monospace, color: "var(--name)", fontFamily: "monospace" },
  { tag: tags.strong, fontWeight: "bold" },
  { tag: tags.emphasis, fontStyle: "italic" },
  { tag: tags.strikethrough, textDecoration: "line-through" },
  // Last, as the signs of a heading or of a table's first row are both.
  { tag: tags.processingInstruction, color: "var(--comment)" }
])

export const codeColors = syntaxHighlighting(codeStyle)
