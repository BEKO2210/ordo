#!/usr/bin/env python3
"""Stage all edits in memory and validate every language before replacing any XML."""
from collections import defaultdict
import sys

from languages import completed, DIRS
from resources import ENGLISH, RES, WORK, atomic, load, read
from translate import problems

HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later -->\n'
        '<!-- Machine-translated from English, see utils/translations. -->\n'
        '<resources xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2">\n')


def inner(value):
    if isinstance(value, str):
        return value
    if isinstance(value, dict):
        items = [f'<item quantity="{q}">{v}</item>' for q, v in value.items()]
    else:
        items = [f'<item>{v}</item>' for v in value]
    return ''.join(f'\n        {i}' for i in items) + '\n    '


def stage(lang, edits, root=RES):
    current, owners = load(lang, root)
    patches, additions = defaultdict(list), defaultdict(list)
    for k, value in edits.items():
        if current.get(k) == value:
            continue
        if k in owners:
            path, (start, end) = owners[k]
            patches[path].append((start, end, inner(value)))
        else:
            tag = 'plurals' if isinstance(value, dict) else 'string-array' if isinstance(value, list) else 'string'
            filename = 'ordo_plurals.xml' if tag == 'plurals' else 'ordo_translations.xml'
            path = root / DIRS[lang] / filename
            name = k.split(':')[-1]
            additions[path].append(f'    <{tag} name="{name}">{inner(value)}</{tag}>\n')
    files = {}
    for path in patches.keys() | additions.keys():
        text = path.read_text() if path.exists() else HEAD + '</resources>\n'
        for start, end, new in sorted(patches[path], reverse=True):
            text = text[:start] + new + text[end:]
        if additions[path]:
            pos = text.rindex('</resources>')
            text = text[:pos] + ''.join(additions[path]) + text[pos:]
        files[path] = text
    return files


def check(lang, source, values):
    errors = {}
    for key, en in source.items():
        tr = values.get(key)
        error = ('English command changed' if key in ENGLISH and tr != en
                 else problems(en, tr, lang, key))
        if error:
            errors[key] = error
    if errors:
        raise ValueError(f'{lang}: {len(errors)} invalid entries: {list(errors.items())[:10]}')


def publish(files):
    # No partial file, even on a signal. A restarted batch replays the saved installation plan.
    for path, text in files.items():
        atomic(path, text)


def assemble(langs, work=WORK, root=RES):
    source, _ = load('values', root)
    files = {}
    for lang in langs:
        edits = {}
        for path in sorted((work / 'in').glob(f'{lang}-*.json')):
            if path.stem.rsplit('-', 1)[0] != lang:
                continue
            answers = read(work / 'out' / path.name)
            for entry in read(path):
                key = entry['name']
                if entry['en'] != source[key]:
                    raise ValueError(f'Stale package {path}')
                edits[key] = answers[key]
        edits.update({k: source[k] for k in ENGLISH})
        files.update(stage(lang, edits, root))
        check(lang, source, load(lang, root, files)[0])
    publish(files)


if __name__ == '__main__':
    assemble(sys.argv[1:] or completed())
