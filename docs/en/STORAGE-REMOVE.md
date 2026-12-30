# Removing a storage (#620)

A storage you added yourself (FTP, SFTP, SMB, WebDAV, a folder through Android, Android/data and Android/obb) can be removed in three places:

- **Settings → Storage:** ⋮ in its row, then **Remove**. Tapping the row still opens the edit screen, the handle moves it.
- **Side menu:** long press the entry, then **Remove**. TalkBack names the action “More options”.
- **Edit screen:** the **Remove** button.

Root and internal storage belong to the device: their menu offers **Hide** or **Show** instead of Remove. The home screen shows only drives of the device, no servers.

**Question and Undo:** Ordo asks first and says that nothing is deleted on the server. Then **Undo** is offered for 6 seconds, also after turning the device; it ends when you leave the page. Undo puts the entry back in the same place with its sign-in details.

**What goes with it:** the address and the sign-in details leave the saved settings (`StoragesSettingLiveData`). Access to a folder is given back to Android once Undo is over, because it cannot be taken back. Open connections are closed.

**What stays:** bookmarks, shortcuts and running jobs on that server. They say “This server is no longer in Ordo. Add it again to open it.”

**Tests:** `StorageRemovalTest`, `ConnectionPoolTest`, `FileJobMessagesTest`; on device: `e2e/storage-remove.sh`.
