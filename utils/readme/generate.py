#!/usr/bin/env python3
"""Rewrites the generated blocks of README.md and README.de.md from the files that hold the facts.

Only AUTO blocks are regenerated. After the last translation batch is approved, the existing
language paragraph in each README and command guide becomes a generated language-count block.
Sources: app/build.gradle (version, minSdk, targetSdk), fastlane/metadata/android/<locale>/ (changelog, Play
description), docs/screenshots (curated hero), the SPDX lines in app/src/main (license), e2e/run.sh and
app/src/test (tests).
Usage: python3 utils/readme/generate.py [repo root]. Every block of both files is rendered before anything is
written, so a missing source fails without leaving a half README.
"""
import collections
import pathlib
import re
import sys

REPO = 'BEKO2210/ordo'
# API level -> Android version; an unknown level fails loudly instead of printing a guess.
ANDROID = {21: '5.0', 22: '5.1', 23: '6.0', 24: '7.0', 25: '7.1', 26: '8.0', 27: '8.1', 28: '9', 29: '10',
           30: '11', 31: '12', 32: '12L', 33: '13', 34: '14', 35: '15', 36: '16', 37: '17'}
TEST = re.compile(r'^\s*@Test\b', re.M)
MARKER = re.compile(r'<!-- AUTO:([\w-]+) -->\n.*?<!-- /AUTO:\1 -->', re.S)

LANGS = {
    'README.md': dict(
        locale='en-US', release='release', license='License: {lic}', badge_license='license',
        new='New in {v}',
        all_new='[All versions and what changed in each](https://beko2210.github.io/ordo/en/whats-new.html)',
        status='Current version {v} · default `versionCode` {code} · [all releases]({url}) · Android {min} and later '
               '(minSdk {mins}, targetSdk {tgts} = Android {tgt}) · [{lic}](LICENSE)',
        shots_lang='en', shots_alt=('Home in the new and the classic design',
                                   'Home in dark mode, new and classic'),
        tests_badge='tests', thousands=',',
        quality='## Tested before it reaches you\n\n'
                'A file manager must never lose a file. A large part of our tests checks exactly that.\n\n'
                '| | |\n|---:|---|\n'
                '| **{c}** | automated tests. [GitHub runs them](https://github.com/{repo}/actions) for every change to the app |\n'
                '| **{n}** | test scripts that use Ordo like a person does: tap, swipe, copy, cancel, rotate |\n'
                '| **3** | real devices in our own test round: Galaxy A15, Galaxy S21 and Galaxy Tab S9 |\n'
                '| **3** | kinds of real servers for network tests: SFTP, SMB and WebDAV |\n\n'
                'A test that found a bug stays, so the same bug is noticed if it ever comes back. '
                '[All tests by name](#for-developers)',
        features_note='From the Play listing, `fastlane/metadata/android/{loc}/full_description.txt`.',
        tests='Device tests: {n} scripts in [`e2e/`](e2e/README.md), run with `e2e/run.sh`: {ro} read-only '
              '({ro_list}) and {w} more with `--write` ({w_list}). Unit tests: {c} tests in {u} test '
              'classes in `app/src/test`.'),
    'README.de.md': dict(
        locale='de-DE', release='Version', license='Lizenz: {lic}', badge_license='Lizenz',
        new='Neu in {v}',
        all_new='[Alle Versionen und was sich jeweils geändert hat](https://beko2210.github.io/ordo/neu.html)',
        status='Aktuelle Version {v} · Vorgabe für `versionCode` {code} · [alle Releases]({url}) · ab Android {min} '
               '(minSdk {mins}, targetSdk {tgts} = Android {tgt}) · [{lic}](LICENSE)',
        shots_lang='de', shots_alt=('Startseite im neuen und im klassischen Stil',
                                   'Startseite im Dunkelmodus, neu und klassisch'),
        tests_badge='Tests', thousands='.',
        quality='## Geprüft, bevor es zu dir kommt\n\n'
                'Ein Dateimanager darf nie eine Datei verlieren. Ein großer Teil unserer Tests prüft genau das.\n\n'
                '| | |\n|---:|---|\n'
                '| **{c}** | automatische Tests. [GitHub führt sie aus](https://github.com/{repo}/actions), bei jeder Änderung an der App |\n'
                '| **{n}** | Testskripte, die Ordo wie ein Mensch bedienen: tippen, wischen, kopieren, abbrechen, drehen |\n'
                '| **3** | echte Geräte in unserer eigenen Testrunde: Galaxy A15, Galaxy S21 und Galaxy Tab S9 |\n'
                '| **3** | Arten echter Server für die Netzwerktests: SFTP, SMB und WebDAV |\n\n'
                'Ein Test, der einen Fehler gefunden hat, bleibt. So fällt derselbe Fehler auf, falls er je zurückkommt. '
                '[Alle Tests beim Namen](#für-entwickler)',
        features_note='Aus dem Play-Eintrag, `fastlane/metadata/android/{loc}/full_description.txt`.',
        tests='Gerätetests: {n} Skripte in [`e2e/`](e2e/README.md), gestartet mit `e2e/run.sh`: {ro} nur '
              'lesend ({ro_list}) und {w} weitere mit `--write` ({w_list}). Unit-Tests: {c} Tests in {u} '
              'Testklassen in `app/src/test`.'),
}


