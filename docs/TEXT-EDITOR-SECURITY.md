# Ordo Text: security

What Ordo Text is and shows: [ORDO-TEXT.md](ORDO-TEXT.md).

How Ordo's text editor keeps a file's text intact and other people's text harmless. First which files it opens for other apps, then
[the page it writes on](#the-page).

## External files

`TextEditorActivity` is exported so another app can offer a text document to Ordo. An external
launch accepts only one of these targets:

- a `content://` URI of a provider that does not belong to Ordo, only when the launching intent
  carries `FLAG_GRANT_READ_URI_PERMISSION` for it (the system lets a caller attach that flag only
  for a URI it may grant itself, so a persisted URI permission of Ordo is no reason to refuse). The editor can save to it only when the intent also carries
  `FLAG_GRANT_WRITE_URI_PERMISSION`; otherwise it opens read-only and shows no save action.
  Documents of `com.android.externalstorage.documents` below `Android/data`, `Android/obb` or
  `Android/media` are refused;
- a canonical `file://` path below a currently mounted (`MEDIA_MOUNTED` or `MEDIA_MOUNTED_READ_ONLY`)
  `StorageManager` volume, except paths below `Android/data`, `Android/obb`, or `Android/media`
  (case-insensitive) and the trash (`.OrdoTrash`). Paths with `//` or NUL are refused. Such a path
  always opens read-only: the caller proved no access to it.

The editor rejects every provider authority declared by Ordo's manifest (read from `PackageManager`
at run time) and every authority equal to or starting with `<package>.`, every other URI scheme,
relative or dot-segment paths, failed canonicalisation, and paths outside shared storage. URIs with
unencoded spaces or brackets in the path are quoted first; the authority is never loosened.

When saving an opened text, Ordo reserves the target name before comparing the loaded timestamp,
size and content digest where available. This also catches a save completed by another editor
window. Ordo releases the name before asking to replace a changed file. After confirmation it
reserves the name again and checks the version that prompted the question. A provider or another
app can still change the file between the last check and the write.

For an accepted filesystem path, reads open the file once and validate the `/proc/self/fd` target of
that descriptor, then read at most 16 MiB + 1 byte from it. A save opens the parent directory with
`O_RDONLY|O_DIRECTORY|O_NOFOLLOW` and validates its `/proc/self/fd` target. It then creates a
randomly named temporary file in that directory with `O_CREAT|O_EXCL|O_WRONLY|O_NOFOLLOW` through
`/proc/self/fd/<directory>/`, validates that descriptor, writes and syncs through the same
descriptor, and renames it over the target relative to the directory descriptor. The saved file is
opened with `O_NOFOLLOW` and validated again. `android.system.Os` offers no `renameat`; the rename
uses the `/proc/self/fd/<directory>/` path, which the kernel resolves through the pinned directory.
What remains: the directory itself could be renamed by another app with write access to the same
volume between validation and use; the checks cover its location at validation time only.

