# Quick access on the home screen

The **Quick access** section shows enabled **standard folders** (Settings → Storage → **Standard folders**) and
**bookmarks** (the same list as in the side menu).

- **Tap** opens the folder in the file list.
- **Long press** (or TalkBack’s “long press” action) opens a menu:
  - Bookmark: Open, Rename (same as in settings), **Remove from quick access**.
  - Standard folder: Open, **Remove from quick access** (turns the folder off on the **Standard folders** page).
- **Remove** does not delete the folder or its files. A snackbar with **Undo** puts the tile back in the same place with
  the same name; the side menu and home screen read the same settings. Removing a second tile shows that tile’s snackbar;
  when it ends, the first offer appears again.
- A standard folder that was turned off can always be switched on again under Settings → Storage → **Standard folders**.

Regression: `QuickAccessRemovalTest`, `HomeQuickAccessMenuTest`.