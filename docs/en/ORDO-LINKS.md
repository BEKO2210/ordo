# Links to folders and files (`.ordolink`)

“+” › **Link** makes a small file that opens another folder or file when tapped in Ordo (#617). You pick the target by browsing: a file with a tap, a folder with the bar below. Android does not allow real symbolic links on shared storage, so other apps only see a small text file. “Create shortcut” in a file’s menu is something else: an icon on the home screen.

- Copy, move, delete, share, archives, backup, search and storage analysis treat the link as the file it is, never its target.
- A linked folder opens as a screen of its own; Back leads to the folder of the link.
- If the target is missing or the server does not answer, Ordo says so; for links on this device you can choose a new target. Only a file that is still an intact link is replaced.
- Recent files and storage analysis also follow links. On Android 8 and later, pinned shortcuts check the target just as the file list does. Other apps cannot follow links through Ordo.
- Links are only made in this device’s file system, not on servers, in shared document folders or in archives. They may lead to servers you have set up.

**Known limit:** If another app changes the link while you choose a new target, Ordo stops and leaves the file alone. On cards and USB drives with FAT or exFAT it cannot tell when the new file has the same size and the same modification time; it is replaced then.

**Format:** UTF-8 text of at most 4 KiB: first line `ordo-link 1`, second line the address of the target (`file:///…` or a server’s address, without a password). Ordo does not interpret `.lnk`, `.url` or `.desktop`.

**Security:** A link may come from a stranger. Before Ordo reads anything at the target it checks it (`OrdoLink.isAllowed`): never Ordo’s own files, `/proc`, `/sys`, `/dev`, the trash, `Android/data|obb|media`, the vault, other apps’ documents, web or app addresses, and no path parts `.` or `..`; an archive only where its file would be allowed; a server only when protocol, address, port, user and mode are exactly those of one you have set up. If the target would go to another app or the installer, Ordo first names the file and its place and asks; the other app may then only read it. What Ordo shows itself opens without a question. Ordo follows links to links at most eight times.

**Tests:** `OrdoLinkTest`, `FileListFragmentTest`, `ContentSearchTest`, `StorageAnalysisTest`; device: `e2e/link-files.sh`.
