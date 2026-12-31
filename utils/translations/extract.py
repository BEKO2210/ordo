#!/usr/bin/env python3
"""Build a deterministic translation queue without deleting previous results."""
import sys

from languages import completed
from resources import ENGLISH, RES, WORK, atomic, dump, load, read
from translate import problems

# Include arrays, multi-argument formats, an RTL conversion and several plurals.
PROBE = ('ai_open ai_title ai_subtitle ai_send array:ai_thinking ai_action_delete ai_net_ask_exception '
         'ai_net_and ai_download_progress_rate video_signal_resolution_scaled_format '
         'plurals:ai_summary plurals:ai_large_delete_title plurals:vault_move_message_format '
         'trash_undo_action duplicate_permanent duplicate_undo_brief duplicate_kept duplicate_which '
         'analysis_trash_undo vault_notice').split()


def chunks(entries, count=85, budget=12500):
    package, size = [], 0
    for entry in entries:
        cost = len(dump(entry)) * (2 if entry['name'].startswith('plurals:') else 1)
        if package and (len(package) >= count or size + cost > budget):
            yield package
            package, size = [], 0
        package.append(entry)
        size += cost
    if package:
        yield package


def missing(lang, source, have):
    entries = []
    for key, en in source.items():
        if key in ENGLISH or (key in have and not problems(en, have[key], lang, key)):
            continue
        entry = {'name': key, 'en': en}
        if key in have:
            entry['existing'] = have[key]
        entries.append(entry)
    return entries


def extract(langs, work=WORK, root=RES):
    source, _ = load('values', root)
    for lang in langs:
        items = missing(lang, source, load(lang, root)[0])
        for i, package in enumerate(chunks(items)):
            name = f'{lang}-{i:03}.json'
            path = work / 'in' / name
            if path.exists() and read(path) != package:
                raise ValueError(f'{path} is stale; choose a fresh ORDO_TRANSLATIONS_WORK')
            atomic(path, dump(package))
        print(lang, len(items))


if __name__ == '__main__':
    extract(sys.argv[1:] or completed())
