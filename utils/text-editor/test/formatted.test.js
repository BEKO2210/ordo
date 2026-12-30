// Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
import assert from "node:assert/strict"
import { readFileSync } from "node:fs"
import { join } from "node:path"
import test from "node:test"
import { prettyJson, prettyXml, rowsOf } from "../src/formatted.js"

test("JSON gets its lines, and every value stays as it is written", () => {
  assert.equal(prettyJson('{"a":1.50,"b":[],"c":[12345678901234567890,"x, \\"y\\": {"],"d":{}, "e":{"f":null}}'),
    '{\n  "a": 1.50,\n  "b": [],\n  "c": [\n    12345678901234567890,\n    "x, \\"y\\": {"\n  ],\n  "d": {},\n  "e": {\n    "f": null\n  }\n}')
  assert.equal(prettyJson('﻿[1]'), "[\n  1\n]")
  assert.equal(prettyJson(' "a" '), '"a"')
  for (const wrong of ["", "{", '{"a":1,}', "{a:1}"]) assert.equal(prettyJson(wrong), null, wrong)
})

test("XML gets its lines where no word is moved", () => {
  assert.equal(prettyXml('<?xml version="1.0"?><!-- x --><a b="1 > 0"><c/><d></d><e>Text <b>fett</b> mehr</e><f\n   g="1"\n   h="2 \n 3"/></a>'),
    '<?xml version="1.0"?>\n<!-- x -->\n<a b="1 > 0">\n  <c/>\n  <d></d>\n  <e>Text <b>fett</b> mehr</e>\n  <f\n      g="1"\n      h="2 \n 3"/>\n</a>')
  assert.equal(prettyXml('<a><b xml:space="preserve"> <c/> </b></a>'), '<a>\n  <b xml:space="preserve"> <c/> </b>\n</a>')
  const sample = readFileSync(join(import.meta.dirname, "../samples/konto.xml"), "utf8"), words = text => text.replace(/\s+/g, "")
  assert.equal(words(prettyXml(sample)), words(sample))
  assert.equal(prettyXml(prettyXml(sample)), prettyXml(sample))
  for (const wrong of ["<a>", "<a></b>", "</a>", "<a", "<!-- a", "<a><b></a></b>"]) assert.equal(prettyXml(wrong), null, wrong)
})

test("a table finds its own sign", () => {
  const rows = (text, name = "a.csv") => rowsOf(text, name, 100).rows
  assert.deepEqual(rows('a,b\r\n"1, 2","x ""y"" z"\r\n\r\n,\n'), [["a", "b"], ["1, 2", 'x "y" z'], ["", ""]])
  assert.deepEqual(rows("a;b;c\n1,5;2,5;3"), [["a", "b", "c"], ["1,5", "2,5", "3"]])
  assert.deepEqual(rows("sep=|\na|b\n"), [["a", "b"]])
  assert.deepEqual(rows("a,b\tc\n", "a.tsv"), [["a,b", "c"]])
  assert.deepEqual(rows('"mehrere\nZeilen",b\nc'), [["mehrere\nZeilen", "b"], ["c"]])
  assert.deepEqual(rows('"offen'), [["offen"]])
  assert.deepEqual(rows(""), [])
  assert.deepEqual(rowsOf("a\nb\nc\n", "a.csv", 2), { rows: [["a"], ["b"]], isAll: false })
})

test("a file made to be slow is not", () => {
  const start = performance.now()
  assert.equal(prettyJson("[".repeat(4000) + "]".repeat(4000)), null)
  assert.equal(prettyXml("<a>".repeat(4000) + "</a>".repeat(4000)), null)
  assert.equal(rowsOf(",".repeat(100000), "a.csv", 2000), null)
  for (const text of ["<!--".repeat(250000), "<a>".repeat(300000), "<a b='".repeat(150000), "<".repeat(1e6)]) prettyXml(text)
  for (const text of ['"'.repeat(1e6), ",".repeat(1e6), '"a'.repeat(5e5)]) rowsOf(text, "a.csv", 2000)
  assert.ok(performance.now() - start < 5000, `${performance.now() - start} ms`)
})
