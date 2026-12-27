#!/bin/bash
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
# farm: timeout=600
# PDF viewer, WRITES: creates /storage/emulated/0/ordo-e2e-pdf with a three-page PDF (three black-on-white pages made by
# Pillow on the host) and a file that only calls itself a PDF, and removes it again. A tap in the folder list opens the
# viewer with the file name as the title and "Page 1 of 3"; the page really renders (most of the screen is white paper);
# a sideways swipe goes to page 2, page 3 and, past the end, stays on 3; swiping back returns to page 1. A tap on the page
# line asks for a page: 9 is refused with the range, 3 typed over it goes there, and 1 goes back. The toolbar's back arrow
# ends the viewer and the folder list is back. Left on page 3, the PDF opens there again and says so; "From the beginning"
# goes to page 1, and left there it opens at page 1. "Dark" in the bar turns the paper black, also after opening again, and
# a second tap turns it white; the switch is left off. The broken file shows the error text and no page count.
. "$(dirname "$0")/lib.sh" "$@"
DIR=/storage/emulated/0/ordo-e2e-pdf
tmp=$(mktemp -d)
trap 'a shell am force-stop "$PKG"; a shell "rm -rf $DIR"; rm -rf "$tmp"' EXIT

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
open(f"{root}/e2e-broken.pdf", "wb").write(b"%PDF-1.4\nthis is not a pdf\n")
PY
a shell "rm -rf $DIR; mkdir -p $DIR"
for f in e2e-pages.pdf e2e-broken.pdf; do push_checked "$tmp/$f" "$DIR/$f" || { echo "ABORT: push failed"; exit 3; }; done

wake; grant; a logcat -b crash -c
a shell am force-stop "$PKG"
# The middle of the screen is mostly white where a page is shown: the pager's own grey would not pass. Only the middle
# fifth of the width counts: in landscape an upright page fits the height and covers a third of the width (A15).
white_share() { paper white; }
dark_share() { paper dark; }
paper() {
    screenshot "$tmp/s.png" || return 1
    python3 -I - "$tmp/s.png" "$1" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("L")
w, h = im.size
box = im.crop((w * 2 // 5, h // 5, w * 3 // 5, h * 4 // 5))
pixels = list(box.getdata())
match = (lambda p: p > 235) if sys.argv[2] == "white" else (lambda p: p < 20)
sys.exit(0 if sum(1 for p in pixels if match(p)) / len(pixels) > 0.4 else 1)
PY
}
swipe_page() {
    a shell input swipe $((W * ${1} / 10)) $((H / 2)) $((W * ${2} / 10)) $((H / 2)) 300; sleep 1.3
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
check "the page is drawn (white paper on most of the screen)" eventually 6 white_share
swipe_page 8 2
check "a swipe to the left shows page 2" ui wait "Seite 2 von 3|Page 2 of 3" 5
swipe_page 8 2
check "and page 3" ui wait "Seite 3 von 3|Page 3 of 3" 5
swipe_page 8 2
check "past the last page it stays on page 3" ui has "Seite 3 von 3|Page 3 of 3"
swipe_page 2 8
swipe_page 2 8
check "swiping back returns to page 1" ui wait "Seite 1 von 3|Page 1 of 3" 5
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
ui tap "Schließen|Close" >/dev/null
check "the toolbar's back arrow ends the viewer" eval 'wait_on filelist.FileListActivity 6'
check "and the folder list is back" ui wait e2e-broken.pdf 5
ui tap e2e-pages.pdf >/dev/null
check "a PDF left on page 1 opens there" ui wait "Seite 1 von 3|Page 1 of 3" 6
check "without a word about it" eval '! ui has "Weiter auf Seite 1|Continues on page 1"'
swipe_page 8 2
swipe_page 8 2
ui tap "Schließen|Close" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-pages.pdf >/dev/null
check "left on page 3 it opens there" ui wait "Seite 3 von 3|Page 3 of 3" 6
check "and says so" ui wait "Weiter auf Seite 3|Continues on page 3" 4
ui tap "Von vorn|From the beginning" >/dev/null
check "its button goes to page 1" ui wait "Seite 1 von 3|Page 1 of 3" 5
ui tap darkButton >/dev/null
check "the switch in the bar turns the paper dark" eventually 6 dark_share
ui tap "Schließen|Close" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-pages.pdf >/dev/null
check "opened again it is still dark" eventually 8 dark_share
ui tap darkButton >/dev/null
check "a second tap makes it white again" eventually 6 white_share
ui tap "Schließen|Close" >/dev/null
ui wait e2e-broken.pdf 5 >/dev/null
ui tap e2e-broken.pdf >/dev/null
check "a broken PDF still opens the viewer" wait_on viewer.pdf.PdfViewerActivity 8
check "which says that it cannot open it" ui wait errorText 6
check "and has no switch for dark pages" eval '! ui has darkButton'
check "and shows no page count" eval '! ui has "Seite 1 von 1|Page 1 of 1"'
back 1.5
check "Back returns to the folder list" on filelist.FileListActivity
finish
