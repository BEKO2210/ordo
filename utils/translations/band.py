#!/usr/bin/env python3
"""Run the low-cost stages. A batch is published only after the second reader finishes."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
import hashlib
import os
from pathlib import Path
import random
import re
import shutil
import signal
import threading

from assemble import check, publish, stage
from extract import PROBE, chunks, missing
from languages import BATCHES, COMPLETE, GLOSS, QUANTITIES, LANG, completed
from resources import ENGLISH, RES, WORK, atomic, dump, load, read
from translate import LimitError, invoke, rules, translate

IMPORTANT = re.compile(
    r'delet|remov|trash|undo|discard|replac|overwrit|merge|conflict|older.version|vault|'
    r'permission|ownership|owner|group|access|grant|root|selinux|set.mode|read.only|'
    r'backup|restore|recover|password|encrypt|security|network|server|remote|download|'
    r'upload|internet|mobile.data|traffic|wi.fi|cloud|cast|https?|smb|sftp|ftp|webdav|'
    r'cost|charg|paid|purchase|price|subscription|billing|fee\b|metered|data.usage|roaming|privacy|legal|feedback|crash|model|command|\bai\b|(?:^|[:_])ai_|'
    r'credentials|authenticat|secure|sudo|privilege|fingerprint|protect|recover|sync|connect|send|share|remote|permanent|hidden|loss|lose|lost|unlock|uninstall|clear.data|never.sent', re.I)


def log(message):
    line = f'{datetime.now():%F %T} {message}'
    print(line, flush=True)
    paths = {WORK / 'stand.md'}
    if os.environ.get('ORDO_STATUS'):
        paths.add(Path(os.environ['ORDO_STATUS']))
    for path in paths:
        with path.open('a') as f:
            print(line, file=f)


def digest(value):
    return hashlib.sha256(dump(value).encode()).hexdigest()


def parallel(tasks, stop):
    def guarded(fn, args):
        if stop.is_set():
            raise InterruptedError()
        return fn(*args, stop)

    with ThreadPoolExecutor(max_workers=4) as pool:
        futures = [pool.submit(guarded, fn, args) for fn, *args in tasks]
        try:
            for future in as_completed(futures):
                future.result()
        except BaseException:
            stop.set()
            for future in futures:
                future.cancel()
            pool.shutdown(wait=True, cancel_futures=True)
            for future in futures:
                if future.done() and not future.cancelled() and isinstance(future.exception(), LimitError):
                    raise future.exception()
            raise


def review(package, target, lang, stop):
    if target.exists() and isinstance(read(target), dict):
        return
    prompt = rules(lang) + """
