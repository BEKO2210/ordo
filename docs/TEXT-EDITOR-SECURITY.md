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
that descriptor, then read at most 1 MiB + 1 byte from it. A save opens the parent directory with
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
  - One draft is one file in `text-drafts` in the app's own folder that no backup takes along: a line with the file's name, device and number, time, size and SHA-256 of what
    was read, encoding and line, then the text as it is, with its line endings and byte order mark. It is written beside the old one, synced, and renamed over it. The
    saved state of a window has only the draft's name, never text.
  - A draft belongs to the window it was typed in. Only that window writes it, and saving or discarding there removes that draft and no other. A window that takes over a draft gives
    it a name of its own, so two never write the same one.
  - It is shown by itself only when the file still holds exactly what it was typed into, or cannot be read at all. Otherwise, or when there are several, Ordo asks; whatever the answer,
    nothing is deleted. A draft that does not say what its file held (from Ordo 1.4.0) is asked about, and again before it replaces anything.
  - A draft that could not be written does not count as kept: it is said at once and when one comes back, the last good one stays, and the next time it is tried again.
  - Renaming, moving, the trash, restoring and the undo of a command go through one place (`TextMemory`), which takes open windows, drafts, "Last edited" and recovery copies along, in
    the order of the file operations. If the process ends in between, or another app moves the file, the draft finds it by device and number or by size and SHA-256. A draft whose file is
    nowhere stands under "Not saved" with its last name. In the trash it is not listed; deleted for good, it goes too.
  - Drafts have no end of their own. None is part of an Android backup or a move to a new phone (`data_extraction_rules.xml`).
- **The vault** takes no file while text of it would stay outside: unsaved text in a window or a draft, under whatever name it knows the file, and large text left by Ordo 1.4.0, of which
  nobody knows any more whose it is (then only for texts up to 1 MB, which that editor could open). That is checked before the copy and again once the move has begun, from when on no draft is written
  any more. The message says why and leads to the text. With the file go its entry in "Last edited", its window and its card in the overview, whose name is taken away first; the first page of Ordo Text
  reads its lists anew, and an open preview drops its pictures and asks for them again. The copy that a cut-off save left behind (`in-place-writes`) goes into the vault as a file of its own
  before the file itself does. What Ordo cannot reach: a small text in the saved state of a window of Ordo 1.4.0 that has not been opened since the update; Android drops it with the next restart.
- "Last edited" names no file in the vault, no hidden one, none on a server or in an archive, and none that another app handed over (`mayRemember`).
- "Save as" replaces only what was agreed to: the file as the list showed it, or none. Anything else under that name is asked about while the name is reserved, as for any save.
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

**Markdown preview** (`src/preview.js`). A Markdown file may come from anyone, HTML in it included.

- marked makes HTML of it, which is parsed in a document without a window: nothing in it runs or loads. From there only a fixed list of elements and
  attributes is made anew, node by node and never again as HTML. Scripts, styles, frames, forms, SVG and MathML go with all that is in them; no event
  handler, style, id or class of the file stays.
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
