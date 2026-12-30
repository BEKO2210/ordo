# Ordo Text as an app of its own

Ordo Text shows every text on the device and opens each on a card of its own. They are always the normal files; Ordo keeps no collection of its own. How the
editor itself works is described in [TEXT-EDITOR-SECURITY.md](../TEXT-EDITOR-SECURITY.md).

**Ways in:** its own icon (Settings › “Built-in apps”, eight colours, off by default), the side menu and the “Ordo Text” tile on the home screen (hidden by
default). Built like Ordo Images: `launcher.TextAlias` and seven colours, target `viewer.text.home.TextLauncherActivity`, not exported.

**First page, from top to bottom:**

- **Not saved:** texts whose editor was left without saving, also when their card was swiped away. A tap brings them back with their line, a long press offers
  “Discard”. If several windows have written into the same file, each text stands there by itself; none replaces or deletes that of another. If the file has changed
  since, or if it is not certain which file a text belongs to, Ordo asks; both stay. Text is also kept while one writes: three seconds after the last letter, at the latest
  about every 15 seconds.
- **Last edited:** up to eight texts that were written on, with the line one was in. It can be switched off in Ordo Text’s settings; that clears the list.
- **All texts**, newest first, by notes, code and data, logs, or by folder.

The search looks at the names first, then into the texts (`ContentSearch`, the same as in the file list, files up to 20 MB). The plus asks for folder and name in
Ordo’s file list; a file that exists is only opened, never replaced.

**Where the list comes from:** the index that Android keeps anyway (MediaStore), read in one pass as for the home screen (`HomeRepository.loadFiles`). Ordo does not
walk through all folders again for it. It is read in the background.

**No traces:** “Last edited” names no files in the vault, no hidden ones, none of other apps, and none on servers or in archives (`mayRemember`). Unsaved text is kept of
every file outside the vault, without a time limit, until it is saved or thrown away. When a file moves into the vault, its entry goes; if there
is unsaved text that is or could be its own, Ordo asks first and leads to the text. Renaming, moving, the trash and restoring in Ordo take both along, open windows too. Deleting for good deletes the entry; the unsaved text stays under “Not saved”. What the file list does not show, Ordo Text does not show either
(`TextLibrary.isShown`).

**Size:** Ordo Text opens and saves texts of up to 1 MB and warns before that. A larger one is not cut off but stays under “Not saved”.

**Several texts:** each text opened from Ordo Text has its own card in the overview of apps; the same text comes back to its card. Back leads to the first page of Ordo
Text, “Home” in the menu to Ordo.

**Tests:** `TextLibraryTest`, `UnsavedTextTest`, `TextHomeLookTest`, `TextEditorPageTest`, `BuiltInAppTest`; device: `e2e/text-app.sh`, `e2e/launcher-icons.sh`.
