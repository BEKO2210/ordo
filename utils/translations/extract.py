#!/usr/bin/env python3
"""extract.py: per language the app texts missing in the repository, in chunks, as JSON (name, en, de).
Empties the work folder first. Strings and arrays only; plurals are written by hand into ordo_plurals.xml."""
import glob, json, os, shutil, sys, xml.etree.ElementTree as ET
HERE = os.path.dirname(os.path.abspath(__file__))
R = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res')
W = os.environ.get('ORDO_TRANSLATIONS_WORK', os.path.join(HERE, '..', '..', 'build', 'translations'))
# A new round starts empty: an answer to an earlier source text must not be taken for the current one.
for sub in ('in', 'out'):
    shutil.rmtree(os.path.join(W, sub), ignore_errors=True); os.makedirs(os.path.join(W, sub))
LANGS = {'es': 'values-es', 'fr': 'values-fr', 'id': 'values-in', 'ja': 'values-ja', 'pt': 'values-pt', 'ru': 'values-ru', 'bn': 'values-bn', 'hi': 'values-hi'}
CHUNK = 110

def raw(e):  # inner XML of an element, as written (keeps \n, \', <b>…)
    s = ET.tostring(e, encoding='unicode'); return s[s.index('>') + 1:s.rindex('</')]

def load(d):
    strings, arrays = {}, {}
    for f in sorted(glob.glob(f'{R}/{d}/*.xml')):
        if os.path.basename(f).startswith('donottranslate'): continue
        try: root = ET.parse(f).getroot()
        except Exception: continue
        for e in root:
            if e.get('translatable') == 'false': continue
            if e.tag == 'string': strings[e.get('name')] = raw(e)
            elif e.tag == 'string-array': arrays[e.get('name')] = [raw(i) for i in e.findall('item')]
    return strings, arrays

en_s, en_a = load('values'); de_s, de_a = load('values-de')
for lang, d in LANGS.items():
    have_s, have_a = load(d) if os.path.isdir(f'{R}/{d}') else ({}, {})
    items = [{'name': n, 'en': t, 'de': de_s.get(n)} for n, t in en_s.items() if n not in have_s]
    # An array that gained or lost an item is asked again; assemble.py replaces its old translation.
    items += [{'name': 'array:' + n, 'en': v, 'de': de_a.get(n)} for n, v in en_a.items()
              if len(have_a.get(n, [])) != len(v)]
    for k in range(0, len(items), CHUNK):
        json.dump(items[k:k + CHUNK], open(f'{W}/in/{lang}-{k // CHUNK:02d}.json', 'w'), ensure_ascii=False, indent=0)
    print(lang, len(items), 'Einträge,', (len(items) + CHUNK - 1) // CHUNK, 'Stücke')
