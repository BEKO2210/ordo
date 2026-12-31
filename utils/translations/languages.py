"""Android resource qualifiers are intentional, including Hebrew (iw) and Norwegian Bokmål (nb)."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
BATCHES = (
    ('tr', 'it', 'pl', 'ko'), ('nl', 'uk', 'ar', 'vi'), ('pt-rPT', 'cs', 'ro', 'el'),
    ('hu', 'da', 'nb', 'fi'), ('bg', 'ca', 'lt', 'iw'), ('fa', 'is', 'gl', 'eu'),
)
RTL = {'ar', 'iw', 'fa'}
COMPLETE = HERE / 'complete.txt'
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
# First six terms follow the existing Android labels. Inflect them in running text.
TERMS = 'file folder settings share rename storage trash vault home_screen backup tile delete save'.split()
for line in (HERE / 'languages.tsv').read_text().splitlines():
    code, name, tone, *words = line.split('\t')
    LANG[code] = (name, tone)
    GLOSS[code] = ', '.join(f'{term.replace("_", " ")}={word}' for term, word in zip(TERMS, words, strict=True))
DIRS = {lang: 'values-' + ('in' if lang == 'id' else lang) for lang in LANG}
# Unicode CLDR 49 cardinal rules. Both JVM tests and the pipeline read this file.
QUANTITIES = {}
for row in (HERE / 'quantities.txt').read_text().splitlines():
    codes, forms = row.split(':')
    for code in codes.split():
        QUANTITIES[code] = forms.split()


def completed():
    return COMPLETE.read_text().split()


def cardinal_table(path, languages):
    groups = ET.parse(path).findall("./plurals[@type='cardinal']/pluralRules")
    rules = {code: tuple(item.attrib['count'] for item in group.findall('pluralRule'))
             for group in groups for code in group.attrib['locales'].split()}
    table = {}
    for code in sorted(languages):
        forms = rules[code.replace('-r', '_')]
        if 'other' not in forms:
            raise ValueError(f'No CLDR fallback for {code}')
        table.setdefault(forms, []).append(code)
    return ''.join(f'{" ".join(codes)}: {" ".join(forms)}\n' for forms, codes in sorted(table.items()))


if __name__ == '__main__':
    (HERE / 'quantities.txt').write_text(cardinal_table(sys.argv[1], LANG))
