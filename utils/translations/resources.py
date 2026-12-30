"""Read inner XML without reserializing resources. Fail on missing or ambiguous locations."""
import json
import os
from pathlib import Path
import re
import tempfile
import xml.etree.ElementTree as ET

from languages import HERE, DIRS

RES = HERE.parents[1] / 'app/src/main/res'
WORK = Path(os.environ.get('ORDO_TRANSLATIONS_WORK', HERE.parents[1] / 'build/translations')).resolve()
PREFIX = {'string': '', 'string-array': 'array:', 'plurals': 'plurals:'}
NODE = re.compile(r'<(string-array|string|plurals)\b[^>]*?\bname="([^"]+)"[^>]*>(.*?)</\1>', re.S)
ITEM = re.compile(r'(<item\b[^>]*>)(.*?)(</item>)', re.S)
ENGLISH = {'array:launcher_navigation_entries', 'array:settings_terminal_app_entries','array:ai_examples', 'array:ai_examples_preview', 'analysis_suggestion_old_downloads_command',
           'analysis_suggestion_download_apks_command', 'onboarding_ai_example', 'tour_command_plan'}
EXAMPLES = {'ai_net_ask_' + suffix for suffix in ('no_source', 'no_dest', 'exception', 'uncovered',
                                                   'vague_time', 'vague_size')} | {'ai_refused_delete_text'}


def dump(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(',', ':'))


def atomic(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
        tmp = Path(f.name)
        try:
            f.write(text.encode())
            f.flush()
            os.fsync(f.fileno())
            tmp.chmod(path.stat().st_mode & 0o777 if path.exists() else 0o644)
            tmp.replace(path)
        finally:
            tmp.unlink(missing_ok=True)


def read(path):
    return json.loads(path.read_text())


def parse(text):
    root = ET.fromstring(text)
    masked = re.sub(r'<!--.*?-->', lambda m: ' ' * len(m[0]), text, flags=re.S)
    matches = {(m[1], m[2]): m for m in NODE.finditer(masked)}
    for node in root:
        if node.tag not in PREFIX or node.get('translatable') == 'false':
            continue
        name = node.attrib['name']
        key = PREFIX[node.tag] + name
        m = matches[node.tag, name]
        start, end = m.span(3)
        value = text[start:end]
        if node.tag != 'string':
            items = [value[i.start(2):i.end(2)] for i in ITEM.finditer(masked[start:end])]
            children = node.findall('item')
            if len(items) != len(children):
                raise ValueError(key)
            value = items if node.tag == 'string-array' else dict(zip(
                (i.attrib['quantity'] for i in children), items, strict=True))
            if len(value) != len(items):
                raise ValueError(f'duplicate quantity {key}')
        yield key, value, (start, end)


def load(lang, root=RES, overlay=None):
    folder = root / DIRS.get(lang, lang)
    values, locations = {}, {}
    overlay = overlay or {}
    for path in sorted(set(folder.glob('*.xml')) | {p for p in overlay if p.parent == folder}):
        if path.name.startswith('donottranslate'):
            continue
        for key, value, span in parse(overlay[path] if path in overlay else path.read_text()):
            if key in values:
                raise ValueError(f'{path}: duplicate {key}')
            values[key] = value
            locations[key] = (path, span)
    return values, locations
