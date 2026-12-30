# Hide from list (#616)

In a normal file list (not an archive, trash, vault, category or AI result) you can **hide** a folder or file from the menu or multi-selection. Ordo does not change anything on disk: no rename, move or delete.

Paths are stored per storage volume in a list capped at 5,000 entries (`HiddenFromView`, same `_path` preferences file as folder colours). Rename and move inside Ordo update the entry; delete removes it. When the list is full, Ordo tells you and hides nothing further. If something **outside** Ordo recreates the same path, it stays hidden until you **Show in list again** with “Show hidden files” turned on.

**Filter:** Like dot files, hiding applies only in the file list and name search, not in storage analysis, backup or AI commands.

**“Show hidden files”:** Hidden entries appear faded; **Show in list again** brings them back. The “hidden items” count and an empty folder behave like folders that contain only dot files.

**Tests:** `HiddenFromViewMapTest`, `FileListHiddenFromViewTest`, existing list/trash tests; on device: `e2e/hide-items.sh`.