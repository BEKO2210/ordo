# Ordo Text as an app of its own

Ordo Text shows every text on the device and opens each on a card of its own. They are always the normal files; Ordo keeps no collection of its own. How the
editor itself works is described in [TEXT-EDITOR-SECURITY.md](../TEXT-EDITOR-SECURITY.md).

**Ways in:** its own icon (Settings › “Built-in apps”, eight colours, off by default), the side menu and the “Ordo Text” tile on the home screen (hidden by
default). Built like Ordo Images: `launcher.TextAlias` and seven colours, target `viewer.text.home.TextLauncherActivity`, not exported.

On first launch you can enable the icon directly or dismiss the offer. Later you can use the switch under Settings › Built-in apps.

The file list recognises the same text extensions as Ordo Text, including `.kt`, `.csv` and `.log.3`. Your choice under “Open with other apps” takes precedence. Ordo still distinguishes local `.ts` videos from TypeScript files.

When you tap a web page (`.html`, `.htm`, `.xhtml`) in the file list, Android opens the browser or asks you to pick an app. If no other app can open the file, Ordo Text shows the source. You can also view the source by choosing Ordo Text via “Open with” or opening the file directly in Ordo Text.

“Code” also includes emails (`.eml`), subtitles, configuration files, calendars (`.ics`, `.ical`) and contacts (`.vcf`). For calendars and contacts, the file list lets Android pick the app. You can select Ordo Text via “Open with”.

An update keeps explicitly enabled line numbers and wrapping when Ordo can distinguish that choice from the previous defaults. Renaming a file on an SD card preserves the view and line. The vault recognises text by name and type just like the file list. Ordo asks for confirmation before offering a choice of other apps. If a replacement is pending, Ordo moves clearly identified backups into the vault as separate files. If ownership is unclear, the move stops.

In Classic, “Save” appears below the disk icon or on its own with large fonts. In both cases the button lines up with the other toolbar controls. For editable files, both designs show “Saved” or “Not saved” under the name. In the new design, the status can wrap to a second line when space beside “Save” is tight. The two equal halves of the “Text | Formatted” switch sit below the title on phones and beside it on tablets. The switch stays visible while reading. With motion reduced or off, the selection changes instantly.

**First page, from top to bottom:**

“All”, “Notes”, “Code” and “Folders” stay in one row below the title as you scroll. “Code” includes data files and logs.

“Continue writing” shows the most recent draft or edited text with its name, line and date. Tap to return to the saved line. A label marks unsaved changes. Other drafts and recent edits appear below. “Show all” expands a section.

Use “More” to switch between grid and list, select files or change the sort order. Long press a file to pin or share it. A pin marks pinned files. Appearance lets you choose the colour, icon and paper. The selected paper colour appears by name next to the samples. On first launch you can add Ordo Text to the home screen.
“All texts” shows the file count and can be sorted by name, last modified date, type or size in either direction.

Cards show headings, bold text and tasks or coloured code. For visible cards Ordo reads up to 4 KiB in the background. Hidden files, trash and vault files have no preview. Continue writing and Not saved use the draft for the preview even if the original is missing or unreadable. An icon appears when no preview is available. Moving a file to the vault clears its cover, pin and history entry.

“New” offers a note, list or code file. Lists start with an empty Markdown task. New hides when you scroll down and reappears when you scroll up. With TalkBack it stays visible. There is room for it below the last card.

In the editor, “More” shows the available views and writing options. Under “Appearance”, a sample page updates as you change text size, line spacing and paper. In the File group, choose Edit for encoding and reload. Under Open, “Text home” leads to Ordo Text and “Open Ordo” to Ordo. In the new design, line navigation and search are on the bottom bar. The formatting bar takes their place while you type. Once you make a change, Save appears next to the file name.

Ordo Text uses Ordo’s design and colour. Choose a separate colour in Ordo Text’s settings or select “Same as Ordo” to reset it.
The colour also applies to the caret, selection and “Text | Formatted” switch.

