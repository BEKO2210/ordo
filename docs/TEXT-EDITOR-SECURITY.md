# Text editor: external files

`TextEditorActivity` is exported so another app can offer a text document to Ordo. An external
launch accepts only one of these targets:

- the exact `content://` URI of a provider that does not belong to Ordo; reads and saves continue
  through `ContentResolver` and therefore require the caller's URI grant;
- a canonical `file://` path below a currently mounted `StorageManager` volume, except paths below
  `Android/data`, `Android/obb`, or `Android/media` (case-insensitive).

The editor rejects every Ordo provider authority, every other URI scheme, relative or dot-segment
paths, failed canonicalisation, and paths outside shared storage. For an accepted filesystem path,
the editor validates the target of its open file descriptor before each read and save.

Ordo's own file-list, archive cache, vault, edit, open-as-text, and background-notification flows use
the non-exported `TextEditorInternalActivity` trampoline. That boundary keeps internal virtual and
private paths working without making them acceptable to another app.
