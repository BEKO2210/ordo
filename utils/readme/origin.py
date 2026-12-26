#!/usr/bin/env python3
"""Measures how much of Ordo's app code still comes from Material Files and draws docs/media/origin-*.svg.

Run it by hand before a release; it needs the full history and about a quarter of an hour: python3 utils/readme/origin.py
Counted: non-blank lines (comments too) of the Kotlin and Java files below app/src/main/java/me/zhanghai/android/files.
A line counts as original when git blame leads to the commit Ordo was forked from. Moved, copied and re-indented lines
stay original (-w -M -C -C -C, also from files that did not change); a line that was edited counts as new.
"""
import concurrent.futures
import pathlib
import re
import subprocess

FORK = '93c333960'  # The last commit by Hai Zhang in Ordo, 2026-10-15
ROOT = pathlib.Path(__file__).resolve().parents[2]
APP = 'app/src/main/java/me/zhanghai/android/files/'
AREAS = [
    (('Music and video', 'Musik und Video'), ('player', 'viewer/audio', 'viewer/video')),
    (('Pictures and editor', 'Bilder und Editor'), ('editor', 'gallery', 'viewer/image')),
    (('Home, analysis, apps', 'Start, Analyse, Apps'), ('home', 'analysis', 'apps', 'launcher')),
    (('AI assistant', 'KI-Assistent'), ('ai',)),
    (('Vault, backup, trash', 'Tresor, Sicherung, Papierkorb'), ('vault', 'backup', 'trash')),
    (('Settings and look', 'Einstellungen, Aussehen'),
     ('settings', 'design', 'theme', 'colorpicker', 'about', 'legal', 'navigation', 'ui')),
    (('Files: list, copy, move', 'Dateien: Liste, Kopieren'),
     ('filelist', 'filejob', 'file', 'fileaction', 'fileproperties')),
    (('Shared basics', 'Gemeinsame Grundlagen'), ('',)),
    (('Servers, archives, storage', 'Server, Archive, Speicher'), ('provider', 'storage', 'ftpserver', 'documents')),
]
TEXTS = {
    'en': dict(title='{p} % of the app code is new in Ordo',
               sub='{n} of {t} lines. The rest is the foundation by Hai Zhang.', new='New in Ordo',
               old='From Material Files', share='new'),
    'de': dict(title='{p} % des App-Codes sind neu in Ordo',
               sub='{n} von {t} Zeilen. Der Rest ist das Fundament von Hai Zhang.', new='Neu in Ordo',
               old='Aus Material Files', share='neu'),
}
COLOURS = {
    'light': dict(new='#2563EB', old='#D97706', ink='#1F2328', muted='#59636E'),
    'dark': dict(new='#3B82F6', old='#D97706', ink='#F0F6FC', muted='#9198A1'),
}


def git(*args):
    return subprocess.run(['git', *args], cwd=ROOT, check=True, capture_output=True).stdout.decode('utf-8', 'replace')


def count(blame):
    """(original, new) non-blank lines of a `git blame --line-porcelain FORK..HEAD`."""
    original = new = 0
    from_fork = False
    for line in blame.split('\n'):
        if line == 'boundary':
            from_fork = True
        elif line.startswith('\t'):
            if line.strip():
                original, new = original + from_fork, new + (not from_fork)
            from_fork = False
    return original, new


def area(path):
    """The index in AREAS of a path below APP; what belongs nowhere else is a shared basic."""
    found = [i for i, (_, folders) in enumerate(AREAS) if any(f and path.startswith(f + '/') for f in folders)]
    return found[0] if found else next(i for i, (_, folders) in enumerate(AREAS) if folders == ('',))


# Three -C: code copied from a file the commit did not touch counts as original, too.
BLAME = ('blame', '-w', '-M', '-C', '-C', '-C', '--line-porcelain')


def measure():
    files = [f for f in git('ls-files', APP).splitlines() if re.search(r'\.(kt|java)$', f)]
    totals = [[0, 0] for _ in AREAS]
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        blames = pool.map(lambda f: count(git(*BLAME, f'{FORK}..HEAD', '--', f)), files)
        for file, (original, new) in zip(files, blames):
            total = totals[area(file[len(APP):])]
            total[0] += original
            total[1] += new
    return totals


def draw(totals, lang, theme):
    text, colour, index = TEXTS[lang], COLOURS[theme], ('en', 'de').index(lang)
    original, new = map(sum, zip(*totals))
    rounded = lambda n: f'{round(n, -3):,}'.replace(',', ',' if lang == 'en' else '.')
    values = dict(p=100 * new // (original + new), n=rounded(new), t=rounded(original + new))
    left, width, top, step, high = 250, 320, 142, 36, 18
    scale = width / max(map(sum, totals))
    out = [f'<text x="0" y="28" font-size="25" font-weight="700" fill="{colour["ink"]}">{text["title"].format(**values)}</text>',
           f'<text x="0" y="56" font-size="17" fill="{colour["muted"]}">{text["sub"].format(**values)}</text>']
    for x, key in ((0, 'new'), (190, 'old')):
        out += [f'<rect x="{x}" y="84" width="16" height="16" rx="4" fill="{colour[key]}"/>',
                f'<text x="{x + 24}" y="98" font-size="17" fill="{colour["ink"]}">{text[key]}</text>']
    for row, i in enumerate(sorted(range(len(AREAS)), key=lambda i: -totals[i][1] / sum(totals[i]))):
        old, fresh = totals[i]
        y = top + row * step
        # At least a sliver: a part that is there must be seen.
        a, b = max(fresh * scale, 2), max(old * scale, 2)
        out += [f'<text x="0" y="{y + 15}" font-size="17" fill="{colour["ink"]}">{AREAS[i][0][index]}</text>',
                f'<rect x="{left}" y="{y}" width="{a:.1f}" height="{high}" rx="3" fill="{colour["new"]}"/>',
                f'<rect x="{left + a + 2:.1f}" y="{y}" width="{b:.1f}" height="{high}" rx="{min(3, b / 2):.1f}" fill="{colour["old"]}"/>',
                f'<text x="{left + a + b + 12:.1f}" y="{y + 15}" font-size="16" fill="{colour["muted"]}">'
                f'{100 * fresh // (old + fresh)} % {text["share"]}</text>']
    height = top + len(AREAS) * step
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 680 {height}" '
            f'font-family="-apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif">\n' + '\n'.join(out) + '\n</svg>\n')


def main():
    totals = measure()
    for (names, _), (original, new) in zip(AREAS, totals):
        print(f'{names[0]:30}{original:7} original{new:7} new')
    for lang in TEXTS:
        for theme in COLOURS:
            (ROOT / f'docs/media/origin-{lang}-{theme}.svg').write_text(draw(totals, lang, theme), encoding='utf-8')


if __name__ == '__main__':
    main()
