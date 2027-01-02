#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: timeout=600
# PDF viewer, WRITES: creates /storage/emulated/0/ordo-e2e-pdf-PID with a three-page PDF (three black-on-white pages made by
# Pillow on the host) and a file that only calls itself a PDF, and removes it again. A tap in the folder list opens the
# viewer with the file name as the title and "Page 1 of 3"; the page really renders (most of the screen is white paper);
# a sideways swipe goes to page 2, page 3 and, past the end, stays on 3; swiping back returns to page 1. A tap on the page
# line asks for a page: 9 is refused with the range, 3 typed over it goes there, and 1 goes back. The toolbar's back arrow
# ends the viewer and the folder list is back. Left on page 3, the PDF opens there again and says so; "From the beginning"
# goes to page 1, and left there it opens at page 1. "Dark" in the bar turns the paper black, also after opening again, and
# a second tap turns it white; the switch is left off. Even a long name and a two-digit page count take just two lines.
# A PDF with real text: a tap takes the bar away, another tap and Back bring
# it back; Back ends a selection, the search, then the full screen, and only then leaves; a long press selects a word, Ctrl+C copies it, and pasted into the search it is found on all three pages, forward
# and back. The menu lays the pages below each other and back again, its contents lead to page 3, a link in the document leads to
# page 2 and offers the way back, and a web link asks first and is cancelled. A locked PDF asks again after a wrong password, opens
# with the right one, does not ask after a rotation, asks when it is opened anew, and Cancel closes it. The broken file shows the error text and no page count.
. "$(dirname "$0")/lib.sh" "$@"
# A folder of its own for each run: Ordo remembers the page of a path, and a run that stopped on page 3 would start the next one there.
DIR=/storage/emulated/0/ordo-e2e-pdf-$$
tmp=$(mktemp -d)
trap 'mv_unrotate; a shell am force-stop "$PKG"; a shell "rm -rf $DIR"; rm -rf "$tmp"' EXIT

python3 -I - "$tmp" <<'PY' || { echo "SKIP PDF viewer (Pillow is missing on the host)"; exit 0; }
import sys
from PIL import Image, ImageDraw
root = sys.argv[1]
pages = []
for number in (1, 2, 3):
    page = Image.new("RGB", (595, 842), "white")
    ImageDraw.Draw(page).rectangle((60, 60, 535, 200), fill="black")
    ImageDraw.Draw(page).text((80, 300), f"Ordo E2E page {number}", fill="black")
    pages.append(page)
pages[0].save(f"{root}/e2e-pages.pdf", "PDF", save_all=True, append_images=pages[1:], resolution=72.0)

pages[0].save(f"{root}/e2e-long-document-name.pdf", "PDF", save_all=True, append_images=(pages * 5)[1:], resolution=72.0)

# The word lies in the middle of the page, so that a finger in the middle of the screen meets it.
objects = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Count 3 /Kids [3 0 R 5 0 R 7 0 R] >>"]
for number in (1, 2, 3):
    # On page 1 a link to page 2 across the lower part, and one to the web below it.
    links = b"/Annots [<< /Type /Annot /Subtype /Link /Rect [60 200 535 300] /Dest [5 0 R /Fit] >> << /Type /Annot /Subtype /Link " \
        b"/Rect [60 60 535 160] /A << /S /URI /URI (https://ordo.example/a) >> >>]" if number == 1 else b""
    words = b"BT /F 60 Tf 165 400 Td (wonderful) Tj ET BT /F 20 Tf 60 780 Td (Ordo page %d) Tj ET" % number
    if number == 1:
        words += b" 0 0.333 0.686 rg BT /F 48 Tf 170 665 Td (E18) Tj 165 0 Td (E18) Tj ET"
    objects += [
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents %d 0 R %s /Resources << /Font << /F << /Type /Font "
        b"/Subtype /Type1 /BaseFont /Helvetica >> >> >> >>" % (2 + 2 * number, links),
        b"<< /Length %d >>\nstream\n%s\nendstream" % (len(words), words),
    ]
