#!/usr/bin/env python3
"""translate.py <chunk> [engine]: translates in/<chunk>.json with a CLI model into out/<chunk>.json, checks every entry.
Engines: agy (Gemini), codex. Entries that fail the checks are left out and listed; rerun fills only the gaps."""
import json, os, re, subprocess, sys, tempfile
import xml.etree.ElementTree as ET
HERE = os.path.dirname(os.path.abspath(__file__))
W = os.environ.get('ORDO_TRANSLATIONS_WORK', os.path.join(HERE, '..', '..', 'build', 'translations'))
LANG = {'es': ('Spanish', 'informal "tú"'), 'fr': ('French', 'formal "vous"'), 'id': ('Indonesian', '"Anda"'),
        'ja': ('Japanese', 'polite です/ます style, full-width punctuation'), 'pt': ('Brazilian Portuguese', '"você"'), 'ru': ('Russian', 'lower-case "вы"'),
        'bn': ('Bengali', '"আপনি", everyday Android Bengali with common loanwords'), 'hi': ('Hindi', '"आप", everyday Android Hindi with common loanwords')}
GLOSS = {
 'es': 'file=archivo, folder=carpeta, trash=papelera, vault=bóveda, home screen=pantalla de inicio, settings=ajustes, storage=almacenamiento, backup=copia de seguridad, share=compartir, rename=cambiar nombre, tile=mosaico',
 'fr': 'file=fichier, folder=dossier, trash=corbeille, vault=coffre-fort, home screen=écran d’accueil, settings=paramètres, storage=stockage, backup=sauvegarde, share=partager, rename=renommer, tile=tuile',
 'id': 'file=berkas, folder=folder, trash=Sampah, vault=brankas, home screen=layar beranda, settings=setelan, storage=penyimpanan, backup=cadangan, share=bagikan, rename=ganti nama, tile=ubin',
 'ja': 'file=ファイル, folder=フォルダ, trash=ゴミ箱, vault=保管庫, home screen=ホーム画面, settings=設定, storage=ストレージ, backup=バックアップ, share=共有, rename=名前を変更, tile=タイル',
 'pt': 'file=arquivo, folder=pasta, trash=lixeira, vault=cofre, home screen=tela inicial, settings=configurações, storage=armazenamento, backup=backup, share=compartilhar, rename=renomear, tile=bloco',
 'ru': 'file=файл, folder=папка, trash=корзина, vault=сейф, home screen=главный экран, settings=настройки, storage=память (device storage) / хранилище only for cloud, backup=резервная копия, share=поделиться, rename=переименовать, tile=плитка',
 'bn': 'file=ফাইল, folder=ফোল্ডার, trash=ট্র্যাশ, vault=ভল্ট, home screen=হোম স্ক্রীন, settings=সেটিংস, storage=স্টোরেজ, backup=ব্যাকআপ, share=শেয়ার, rename=নাম পরিবর্তন, tile=টাইল',
 'hi': 'file=फ़ाइल, folder=फ़ोल्डर, trash=ट्रैश, vault=वॉल्ट, home screen=होम स्क्रीन, settings=सेटिंग, storage=स्टोरेज, backup=बैकअप, share=शेयर, rename=नाम बदलें, tile=टाइल'}
PH = re.compile(r'%(?:\d+\$)?[,+\-0#]*\d*(?:\.\d+)?[a-zA-Z%]')  # no space flag: "100 % the" is text
TAG = re.compile(r'</?[a-zA-Z][^>]*>')