class SourceError(Exception):
    pass


def read(root, rel):
    path = root / rel
    if not path.is_file():
        raise SourceError(f'missing source: {rel}')
    return path.read_text(encoding='utf-8')


def find(pattern, text, what):
    m = re.search(pattern, text, re.M)
    if not m:
        raise SourceError(f'not found: {what}')
    return m.group(1)


def android(api):
    if api not in ANDROID:
        raise SourceError(f'unknown API level {api}: add it to ANDROID in utils/readme/generate.py')
    return ANDROID[api]


def gradle(root):
    g = read(root, 'app/build.gradle')
    return dict(v=find(r"^\s*versionName\s+'([^']+)'", g, 'versionName in app/build.gradle'),
                code=int(find(r'^\s*versionCode\s+(?:.*\?:\s*)?(\d+)\s*$', g, 'versionCode in app/build.gradle')),
                mins=int(find(r'^\s*minSdk\s+(\d+)', g, 'minSdk in app/build.gradle')),
                tgts=int(find(r'^\s*targetSdk\s+(\d+)', g, 'targetSdk in app/build.gradle')))


def spdx(root):
    ids = collections.Counter()
    for p in (root / 'app/src/main').rglob('*'):
        if p.suffix in ('.kt', '.java', '.xml') and p.is_file():
            ids.update(re.findall(r'SPDX-License-Identifier:\s*([\w.+-]+)', p.read_text(errors='ignore')))
    if not ids:
        raise SourceError('no SPDX-License-Identifier in app/src/main')
    return ids.most_common(1)[0][0]


def bullets(text, what):
    items = [l[1:].strip() for l in text.splitlines() if l.startswith('•')]
    if not items:
        raise SourceError(f'no • lines in {what}')
    return items


def features(root, loc):
    rel = f'fastlane/metadata/android/{loc}/full_description.txt'
    out = []
    # Sections are blank-line separated: a title line, then text and/or • lines. Only sections with • lines are
    # features; the intro, privacy and license paragraphs have their own hand-written README sections.
    for block in read(root, rel).strip().split('\n\n'):
        title, *rest = block.splitlines()
        if not any(l.startswith('•') for l in rest):
            continue
        out.append(f'**{title.strip()}**\n')
        prose = [l.strip() for l in rest if not l.startswith('•')]
        if prose:
            out.append(' '.join(prose) + '\n')
        out.extend(f'- {b}' for b in bullets('\n'.join(rest), rel))
        out.append('')
    if not out:
        raise SourceError(f'no feature sections in {rel}')
    return '\n'.join(out).rstrip()


def gallery(root, t):
    rows = ['<p align="center">']
    for name, alt in zip(('home', 'home-dark'), t['shots_alt']):
        rel = f'docs/screenshots/{t["shots_lang"]}/pairs/{name}.webp'
        if not (root / rel).is_file():
            raise SourceError(f'missing screenshot: {rel}')
        rows.append(f'  <img src="{rel}" width="49%" alt="{alt}">')
    rows.append('</p>')
    return '\n'.join(rows)


def test_numbers(root, *, by_file=None):
    run = read(root, 'e2e/run.sh')
    ro = find(r'^tests="([^"$]+)"', run, 'read-only tests in e2e/run.sh').split()
    w = find(r'tests="\$tests ([^"]+)"', run, '--write tests in e2e/run.sh').split()
    for name in ro + w:
        if not (root / 'e2e' / f'{name}.sh').is_file():
            raise SourceError(f'e2e/run.sh lists {name}, but e2e/{name}.sh is missing')
    units = [p for p in (root / 'app/src/test').rglob('*Test.*') if p.suffix in ('.kt', '.java')]
    if not units:
        raise SourceError('no unit tests in app/src/test')
    counts = {p: len(TEST.findall(p.read_text(encoding='utf-8'))) for p in units}
    if by_file is not None:
        by_file.update(counts)
    return ro, w, len(units), sum(counts.values())


def tests(root, t):
    ro, w, u, c = test_numbers(root)
    code = lambda names: ', '.join(f'`{n}`' for n in names)
    return t['tests'].format(n=len(ro) + len(w), ro=len(ro), ro_list=code(ro), w=len(w), w_list=code(w), u=u, c=c)