- **Not saved:** texts whose editor was left without saving, also when their card was swiped away. A tap brings them back with their line, a long press offers
  “Discard”. If several windows have written into the same file, each text stands there by itself; none replaces or deletes that of another. If the file has changed
  since, or if it is not certain which file a text belongs to, Ordo asks; both stay. Text is also kept while one writes: three seconds after the last letter, at the latest
  about every 15 seconds.
- **Last edited:** up to eight texts that were written on, with the line one was in. It can be switched off in Ordo Text’s settings; that clears the list.
- **All texts**, newest first, by notes, code or folder. Ordo’s own files that go with others (`*.ordo-edit.json`, `*.ordolink`) are not listed here, but in the file
  list they are.

The search looks at the names first, then into the texts (`ContentSearch`, the same as in the file list, files up to 20 MB). The plus asks for folder and name in
Ordo’s file list; a file that exists is only opened, never replaced.

**The editor, by the kind of file** (`TextEditorKind`):

- **Notes, Markdown, plain text:** no line numbers, lines wrap, and the text begins on the line of the title.
- **Code, JSON, XML, YAML, CSV, logs:** letters of one width; a line stays a line and is moved sideways, while the numbers stay on the left. The text begins outside of the back
  gesture. Fine vertical lines show the indent, and Enter indents as the language does. A tab is as wide as the file says to other editors (`vim: ts=8`, `tab-width: 2`), else 4 characters.
- Ordo remembers numbers, wrapping and text size for notes and for code apart from each other. What was turned off before they were parted stays off for both. Two fingers, “Larger” and “Smaller”
  under “More”, or the menu change the size.
- **“Text | Formatted”** stands on top for files with a second view: Markdown as it reads, JSON and XML indented and coloured, CSV and TSV as a table. “Formatted” never changes the file; only a
  task ticked in Markdown is a change like one that was typed. JSON and XML with mistakes are shown as they are. Of a table the first 2,000 rows are shown there. If there are too many cells or indentation would make the preview too large, Ordo shows the source text. Ordo remembers for each file what was
  open last. A new Markdown file of more than 1,500 characters opens as “Formatted”: a text that long is mostly tapped to be read. Short notes, code and data open as text.
- **Below,** while one writes, there is a fixed bar of at most five places, each a sign with its word (on large screens also undo and redo). “More” opens all the others in a panel above it.
- **A red wavy line and a red point beside the line number:** the way it is written cannot be right there. A tap says what is missing. Ordo checks JSON, XML and, only for brackets without their
  other half, Java, JavaScript, Python, Go and CSS, after a pause of a second and up to 300,000 characters. It checks how a file is written, not whether a program works. Of the other languages it says
  nothing: there the check took single correct files for wrong.

**Where the list comes from:** the index that Android keeps anyway (MediaStore), read in one pass as for the home screen (`HomeRepository.loadFiles`). Ordo does not
walk through all folders again for it. It is read in the background.

**No traces:** “Last edited” and the remembered view name no files in the vault, no hidden ones, none of other apps, and none on servers or in archives (`mayRemember`). Unsaved text is kept of
every file outside the vault, without a time limit, until it is saved or thrown away. When a file moves into the vault, its entry goes; if there
is unsaved text that is or could be its own, Ordo asks first and leads to the text. Renaming, moving, the trash and restoring in Ordo take both along, open windows too. Deleting for good deletes the entry; the unsaved text stays under “Not saved”. What the file list does not show, Ordo Text does not show either
(`TextLibrary.isShown`).

**Size:** You can edit and save files up to 1 MB. Ordo warns you as you approach the limit. A draft that grows beyond it stays intact under “Not saved”.
Larger files up to 16 MB open for reading. Scroll through the text, select and copy text in the visible section or use **Find** to move between matches throughout the file. With history enabled, Ordo remembers your position in visible local files.

**Several texts:** each text opened from Ordo Text has its own card in the overview of apps; the same text comes back to its card. Back leads to the first page of Ordo
Text. “Text home” in the editor leads there too. “Open Ordo” takes you to Ordo from both the editor and the first page of Ordo Text.

**Tests:** `TextLibraryTest`, `UnsavedTextTest`, `TextHomeLookTest`, `TextEditorPageTest`, `BuiltInAppTest`; device: `e2e/text-app.sh`, `e2e/launcher-icons.sh`.