objects[0] = b"<< /Type /Catalog /Pages 2 0 R /Outlines 9 0 R >>"
objects += [b"<< /First 10 0 R /Last 10 0 R /Count 1 >>", b"<< /Title (Third chapter) /Parent 9 0 R /Dest [7 0 R /Fit] >>"]
pdf, table = b"%PDF-1.4\n", b"0000000000 65535 f \n"
for i, body in enumerate(objects, 1):
    table += b"%010d 00000 n \n" % len(pdf)
    pdf += b"%d 0 obj\n%s\nendobj\n" % (i, body)
pdf += b"xref\n0 11\n" + table + b"trailer\n<< /Size 11 /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % len(pdf)
open(f"{root}/e2e-text.pdf", "wb").write(pdf)

# One page locked with the password "geheim", 40 bits as PDF 1.4 describes them: enough for a test, and only the standard library.
from hashlib import md5
def rc4(key, data):
    s, j, out = list(range(256)), 0, bytearray()
    for i in range(256):
        j = (j + s[i] + key[i % len(key)]) % 256
        s[i], s[j] = s[j], s[i]
    i = j = 0
    for byte in data:
        i = (i + 1) % 256
        j = (j + s[i]) % 256
        s[i], s[j] = s[j], s[i]
        out.append(byte ^ s[(s[i] + s[j]) % 256])
    return bytes(out)
padding = bytes.fromhex("28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A")
padded = (b"geheim" + padding)[:32]
owner = rc4(md5(padded).digest()[:5], padded)
key = md5(padded + owner + b"\xfc\xff\xff\xff" + b"\0").digest()[:5]
words = rc4(md5(key + b"\4\0\0\0\0").digest()[:10], b"BT /F 60 Tf 165 400 Td (unlocked) Tj ET")
objects = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
    b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F << /Type /Font "
    b"/Subtype /Type1 /BaseFont /Helvetica >> >> >> >>", b"<< /Length %d >>\nstream\n%s\nendstream" % (len(words), words),
    b"<< /Filter /Standard /V 1 /R 2 /P -4 /O <%s> /U <%s> >>" % (owner.hex().encode(), rc4(key, padding).hex().encode())]
pdf, table = b"%PDF-1.4\n", b"0000000000 65535 f \n"
for i, body in enumerate(objects, 1):
    table += b"%010d 00000 n \n" % len(pdf)
    pdf += b"%d 0 obj\n%s\nendobj\n" % (i, body)
pdf += b"xref\n0 6\n" + table + b"trailer\n<< /Size 6 /Root 1 0 R /Encrypt 5 0 R /ID [<00> <00>] >>\nstartxref\n%d\n%%%%EOF\n" % len(pdf)
open(f"{root}/e2e-locked.pdf", "wb").write(pdf)
open(f"{root}/e2e-broken.pdf", "wb").write(b"%PDF-1.4\nthis is not a pdf\n")
PY
a shell "rm -rf $DIR; mkdir -p $DIR"
for f in e2e-pages.pdf e2e-long-document-name.pdf e2e-text.pdf e2e-locked.pdf e2e-broken.pdf; do push_checked "$tmp/$f" "$DIR/$f" || { echo "ABORT: push failed"; exit 3; }; done

