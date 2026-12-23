#!/usr/bin/env python3
"""assemble.py: out/*.json -> values-xx/ordo_translations.xml; adds to the file when it exists. Reports what is missing."""
import glob, json, os, xml.etree.ElementTree as ET
HERE = os.path.dirname(os.path.abspath(__file__))
R = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res')
W = os.environ.get('ORDO_TRANSLATIONS_WORK', os.path.join(HERE, '..', '..', 'build', 'translations'))
DIRS = {'es': 'values-es', 'fr': 'values-fr', 'id': 'values-in', 'ja': 'values-ja', 'ru': 'values-ru', 'bn': 'values-bn', 'hi': 'values-hi'}
NS = ' xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2"'

def ok_xml(text):
    try: ET.fromstring(f'<r{NS}>{text}</r>'); return True
    except ET.ParseError: return False

for lang, d in DIRS.items():
    src, got = [], {}
    for f in sorted(glob.glob(f'{W}/in/{lang}-*.json')):
        src += json.load(open(f)); o = f.replace('/in/', '/out/')
        if os.path.exists(o): got.update(json.load(open(o)))
    lines, missing, broken = [], [], []
    for e in src:
        t = got.get(e['name'])
        if t is None: missing.append(e['name']); continue
        if e['name'].startswith('array:'):
            if not all(ok_xml(i) for i in t): broken.append(e['name']); continue
            lines.append(f'    <string-array name="{e["name"][6:]}">\n' + ''.join(f'        <item>{i}</item>\n' for i in t) + '    </string-array>\n')
        else:
            if not ok_xml(t): broken.append(e['name']); continue
            lines.append(f'    <string name="{e["name"]}">{t}</string>\n')
    os.makedirs(f'{R}/{d}', exist_ok=True)
    target = f'{R}/{d}/ordo_translations.xml'
    if os.path.exists(target):  # a later round: the new entries go behind the ones that are there
        old = open(target).read(); cut = old.rindex('</resources>')
        open(target, 'w').write(old[:cut] + ''.join(lines) + '</resources>\n')
    else: open(target, 'w').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later -->\n'
        f'<!-- Ordo\'s texts in this language, machine-translated with a fixed glossary and checked by script (placeholders,\n     tags, escaping). English is the source; a missing entry falls back to it. -->\n<resources{NS}>\n' + ''.join(lines) + '</resources>\n')
    ET.parse(f'{R}/{d}/ordo_translations.xml')
    print(f'{lang}: {len(lines)} geschrieben, {len(missing)} fehlen, {len(broken)} kein gültiges XML {broken[:4]}')
