# Rename several files

Select the files and choose **More → Rename**. In Ordo PDF, select PDFs from the same folder. Both designs open the same sheet.

- **Name + number** follows the order on screen. Enter `TV Show S04E`, start at 1 and use two digits to get `TV Show S04E01.mkv` and `TV Show S04E02.mkv`. Put the number first or last and type any separator you want. An existing `{n}` sets the position of the number.
- **Change extension** accepts `md` or `.md`. The contents stay the same. Folders keep their names.
- **Add text** inserts text before the name, after it or both. The extension stays at the end.
- **Replace text** searches the name before the extension. Leave the second field empty to remove matches. You can turn on case matching.

## Before you confirm

Scroll through the preview. Scroll sideways to read long names. Adjacent image recipes and matching subtitles follow their files in separate preview rows without taking a number. The button counts only changed items. Tap **Show issues** to jump to the first conflict. Empty, long, invalid, taken and duplicate names or ambiguous matches prevent confirmation.

## Safety and availability

On directly writable local storage from Android 11, Ordo rechecks the group before starting. To handle swaps and chains, it first moves files to unused temporary names in the same folder. The storage must support renaming without overwriting. Ordo restores the original names on cancellation. If the process stops, a journal helps recover the names on the next start. Reconnect any removed card first. If another app takes an original name during recovery, Ordo keeps both files by adding a suffix such as ` (2)`.

Open documents and players follow the new names. Ordo updates entries in its music and video playlists. It leaves symbolic links and playlists included in the rename unchanged.

**Undo** applies to the whole group. If an old name is taken or a file has changed, Ordo stops. On writable servers, with document providers and on Android 7 to 10, the original numbering option uses individual jobs without group undo. Batch renaming excludes archives and the vault.
