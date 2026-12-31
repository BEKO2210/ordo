# Undo in storage analysis

“Select extra copies” skips the first copy in each group and files in `Android/media`.
The confirmation shows the kept copy first, then the selected files with their locations for up to three groups.
It counts further groups and lists every file to be permanently deleted. Mixed selections show the destination on each row.
After a single deletion, the message names the verified remaining copy and its location. For several it gives the count.

If only the status change time (ctime) changes during a full read and the digest matches, Ordo retries up to five times.
One complete read must have matching file stamps before and after it. This also applies to Undo.
Ordo logs failed recreation attempts without file names.

Undo restores the files moved to the trash. For a permanently deleted duplicate, Ordo can recreate
the contents if the kept copy is unchanged and the old name is free. The new file may have different
metadata. Entries removed from playlists and other lists stay removed.

Analysis skips picture edit files and their backups, including numbered backups such as
`.ordo-edit.json.bak.1` and `.ordo-edit-<UUID>.bak.1`, even when the picture is missing.

When Ordo cannot read a filename without losing information, it cannot safely restore the file to its old path. Rename it before moving it to the trash. Permanent deletion and emptying the trash use the original filename bytes on local storage. A different file whose name looks the same stays untouched.

If Ordo closes before showing the result, cleanup may already be complete. Check the folders and trash.
Cleanup can continue even without space for a reminder at the next start. Undo is unavailable after a restart.
Files in the trash can still be restored there.