def problems(en, tr):
    if isinstance(en, list):
        if not isinstance(tr, list) or len(tr) != len(en): return 'array length'
        return next((p for a, b in zip(en, tr) if (p := problems(a, b))), None)
    if not isinstance(tr, str) or not tr.strip(): return 'empty'
    try: ET.fromstring(f'<r xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2">{tr}</r>')
    except ET.ParseError: return 'not XML (a bare & or <?)'
    if sorted(PH.findall(en)) != sorted(PH.findall(tr)): return 'placeholders'
    if sorted(t.split()[0].rstrip('>') for t in TAG.findall(en)) != sorted(t.split()[0].rstrip('>') for t in TAG.findall(tr)): return 'tags'
    bare = TAG.sub('', tr)
    if re.search(r"(?<!\\)'", bare) or re.search(r'(?<!\\)"', bare): return 'unescaped quote'
    if ('\\n' in en) != ('\\n' in tr): return 'newline'
    if bare.count('\\') and re.search(r'\\(?![n\'"@?tu\\])', bare): return 'stray backslash'
    if en[:1] == ' ' or en[-1:] == ' ': return None
    if tr != tr.strip(): return 'whitespace'
    return None

def run(engine, prompt, workdir):
    if engine == 'agy':
        cmd = ['agy', '--model', 'Gemini Neon (High)', '--add-dir', workdir, '--print-timeout', '900s', '--print=' + prompt]
        return subprocess.run(cmd, capture_output=True, text=True, timeout=960, cwd=workdir).stdout
    out = os.path.join(workdir, 'last.txt')
    subprocess.run(['codex', 'exec', '--skip-git-repo-check', '--ephemeral', '-s', 'read-only', '-o', out, '-'], input=prompt, capture_output=True, text=True, timeout=960, cwd=workdir)
    return open(out).read() if os.path.exists(out) else ''

def main(chunk, engine='agy'):
    lang = chunk.split('-')[0]; name, tone = LANG[lang]
    src = json.load(open(f'{W}/in/{chunk}.json')); outp = f'{W}/out/{chunk}.json'
    done = json.load(open(outp)) if os.path.exists(outp) else {}
    todo = [e for e in src if e['name'] not in done]
    if not todo: print(chunk, 'complete'); return
    with tempfile.TemporaryDirectory(prefix='tr-') as d:
        json.dump(todo, open(os.path.join(d, 'input.json'), 'w'), ensure_ascii=False, indent=0)
        prompt = f"""Translate the user interface texts of the Android file manager "Ordo" from English into {name}.
Read the file {d}/input.json (read-only, no shell commands, change nothing). It is a JSON list of entries
{{"name", "en", "de"}}: "en" is the source, "de" is a German translation given only as a hint for the meaning.
An entry whose name starts with "array:" has a list of texts as "en": translate each item, same number of items.

Rules:
- Address the user with {tone}. Short, natural interface language as in Android's own apps, no machine stiffness.
- Glossary, use these terms consistently: {GLOSS[lang]}.
- Keep every placeholder exactly (%s, %1$s, %2$d, %1$,d, %%), every HTML-like tag (<b>, <xliff:g ...>...</xliff:g>, &amp;, &lt;) and "\\n".
- Android escaping: write an apostrophe as \\' and a double quote as \\" (typographic quotes need no escape). No other backslashes.
- Do not translate: Ordo, product and format names (FTP, SMB, WebDAV, APK, ZIP, PDF, Wi-Fi names of apps), file extensions, units.
- Keep leading/trailing spaces and punctuation such as "…" or ":" as in the source.

Answer with one JSON object only, in a ```json code block: each "name" from the input as key, the translation as value
(a string, or a list of strings for "array:" entries). No comments, no other text."""
        text = run(engine, prompt, d)
    m = re.search(r'```json\s*(\{.*\})\s*```', text, re.S) or re.search(r'(\{.*\})', text, re.S)
    try: got = json.loads(m.group(1)) if m else {}
    except Exception as e: got = {}; print(chunk, 'JSON broken:', str(e)[:80])
    bad = []
    for e in todo:
        t = got.get(e['name']); p = 'missing' if t is None else problems(e['en'], t)
        if p: bad.append((e['name'], p))
        else: done[e['name']] = t
    json.dump(done, open(outp, 'w'), ensure_ascii=False, indent=0)
    print(chunk, engine, f'{len(done)}/{len(src)} ok,', len(bad), 'open', bad[:6])

if __name__ == '__main__': main(*sys.argv[1:])
