#!/usr/bin/env python3
"""assemble.py: checked answers (out/*.json) -> values-xx/ordo_translations.xml. Merges with the file that is there:
one definition per name, a new answer replaces the old one. Reports what is still missing."""
import glob, json, os, xml.etree.ElementTree as ET
HERE = os.path.dirname(os.path.abspath(__file__))
R = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res')
W = os.environ.get('ORDO_TRANSLATIONS_WORK', os.path.join(HERE, '..', '..', 'build', 'translations'))
DIRS = {'es': 'values-es', 'fr': 'values-fr', 'id': 'values-in', 'ja': 'values-ja', 'pt': 'values-pt', 'ru': 'values-ru', 'bn': 'values-bn', 'hi': 'values-hi'}
NS = ' xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2"'
# Texts the command reader executes: it reads German and English only, so they stay English (StringTranslationsTest).
ENGLISH_ONLY = {'analysis_suggestion_old_downloads_command', 'analysis_suggestion_download_apks_command',
                'array:ai_examples', 'array:ai_examples_preview'}
HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later -->\n'
        '<!-- Ordo\'s texts in this language, machine-translated with a fixed glossary and checked by script (placeholders,\n'
        '     tags, escaping), see utils/translations. English is the source. -->\n')

def raw(e):
    s = ET.tostring(e, encoding='unicode'); return s[s.index('>') + 1:s.rindex('</')].replace(NS, '')

def ok_xml(text):
    try: ET.fromstring(f'<r{NS}>{text}</r>'); return True
    except ET.ParseError: return False

def existing(path):
    """name -> raw text, or list of raw items under 'array:name'."""
    if not os.path.exists(path): return {}
    out = {}
    for e in ET.parse(path).getroot():
        if e.tag == 'string': out[e.get('name')] = raw(e)
        elif e.tag == 'string-array': out['array:' + e.get('name')] = [raw(i) for i in e.findall('item')]
    return out

def english():
    out = {}
    for f in sorted(glob.glob(f'{R}/values/*.xml')):
        if os.path.basename(f).startswith('donottranslate'): continue
        for e in ET.parse(f).getroot():
            if e.get('translatable') == 'false': continue
            if e.tag == 'string': out[e.get('name')] = raw(e)
            elif e.tag == 'string-array': out['array:' + e.get('name')] = [raw(i) for i in e.findall('item')]
    return out

def entry(name, value):
    if name.startswith('array:'):
        return f'    <string-array name="{name[6:]}">\n' + ''.join(f'        <item>{i}</item>\n' for i in value) + '    </string-array>\n'
    return f'    <string name="{name}">{value}</string>\n'

if __name__ == '__main__':
    source = english()
    for lang, d in DIRS.items():
        target = f'{R}/{d}/ordo_translations.xml'
        texts = existing(target)
        asked, broken = set(), []
        for f in sorted(glob.glob(f'{W}/in/{lang}-*.json')):
            asked |= {e['name'] for e in json.load(open(f))}
            o = f.replace('/in/', '/out/')
            for name, value in (json.load(open(o)) if os.path.exists(o) else {}).items():
                if all(ok_xml(i) for i in (value if isinstance(value, list) else [value])): texts[name] = value
                else: broken.append(name)
        for name in ENGLISH_ONLY & set(source): texts[name] = source[name]
        # English order, and nothing the source no longer has.
        lines = [entry(n, texts[n]) for n in source if n in texts]
        os.makedirs(f'{R}/{d}', exist_ok=True)
        open(target, 'w').write(HEAD + f'<resources{NS}>\n' + ''.join(lines) + '</resources>\n')
        ET.parse(target)
        missing = sorted(n for n in asked if n not in texts)
        print(f'{lang}: {len(lines)} in der Datei, {len(missing)} offen {missing[:4]}, {len(broken)} kein gültiges XML {broken[:4]}')