Ordo's own file-list, archive cache, vault, edit, open-as-text, and background-notification flows use
the non-exported `TextEditorInternalActivity` trampoline (also offered as an initial intent of the
chooser, so picking Ordo's editor there keeps working). That boundary keeps internal virtual and
private paths working without making them acceptable to another app.

## The page

The writing surface is CodeMirror 6 in a WebView (`viewer/text/TextEditorPage.kt`, source in `utils/text-editor`, built page in
`app/src/main/assets/text-editor`). The bars, the menu, the dialogs, reading and saving are Ordo's own.

**The text stays in the app.** The plain field (`textEdit`) is hidden and holds the text; draft, rotation, process death, encoding
and the check for a file changed elsewhere work on it as they do without a page.

- Opening: the page gets the text and sends it back. It is shown only if both are equal, character by character.
- Writing: the page reports each change at once as offsets and text of the file itself, with the new length. A change that does
  not fit has the whole text read again.
- Saving: the page sends all it shows. Exactly this text is saved, in the encoding chosen. If the page does not answer within 5 seconds,
  nothing is written; the plain field takes over with the last text reported.
- Line endings: CodeMirror counts every line break as one character. `utils/text-editor/src/endings.js` remembers breaks that
  are written differently from most in the file, also through undo. New lines get the ending most of the file has. The test edits
  1500 random texts with mixed endings and compares after every step, also with what is read when the file is opened again: a
  `\r` that comes to stand right before a `\n` is written `\r\n` as long as they touch, or two breaks would become one.
- A byte order mark is kept in front of the text and never shown, so it cannot be deleted by accident. UTF-16 and UTF-32 keep byte
  order and mark (`ByteForm`); bytes that no way of writing brings back are asked about like lost characters.
- Before anything that could leave text behind (back, home, reload, another encoding, the vault), the page is asked for all it
  shows. CodeMirror handles some Android keys one frame late: the page finishes them before it answers, also out of sight.
- When the phone is turned, the old page tells its last letters before the new one is opened. When the app goes to the background, the
  page is asked at once, and what it tells goes into the draft. What remains: letters that are still on their way when Android ends the process within these few
  milliseconds.
- Unsaved text outlives its window as a **draft** (`TextDrafts`, tests: `UnsavedTextTest`).
  - One draft is one file in `text-drafts` in the app's own folder that no backup takes along: a line with the file's address, device and number, time, size and SHA-256 of what
    was read, encoding and line, then the text as it is, with its line endings and byte order mark. It is written beside the old one, synced, and renamed over it. The
    saved state of a window has only the draft's name and the time, never text.
  - It is written three seconds after the last letter, every 15 seconds while there is no pause, and when the window is left. Where writing takes long the distance grows with it (ten times
    the last duration). What is typed since then is lost if the process ends at once.
  - A draft belongs to one window at a time. Only that window writes it, and only that window deletes it: after its own save was reported as done, or on "Discard". "Not saved" on the first page can discard a
    draft that no open window has. Nothing else deletes one, not a file that holds the same, not deleting the file, not "Reload" without its question.
  - It is shown by itself only by the window that had it, or as the only one at a file of exactly the same address, and in both cases only when the file holds exactly what it was typed into. A window whose
    own file cannot be read shows it, too: there is nothing it would hide. In every other case Ordo asks, with the line it was left at, date and time, and where it was typed if that was somewhere
    else. Copies, renamed files and reused numbers look like the right file; that is a reason to ask, never to act.
  - While a draft is taken over, the window takes no letters. The draft keeps its name; what was typed before becomes a draft of its own.
  - Kept means on the disk. What could not be written is said at once and when one comes back, and is tried again. After the end of the process an older version is shown as what it is.
  - Renaming, moving, the trash, restoring and the undo of a command go through one place (`TextMemory`), which takes open windows, drafts, "Last edited" and recovery copies along, in
    the order of the file operations. If the process ends in between, or another app moves the file, the draft stays under "Not saved" with its last name; if nothing lies there any more, Ordo asks at a file
    with the same number or content. In the trash it is not listed; once the file is deleted for good it is, for what was typed was not in it.
  - Drafts have no end of their own. None is part of an Android backup or a move to a new phone (`data_extraction_rules.xml`).
- **From Ordo 1.4.0:** text in the saved state of a window becomes a draft when the window comes back, and stays in the state until it is on the disk; with a full disk it is shown all the same. Large texts, which lay in
  the cache without the name of their file, are listed under "Not saved".
- **The vault** asks before it takes a file whose text may stay outside. Here Ordo guesses, towards caution: a window or a draft with the same address, number or content, one of another app or a server with the same file
  name or content, and text of which nobody knows any more whose it is, for every file but pictures, films and music; also when the drafts cannot be read or deleted. One text at a time is shown, with its line, name and place and how many more there
  are: one can look at it or say that it belongs elsewhere, for this file or for all; that says nothing of the others. No move is refused for ever. That is checked before the copy and again once the move has begun, from when on no draft of the file is written any more until it ends, also by cancelling. With the file go its entry in
  "Last edited", its window and its card in the overview, whose name is taken away first; the first page of Ordo Text reads its lists anew (what was typed into the search stays), and a preview drops its pictures and asks for them again.
  The copy that a cut-off save left behind (`in-place-writes`) goes into the vault as a file of its own before the file itself does.
  - What Ordo cannot reach: a small text in the saved state of a window of Ordo 1.4.0 that has not been opened since the update; a card of a window that has ended and whose file was renamed since (it holds
    no text, but the old name); a recovery copy whose record could not be rewritten when the file was renamed, of which a notification tells; what Android keeps of a WebView's pictures or as a picture of a card.
- "Last edited" names no file in the vault, no hidden one, none on a server or in an archive, and none that another app handed over (`mayRemember`).
- "Save as" replaces only what was agreed to: the file as it was when the question was on the screen, with its content, or none. Anything else under that name is asked about while the name is reserved, as for any save, and so
  is every file over 1 MB, whose content is not compared.
- **A limit that stays:** the content is compared once more right before the file is replaced. Another app that writes in the moment after that, and leaves time and size of the file as they were, is not noticed: Android has no
  call that compares and replaces in one step.
- **Known limits,** all of them rare (review of 30.12.2026):
  - "Save as" over an existing file: what the file holds is read when the question comes up. If another app writes before that reading is done, and keeps size and time, it is not noticed.
  - The vault does not ask about a draft of an empty file, or of one that has changed since, that was opened under a foreign address without a file name; nor about text of Ordo 1.4.0 without a name when its file ends
    like a picture, film or song by now; nor does it notice that the cache with such texts cannot be read.
  - An empty draft of the builds of 29. and 30.12.2026, which were never published, is not taken over.
  - What is typed on into an open window while its file lies in the trash is kept under the file's old name. If the file comes back under another one, the draft stays under "Not saved" with the old name.
  - A hidden file right at the root of a foreign storage ("primary:.name") is listed.
  - A draft that cannot be read just while the page is built anew may leave the page locked until the text is opened again; that has not been seen.
- Editing and saving stop at 1 MiB (1,048,576 bytes in the chosen encoding). Ordo warns at nine tenths of that size and keeps an oversized edit as a draft.
- Above 1 MiB and up to 16 MiB the reader decodes the stream in bounded blocks on a worker. It keeps those blocks in memory and lays out visible rows. Literal search crosses block boundaries and stores match positions in a bit set. Only an offset goes into saved state. Local reading positions follow the view history rules. The reader sends no content to a WebView, draft or write job.
- Messages carry the number of the opening: what was typed into a text that has been replaced since does not count.
- The plain field is used instead when there is no WebView, when it is older than Chromium 80, when the page does not open within 10 seconds,
  or when its process ends. Text from the vault always uses it, so that it goes into no other process.

**The page reaches nothing.** A `WebViewAssetLoader` serves `index.html` and `editor.js`, the preview below gets pictures, every other address gets a 403.
(Android does not ask for its own `file:///android_asset/` and `blob:` addresses; the policy below blocks those.) A file dropped on the
page is refused. Network loads are blocked, file and content access, DOM storage and location are off, navigation is refused. The content security policy
is `default-src 'none'; script-src 'self'; img-src 'self'` and a nonce per page for styles. App and page talk over one `WebMessagePort`; there is no
JavaScript interface. The app checks type, offsets and length of each message. The file's text reaches CodeMirror as data, never as HTML.

**Colours.** The name of the file tells the language (`src/languages.js`). Only the grammars of CodeMirror's language packages are used, each set up on
its first use: they colour, indent and match brackets, and write nothing by themselves but the closing bracket. Reading a text for its colours is cut
into slices, so that a key in a file of 1 MB waits no longer than that; `test/page.html` measures it. The colours come from the app (`CodeColors.kt`),
at least 4.5:1 on the paper and on a match; `CodeColorsTest` and `TextEditorBarsLookTest` check that. A grammar that breaks on a hostile file gives up its
colours, not the text; the simple grammars and Markdown leave lines over 10,000 characters without colours (`languages.test.js` opens such files in every
language). The keyboard corrects words only in notes and
Markdown, never in a file with a language of its own.

**Marks for mistakes** (`src/checks.js`, `@codemirror/lint`). They tell of the way a file is written, never whether the program works, and a correct file must have none. JSON is asked of
`JSON.parse`, XML of its tags. The grammars that colour a language are too simple for some correct lines, so in Java, JavaScript, Python, Go and CSS only a bracket without its other half
counts, and in all other languages nothing is said: there some of up to 800 real files each had a false mark (30.12.2026; `checks.test.js`).

**Formatted view** (`src/preview.js`, `src/formatted.js`). It shows Markdown as it reads, JSON and XML with their indents, CSV and TSV as a table, and never changes the file. JSON, XML and the cells of a table are only
put in as text, never read as HTML; the values keep the very signs they have in the file. Indentation is limited to 4,000,000 characters of output and the table preview to 50,000 cells. Beyond either limit the preview shows the source as text.
The XML check searches from the most recent opening tag and stops after 20 errors. A Markdown file may come from anyone, HTML in it included.

- marked makes HTML of it, which is parsed in a document without a window: nothing in it runs or loads. From there only a fixed list of elements and
  attributes is made anew, node by node and never again as HTML. Scripts, styles, frames, forms, SVG and MathML go with all that is in them; no event
  handler, style, id or class of the file stays. The class of a block of code only names the language it is coloured in.
- The result stands in a frame of its own with `sandbox="allow-same-origin"` and without `allow-scripts`, under the same policy.
- Pictures: only a relative name without `..`, only for a file of the phone itself, never for one of another app. The app opens it, then looks where the opened
  file truly lies (`/proc/self/fd`): that must be the folder of the text or below it, so a link leads nowhere else (`TextEditorPictures.kt`). At most 32 MB,
  64 million pixels, and something the phone reads as a PNG, JPEG, GIF, WebP, BMP or AVIF. Any other picture is shown as its description, and nothing is
  asked of the network.
- Links: only `http`, `https`, `mailto` and places in the same text. A tap tells the app the address, the app asks first and names the host it truly leads to,
  apart from the rest of the address; a host with letters beyond ASCII also by the name the network knows (`xn--…`, by the rules browsers use, UTS 46). The
  address opened is put together from that host. One with something before an `@` is not opened, for it looks like the host. An address with signs that are not
  seen, turn text around or are spaces, or with a `\`, is neither shown nor opened, in the page and again in the app; that is said. Nothing is followed by
  itself.
- A tap on a task changes one character of the text, and only if the preview was made of the text as it is now, has as many tasks, and this one is as it was shown. It is a
  change like one that was typed: it is reported, can be undone and has to be saved.
- The text stays open behind the preview, with its cursor and what can be undone.

`test/page.html` opens a hostile file; `TextEditorPageTest` asks for pictures outside of the folder and for links of other kinds.

Every opening makes a new editor, so that the buffer of Android's keyboard never belongs to the text before.

`TextEditorPageTest` plays a page that lies, breaks or falls silent. `utils/text-editor/check.sh` rebuilds the page from locked
packages (`npm ci --ignore-scripts`) and compares it with the one in the repository; building Ordo needs neither Node nor network for it.