wake; grant; a logcat -b crash -c
a shell am force-stop "$PKG"
# Compare paper and print with the first rendered page, including any screen-wide colour tint.
white_share() { paper white; }
dark_share() { paper dark; }
paper() {
    screenshot "$tmp/s.png" || return 1
    python3 -I - "$tmp/s.png" "$1" "$tmp/paper-reference.png" <<'PY'
import sys
from pathlib import Path
from PIL import Image
im = Image.open(sys.argv[1]).convert("L")
w, h = im.size
reference = Path(sys.argv[3])
before = Image.open(reference).convert("L") if reference.exists() else im
if before.size != im.size or (not reference.exists() and sys.argv[2] != "white"):
    sys.exit(1)
box = (w * 2 // 5, h // 5, w * 3 // 5, h * 4 // 5)
baseline = before.crop(box)
histogram = baseline.histogram()
low, high = sorted(sorted(range(256), key=histogram.__getitem__, reverse=True)[:2])
if high <= 235 or high - low <= 215:
    sys.exit(1)
original = list(baseline.getdata())
paper = [i for i, p in enumerate(original) if abs(p - high) < 20]
print_ = [i for i, p in enumerate(original) if abs(p - low) < 20]
if len(paper) / len(original) <= 0.4 or len(print_) / len(original) <= 0.01:
    sys.exit(1)
pixels = list(im.crop(box).getdata())
paper_color, print_color = (high, low) if sys.argv[2] == "white" else (low, high)
# The viewer's own dark edge above and below a page can count as print (A15: 3 of 21 %), and it never turns white.
for positions, color, share in [(paper, paper_color, 0.9), (print_, print_color, 0.75)]:
    if sum(abs(pixels[i] - color) < 20 for i in positions) / len(positions) <= share:
        sys.exit(1)
if not reference.exists():
    im.save(reference)
PY
}
# A page turned by a swipe may sit a little higher or lower (the bars leave, Galaxy S21): only ask for white paper here.
drawn() {
    screenshot "$tmp/d.png" && python3 -I - "$tmp/d.png" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("L"); w, h = im.size
p = im.crop((w // 5, h // 4, w * 4 // 5, h * 3 // 4)).histogram()
sys.exit(0 if sum(p[236:]) / sum(p) > 0.4 else 1)
PY
}
swipe_page() {
    eventually 6 drawn || return 1
    a shell input swipe $((W * ${1} / 10)) $((H / 2)) $((W * ${2} / 10)) $((H / 2)) 300 || return 1
    # The page number is on the page and in the header; a slow screen read can miss the first look.
    ui wait "Seite $3 von 3|Page $3 of 3" 12 || return 1
    eventually 6 drawn
}

a shell am start -W -a android.intent.action.VIEW -d "file://$DIR" -t inode/directory \
    -n "$PKG/me.zhanghai.android.files.filelist.FileListActivity" >/dev/null
guard
check_or_abort "the folder lists the PDF" ui wait e2e-pages.pdf 10
ui tap e2e-pages.pdf >/dev/null
check_or_abort "a tap opens the PDF viewer" wait_on viewer.pdf.PdfViewerActivity 8
# The size only now, with the viewer in front: read before, an upright launcher gave portrait, and the swipes at H / 2
# went below a landscape screen (A15, 16.12.2026).
read -r W H < <(screen_size)
guard
check "the title is the file name" ui wait e2e-pages.pdf 6
check "it says page 1 of 3" ui wait "Seite 1 von 3|Page 1 of 3" 6
check_or_abort "the page is drawn (white paper on most of the screen)" eventually 6 white_share
if ui has pdfTools; then
    check "the reader offers all four tools" eval 'ui has pdfPageButton && ui has searchButton && ui has darkButton && ui has pdfMoreButton'
    ui tap pdfPageButton >/dev/null
    check_or_abort "Page opens the jump dialog" ui wait "Gehe zu Seite|Go to page" 4
    ime_off # a floating keyboard covers Cancel
    ui tap "Abbrechen|Cancel" >/dev/null
    ui wait pdfTools 4 >/dev/null
fi
check_or_abort "a swipe to the left shows page 2" swipe_page 8 2 2
check_or_abort "and page 3" swipe_page 8 2 3
check_or_abort "past the last page it stays on page 3" swipe_page 8 2 3
check_or_abort "swiping back reaches page 2" swipe_page 2 8 2
check_or_abort "swiping back returns to page 1" swipe_page 2 8 1
ui tap "Seite 1 von 3|Page 1 of 3" >/dev/null
check "a tap on the page line asks for a page" ui wait "Gehe zu Seite|Go to page" 5
type_text 9; a shell input keyevent KEYCODE_ENTER
check "a page that is not there is refused with the range" ui wait \
    "Gib eine Seitenzahl von 1 bis 3 ein.|Enter a page number from 1 to 3." 5
type_text 3; a shell input keyevent KEYCODE_ENTER
check "3, typed over it, and Enter go to page 3" ui wait "Seite 3 von 3|Page 3 of 3" 5
ui tap "Seite 3 von 3|Page 3 of 3" >/dev/null
ui wait "Gehe zu Seite|Go to page" 5 >/dev/null
type_text 1; a shell input keyevent KEYCODE_ENTER
check "and 1 goes back to page 1" ui wait "Seite 1 von 3|Page 1 of 3" 5
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
check "the toolbar's back arrow ends the viewer" eval 'wait_on filelist.FileListActivity 6'
check "and the folder list is back" ui wait e2e-broken.pdf 5
ui tap e2e-pages.pdf >/dev/null
check "a PDF left on page 1 opens there" ui wait "Seite 1 von 3|Page 1 of 3" 6
check "without a word about it" eval '! ui has "Weiter auf Seite 1|Continues on page 1"'
check_or_abort "a swipe reaches page 2 before leaving" swipe_page 8 2 2
check_or_abort "and page 3 before leaving" swipe_page 8 2 3
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-pages.pdf >/dev/null
check_or_abort "left on page 3 it opens there" ui wait "Seite 3 von 3|Page 3 of 3" 6
check_or_abort "and says so" ui wait "Weiter auf Seite 3|Continues on page 3" 4
# Opened once more for the button: the notice stays 6 s, and on a slow device the checks above used them up (S21, Tab S9).
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null; ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-pages.pdf >/dev/null
check_or_abort "the notice offers its button" eval 'ui wait "Von vorn|From the beginning" 6 && ui tap "Von vorn|From the beginning"'
check "its button goes to page 1" ui wait "Seite 1 von 3|Page 1 of 3" 5
ui tap darkButton >/dev/null
check "the switch in the bar turns the paper dark" eventually 6 dark_share
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-pages.pdf >/dev/null
check "opened again it is still dark" eventually 8 dark_share
ui tap darkButton >/dev/null
check "a second tap makes it white again" eventually 6 white_share
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
# On the A15 the 15 fell on a third line. The paper has the same description, so take the shorter box.
page_line_fits() {
    local title_height page_height
    title_height=$(ui bounds e2e-long-document-name.pdf | awk 'NR == 1 {print $4-$2}')
    page_height=$(ui bounds "Seite 1 von 15|Page 1 of 15" | awk 'NR == 1 || $4-$2 < h {h=$4-$2} END {print h}')
    # Allow for differences between the title and subtitle fonts, but not a second line.
    (( title_height > 0 && page_height > 0 && 4 * page_height <= 5 * title_height ))
}
ui tap e2e-long-document-name.pdf >/dev/null
check_or_abort "the 15-page PDF opens" ui wait "Seite 1 von 15|Page 1 of 15" 6
check "the page count stays on one line beside the PDF actions" page_line_fits
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-text.pdf >/dev/null
check_or_abort "a PDF with text opens" ui wait "Seite 1 von 3|Page 1 of 3" 6
sleep 2
bar_gone() { ! ui has darkButton; }
# at_page Y [X]: where a place of the first page is on the screen, in the page's own points (595 x 842, from below). The page is
# as large as it fits its view, which carries the page line as its description; the bar's line of the same words is smaller.
at_page() {
    rm -f "$DUMP" # where it is now, not where it was before the bar went
    ui bounds "Seite 1 von 3|Page 1 of 3" | python3 -I -c "
import sys
boxes = [list(map(int, line.split())) for line in sys.stdin]
l, t, r, b = max(boxes, key=lambda x: (x[2] - x[0]) * (x[3] - x[1]))
s = min((r - l) / 595, (b - t) / 842)
print(int((l + r) / 2 + ($([ -n "${2:-}" ] && echo "$2" || echo 297.5) - 297.5) * s), int((t + b) / 2 + (421 - $1) * s))"
}
# An empty part of the page, between its heading and the word in the middle.
tap_page() { a shell input tap $(at_page 600); }
# The bar over a selection is a window of its own, which not every way to read the screen shows.
is_selected() { ui has "Kopieren|Copy" || a shell dumpsys window windows | grep -qE 'Window\{[^}]*PopupWindow:'; }
not_selected() { ! is_selected; }
hold_word() { local at; at=$(at_page 415); a shell input swipe $at $at 900; }
tap_page
check_or_abort "a tap on the page takes the bar away" eventually 4 bar_gone
tap_page
check "another tap brings it back" ui wait darkButton 4
tap_page; eventually 4 bar_gone
back 1
check_or_abort "and so does Back, without leaving" ui wait darkButton 4
tap_page; eventually 4 bar_gone; sleep 1
hold_word
check_or_abort "a long press selects the word and offers to copy it" eventually 4 is_selected
back 1
check_or_abort "Back ends the selection first" eventually 4 not_selected
check_or_abort "and stays in the full screen" eval 'on viewer.pdf.PdfViewerActivity && bar_gone'
hold_word
check_or_abort "the word can be selected again" eventually 4 is_selected
if [ "$(a shell getprop ro.build.version.sdk | tr -d '\r')" -ge 31 ]; then
    a shell input keycombination 113 31; sleep 1 # Ctrl+C
    back 1; ui wait darkButton 4 >/dev/null
    ui tap searchButton >/dev/null
    check_or_abort "the search opens" ui wait findEdit 4
    a shell input keyevent 279; # paste
    check_or_abort "the word that was held is copied" ui wait wonderful 4
else
    echo "SKIP copying (no key combinations before Android 12)"
    back 1; eventually 4 not_selected; back 1; ui wait darkButton 4 >/dev/null
    ui tap searchButton >/dev/null
    check_or_abort "the search opens" ui wait findEdit 4
    type_text wonderful
fi
check_or_abort "it is found on all three pages" ui wait "1/3" 6
if a shell dumpsys input_method | grep -q 'mInputShown=true'; then
    check "the search keyboard leaves room for the page" eval '! ui has pdfMoreButton'
    a shell input keyevent 4
    check "hiding the keyboard keeps the match" eval 'ui wait darkButton 4 && ui has "1/3"'
fi
ui tap findNextButton >/dev/null
check "the next one is on page 2" eval 'ui wait "2/3" 4 && ui wait "Seite 2 von 3|Page 2 of 3" 4'
ui tap findPreviousButton >/dev/null; ui wait "1/3" 4 >/dev/null
ui tap findPreviousButton >/dev/null
check "before the first one comes the last" eval 'ui wait "3/3" 4 && ui wait "Seite 3 von 3|Page 3 of 3" 4'
ui wait darkButton 2 >/dev/null; [ -z "$(a shell dumpsys input_method | grep -o 'mInputShown=true')" ] || back 1 # the keyboard
back 1
check_or_abort "Back ends the search before it leaves" eval 'eventually 4 eval "! ui has findEdit" && on viewer.pdf.PdfViewerActivity'
reader_menu() {
    ui tap "pdfMoreButton|pdf_more|Mehr|More" >/dev/null
    ui wait "$1" 4 >/dev/null && ui tap "$1" >/dev/null
}
if ui has pdfPageButton; then
    ui tap pdfPageButton >/dev/null
    ui wait "Inhalt|Contents" 4 >/dev/null && ui tap "Inhalt|Contents" >/dev/null
else
    reader_menu "Inhalt|Contents"
fi
# A title of the document stands between two signs that keep its reading direction to itself (String.undisguised).
check "the contents list the chapter" ui wait $'\xe2\x81\xa6Third chapter\xe2\x81\xa9' 4
mv_rotate
check "the contents stay open after rotation" ui wait $'\xe2\x81\xa6Third chapter\xe2\x81\xa9' 8
back 1
mv_unrotate
ui wait darkButton 5 >/dev/null
reader_menu "Fortlaufend|Continuous"
check "all pages lie below each other, still on page 3" ui wait "Seite 3 von 3|Page 3 of 3" 5
for _ in 1 2 3 4 5 6; do a shell input swipe $((W / 2)) $((H * 4 / 10)) $((W / 2)) $((H * 8 / 10)) 200; sleep 0.6; done
check "scrolling up reaches page 1" ui wait "Seite 1 von 3|Page 1 of 3" 5
reader_menu "Seitenweise|Page by page"
check "and back to one page at a time" ui wait "Seite 1 von 3|Page 1 of 3" 5
# The current mark moves between two blue labels. Sample the glyphs inside the frame.
blue_labels() {
    screenshot "$tmp/labels.png" || return 1
    python3 -I - "$tmp/labels.png" $(at_page 665 170) $(at_page 700 335) <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
x, bottom, other, top = map(int, sys.argv[2:])
for left in (x, other):
    label = im.crop((left, top, left + (other - x) // 2, bottom))
    if sum(b - r > 60 and b > g for r, g, b in label.getdata()) < 30:
        sys.exit(1)
PY
}
ui tap searchButton >/dev/null
check_or_abort "search again on the first page" ui wait findEdit 4
type_text E18
check_or_abort "two E18 matches" ui wait "1/2" 6
if a shell dumpsys input_method | grep -q 'mInputShown=true'; then back 1; fi
ui wait darkButton 4 >/dev/null
check "both E18 labels stay blue on white paper" eventually 5 blue_labels
ui tap darkButton >/dev/null
ui tap findNextButton >/dev/null
check "advance on dark paper" ui wait "2/2" 4
check "both labels stay blue on dark paper" eventually 5 blue_labels
ui tap darkButton >/dev/null
ui tap findCloseButton >/dev/null
ui wait darkButton 4 >/dev/null
tap_page; eventually 4 bar_gone; sleep 1
a shell input tap $(at_page 250)
check "a link leads to page 2 with a way back" ui wait "Zurück zu Seite 1|Back to page 1" 4
ui tap "Zurück zu Seite 1|Back to page 1" >/dev/null; sleep 1
a shell input tap $(at_page 110)
check "a web link asks first and names where it leads" eval 'ui wait "Diesen Link öffnen?|Open this link?" 4 && ui texts | grep -q "ordo.example"'
ui tap "Abbrechen|Cancel" >/dev/null
check "Cancel stays in the document" on viewer.pdf.PdfViewerActivity
back 1; ui wait darkButton 4 >/dev/null
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-locked.pdf 5 >/dev/null
ASKS="Passwort erforderlich|Password required"
ui tap e2e-locked.pdf >/dev/null
check_or_abort "a locked PDF asks for its password" ui wait "$ASKS" 8
type_text falsch; a shell input keyevent KEYCODE_ENTER
check_or_abort "a wrong one is refused and asked for again" ui wait "Falsches Passwort. Versuche es noch einmal.|Wrong password. Try again." 8
type_text geheim; a shell input keyevent KEYCODE_ENTER
check_or_abort "the right one opens it" ui wait "Seite 1 von 1|Page 1 of 1" 8
mv_rotate
check "after a rotation it is still open" ui wait "Seite 1 von 1|Page 1 of 1" 8
check "without asking again" eval '! ui has "$ASKS"'
mv_unrotate
ui tap "Schließen|Close|Nach oben|Navigate up|Zurück|Back" >/dev/null
ui wait e2e-locked.pdf 5 >/dev/null
ui tap e2e-locked.pdf >/dev/null
check "opened anew it asks again: the password was not kept" ui wait "$ASKS" 8
ime_off
ui tap "Abbrechen|Cancel" >/dev/null
check "Cancel closes it" wait_on filelist.FileListActivity 6
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-broken.pdf >/dev/null
check "a broken PDF still opens the viewer" wait_on viewer.pdf.PdfViewerActivity 8
check "which says that it cannot open it" ui wait errorText 6
check "and has no switch for dark pages" eval '! ui has darkButton'
check "and shows no page count" eval '! ui has "Seite 1 von 1|Page 1 of 1"'
back 1.5
check "Back returns to the folder list" on filelist.FileListActivity
finish