Independently proofread each target against English. Report only real errors or misleading,
inconsistent or stiff wording, including omissions in old strings. No cosmetic changes.
Never translate English command examples or resource references. Return ONLY a JSON object
keyed by offending input name with values {"fix": complete replacement including all items,
"why": brief concrete reason, "severity":"wrong" or "stiff"}. Return {} if none.
""" + dump(package)
    names = {entry['name'] for entry in package}
    for _ in range(3):
        result = invoke(prompt, stop)
        if result is not None and result.keys() <= names and all(
                isinstance(v, dict) and v.get('fix') and v.get('why') and v.get('severity') in ('wrong', 'stiff')
                for v in result.values()):
            atomic(target, dump(result))
            return
    raise ValueError(f'Gegenlesen fehlgeschlagen: {target}')


def read_all(work, source, translations, stop):
    tasks = []
    for lang, values in translations.items():
        entries = [{'name': k, 'en': v, 'target': values[k]} for k, v in source.items()]
        for i, package in enumerate(chunks(entries, count=110, budget=22000)):
            name = f'{lang}-{i:03}.json'
            save_input(work / 'review-in' / name, package)
            tasks.append((review, package, work / 'findings' / name, lang))
    parallel(tasks, stop)


def save_input(path, data):
    if path.exists() and dump(read(path)) != dump(data):
        raise ValueError(f'Veralteter Stand {path}. Separates Arbeitsverzeichnis wählen.')
    atomic(path, dump(data))


def selection(work, lang, source, values):
    critical = [k for k, v in source.items() if IMPORTANT.search(k + ' ' + dump(v))]
    flagged = {key for f in (work / 'findings').glob(f'{lang}-*.json')
               if f.stem.rsplit('-', 1)[0] == lang for key in read(f)}
    normal = sorted(source.keys() - set(critical) - flagged - ENGLISH)
    if len(source) > 100 and len(normal) < 100:
        raise ValueError(f'{lang}: weniger als 100 ungeprüfte normale Texte verfügbar')
    sample_path = work / f'{lang}-sample.json'
    sample = read(sample_path) if sample_path.exists() else random.SystemRandom().sample(normal, min(100, len(normal)))
    atomic(sample_path, dump(sample))
    for group, keys in [('critical', critical), ('sample', sample), ('flagged', sorted(flagged))]:
        atomic(work / 'audit' / f'{lang}-{group}.json', dump(
            {k: {'en': source[k], 'target': values[k]} for k in keys}))


def batch(work, langs, root, stop, probe=False):
    work.mkdir(parents=True, exist_ok=True)
    source = load('values', root)[0]
    if probe:
        source = {k: source[k] for k in PROBE}
    save_input(work / 'source.json', [str(root), digest(source), langs,
                                     [(l, LANG[l], GLOSS[l], QUANTITIES[l]) for l in langs]])
    marker = work / 'ready'
    if marker.exists():
        log(f'{work.name}: bereits fertig, prüfe XML')
        for lang in langs:
            check(lang, source, load(lang, root)[0])
        return
    plan = work / 'install.json'
    if not plan.exists():
        tasks, packages, original = [], {}, {}
        for lang in langs:
            current = load(lang, root)[0]
            original[lang] = digest(current)
            packages[lang] = []
            for i, package in enumerate(chunks(missing(lang, source, current))):
                name = f'{lang}-{i:03}.json'
                save_input(work / 'in' / name, package)
                target = work / 'out' / name
                tasks.append((translate, package, target, lang))
                packages[lang].append(target)
        log(f'{work.name}: Übersetzen {langs}, {len(tasks)} Pakete')
        parallel(tasks, stop)
        files, translations = {}, {}
        for lang in langs:
            edits = {k: source[k] for k in source if k in ENGLISH}
            for path in packages[lang]:
                edits.update(read(path))
            files.update(stage(lang, edits, root))
            translations[lang] = load(lang, root, files)[0]
            check(lang, source, translations[lang])
        log(f'{work.name}: technisch geprüft, Gegenlesen')
        read_all(work, source, translations, stop)
        for lang in langs:
            selection(work, lang, source, translations[lang])
            if digest(load(lang, root)[0]) != original[lang]:
                raise ValueError(f'{lang}: XML während der Übersetzung geändert')
        atomic(plan, dump({str(path.relative_to(root)): [digest(path.read_text() if path.exists() else None), text]
                           for path, text in files.items()}))
    files = {}
    for rel, (before, text) in read(plan).items():
        path = root / rel
        if not path.resolve().is_relative_to(root) or path.suffix != '.xml':
            raise ValueError(rel)
        old = path.read_text() if path.exists() else None
        if old != text:
            if digest(old) != before:
                raise ValueError(f'{path} seit Vorbereitung geändert')
            files[path] = text
    for lang in langs:
        check(lang, source, load(lang, root, files)[0])
    if not probe and source != load('values', root)[0]:
        raise ValueError('Die englische Quelle wurde während des Laufs geändert')
    publish(files)
    for lang in langs:
        check(lang, source, load(lang, root)[0])
    atomic(marker, ' '.join(langs) + '\n')
    log(f'{work.name}: fertig, XML geprüft. Fundstellen in {work}/findings')


def run(args, stop):
    if args.probe:
        root = WORK / 'probe-res'
        for folder in ('values', 'values-tr', 'values-ar'):
            if not (root / folder).exists():
                shutil.copytree(RES / folder, root / folder)
        batch(WORK / 'intern', ['tr', 'ar'], root, stop, True)
        return
    for n, group in enumerate(BATCHES, 1):
        if args.batch and args.batch != n:
            continue
        work = WORK / f'batch-{n}'
        if args.recheck or args.approve or args.verify:
            if not (work / 'ready').exists():
                raise ValueError(f'{work}: noch nicht fertig')
            source = load('values', RES)[0]
            if read(work / 'source.json')[:2] != [str(RES), digest(source)]:
                raise ValueError(f'{work}: geänderte englische Quelle oder falscher Worktree')
            if args.recheck:
                lang = args.recheck
                if lang not in group:
                    raise ValueError(lang)
                values = load(lang, RES)[0]
                sub = work / 'reread' / lang / digest(values)
                read_all(sub, source, {lang: values}, stop)
                log(f'Erneutes Gegenlesen abgeschlossen: {sub}/findings')
                continue
            for lang in group:
                check(lang, source, load(lang, RES)[0])
            if args.approve and not set(group) <= set(completed()):
                if set(group) & set(completed()):
                    raise ValueError('Nur ein Teil des Batches ist bereits aktiviert')
                atomic(COMPLETE, COMPLETE.read_text().rstrip() + '\n' + ' '.join(group) + '\n')
            if args.approve:
                atomic(work / 'approved', ' '.join(group) + '\n')
            log(f'Batch {n}: geprüft' + (' und Tests aktiviert' if args.approve else ''))
        else:
            batch(work, list(group), RES, stop)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--batch', type=int, choices=range(1, 7))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--probe', action='store_true')
    mode.add_argument('--recheck', metavar='LANG')
    mode.add_argument('--approve', action='store_true')
    mode.add_argument('--verify', action='store_true')
    args = parser.parse_args()
    if (args.recheck or args.approve or args.verify) and not args.batch:
        parser.error('--batch is required for review actions')
    WORK.mkdir(exist_ok=True, parents=True)
    stop = threading.Event()
    def interrupt(*_):
        stop.set()
        raise KeyboardInterrupt
    signal.signal(signal.SIGTERM, interrupt)
    try:
        run(args, stop)
    except (Exception, KeyboardInterrupt) as exc:
        log(f'STOPP {type(exc).__name__}: {exc}. Wiederaufnahme mit gleichem Aufruf.')
        raise SystemExit(75 if isinstance(exc, LimitError) else 1)


if __name__ == '__main__':
    main()
