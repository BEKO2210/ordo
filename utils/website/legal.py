#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the legal web pages in docs/ from the texts the app shows (res/values*/legal.xml)."""

import html
import re
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'app/src/main/res'
LINK = re.compile(r'(https?://[^\s<]+|[\w.+-]+@[\w-]+\.[\w.-]+)')


def unescape(text):
    return text.replace('\\n', '\n').replace("\\'", "'").replace('\\"', '"')


def read(directory):
    root = ET.parse(RES / directory / 'legal.xml').getroot()
    strings = {e.get('name'): unescape(e.text) for e in root.iter('string')}
    arrays = {e.get('name'): [unescape(i.text) for i in e.iter('item')]
              for e in root.iter('string-array')}
    return strings, arrays


def link(match):
    target = match.group(1)
    href = target if target.startswith('http') else 'mailto:' + target
    return f'<a href="{href}">{target}</a>'


def body(text):
    parts = []
    for block in text.split('\n\n'):
        lines = [LINK.sub(link, html.escape(line, quote=False)) for line in block.split('\n')]
        if all(line.startswith('• ') for line in lines):
            items = ''.join(f'<li>{line[2:]}</li>' for line in lines)
            parts.append(f'<ul>{items}</ul>')
        else:
            parts.append('<p>' + '<br>'.join(lines) + '</p>')
    return '\n'.join(parts)


def content(language, kind):
    strings, arrays = read("values-de" if language == "de" else "values")
    headings = arrays[f"legal_{kind}_titles"]
    texts = arrays[f"legal_{kind}_texts"]
    assert len(headings) == len(texts)
    sections = "\n".join(f"<section>\n<h2>{html.escape(heading)}</h2>\n{body(text)}\n</section>"
                         for heading, text in zip(headings, texts))
    return f'<h1>{html.escape(strings[f"legal_{kind}_title"])}</h1>\n{sections}'