def render(root, t, g, lic):
    loc, v = t['locale'], g['v']
    ro, w, _, count = test_numbers(root)
    count = f'{count:,}'.replace(',', t['thousands'])
    # Not the version's own page: a version in Play's open test has none until its final build.
    url = f'https://github.com/{REPO}/releases'
    shield = lambda s: s.replace('-', '--').replace(' ', '%20')
    log = f'fastlane/metadata/android/{loc}/changelogs/default.txt'
    return {
        'badges': '\n'.join([
            f'  <a href="{url}"><img alt="{t["release"]} {v}" src="https://img.shields.io/badge/'
            f'{t["release"]}-{shield(v)}-2563EB"></a>',
            f'  <img alt="Android {android(g["mins"])}+" src="https://img.shields.io/badge/Android-'
            f'{shield(android(g["mins"]))}%2B-3DDC84">',
            f'  <a href="LICENSE"><img alt="{t["license"].format(lic=lic)}" src="https://img.shields.io/badge/'
            f'{t["badge_license"]}-{shield(lic)}-blue"></a>',
            f'  <a href="https://github.com/{REPO}/actions"><img alt="{count} {t["tests_badge"]}" '
            f'src="https://img.shields.io/badge/{t["tests_badge"]}-{count}-15803D"></a>']),
        'new': '\n'.join([f'> **{t["new"].format(v=v)}**'] + [f'> - {b}' for b in bullets(read(root, log), log)]
                         + ['>', f'> {t["all_new"]}']),
        'status': t['status'].format(v=v, code=g['code'], url=url, min=android(g['mins']), mins=g['mins'], tgts=g['tgts'],
                                     tgt=android(g['tgts']), lic=lic),
        'features': t['features_note'].format(loc=loc) + '\n\n' + features(root, loc),
        'screenshots': gallery(root, t),
        'quality': t['quality'].format(c=count, n=len(ro) + len(w), repo=REPO),
        'tests': tests(root, t),
    }


def apply(text, blocks, name):
    found = MARKER.findall(text)
    if sorted(found) != sorted(blocks):
        raise SourceError(f'{name}: blocks {sorted(found)} do not match the generated ones {sorted(blocks)}')
    return MARKER.sub(lambda m: f'<!-- AUTO:{m.group(1)} -->\n{blocks[m.group(1)]}\n<!-- /AUTO:{m.group(1)} -->',
                      text)


def language_paragraphs(root, output):
    """Wait for every planned locale before updating the two READMEs and four command guides."""
    directory = root / 'utils/translations'
    if not (directory / 'complete.txt').exists():
        return
    planned = {lang for row in read(root, 'utils/translations/quantities.txt').splitlines()
               for lang in row.split(':')[0].split()}
    approved = read(root, 'utils/translations/complete.txt').split()
    if not planned or set(approved) != planned or len(approved) != len(planned):
        return
    # English, German and both Chinese scripts are maintained separately.
    count = len(approved) + 4
    de = (f'Ordo bietet {count} Sprachvarianten. Befehle kannst du auf Deutsch oder Englisch schreiben. '
          'In den maschinell übersetzten Oberflächen bleiben die Beispielbefehle auf Englisch.')
    en = (f'Ordo has {count} interface language options. You can type commands in English or German. '
          'Command examples stay in English in the machine-translated interfaces.')
    paragraphs = {
        'README.md': ('In the Bengali,', en),
        'README.de.md': ('Auf Bengalisch,', de),
        'docs/KI-BEFEHLE.md': ('Ordo versteht Befehle auf Deutsch und Englisch. Wenn die App', de),
        'docs/en/KI-BEFEHLE.md': ('Ordo understands commands in German and English. In the Bengali,', en),
        'docs/zh-CN/KI-BEFEHLE.md': ('Ordo 支持德语和英语命令。在孟加拉语',
            f'Ordo 提供 {count} 种界面语言选项，支持德语和英语命令。在机器翻译的界面中，命令示例保留英文。'),
        'docs/zh-TW/KI-BEFEHLE.md': ('Ordo 支援德文和英文指令。在孟加拉文',
            f'Ordo 提供 {count} 種介面語言選項，支援德文和英文指令。在機器翻譯的介面中，指令範例保留英文。'),
    }
    marker = '<!-- generated:interface-languages -->'
    for name, (prefix, paragraph) in paragraphs.items():
        path = root / name
        text = output[path] if path in output else read(root, name)
        parts = text.split('\n\n')
        matches = [i for i, part in enumerate(parts) if part.startswith((prefix, marker))]
        if len(matches) != 1:
            raise SourceError(f'{name}: expected one interface language paragraph')
        parts[matches[0]] = marker + '\n' + paragraph
        output[path] = '\n\n'.join(parts)


def generate(root):
    """Returns {README path: new text}; raises SourceError before anything is written."""
    root = pathlib.Path(root)
    g, lic = gradle(root), spdx(root)
    output = {root / name: apply(read(root, name), render(root, t, g, lic), name) for name, t in LANGS.items()}
    language_paragraphs(root, output)
    return output


def main():
    root = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path(__file__).resolve().parents[2]
    try:
        out = generate(root)
    except SourceError as e:
        sys.exit(f'README not generated: {e}')
    for path, text in out.items():
        if path.read_text(encoding='utf-8') != text:
            path.write_text(text, encoding='utf-8')
            print(f'updated {path.name}')


if __name__ == '__main__':
    main()
