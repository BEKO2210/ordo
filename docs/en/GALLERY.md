<sub>[Deutsch](../GALLERY.md) · [English](../en/GALLERY.md) · [简体中文](../zh-CN/GALLERY.md) · [繁體中文](../zh-TW/GALLERY.md)</sub>

# Image gallery

**More** opens **Library**, **Appearance** and **Ordo Images**, in that order. Picture cards let you start with the timeline, albums or the last tab you used and choose the size of timeline pictures. The chronological order stays the same. **Appearance** offers colour and icon. The colour initially follows Ordo. A custom colour applies to the gallery and viewer controls. The pictures and editor stay unchanged. **Settings** and **Open Ordo** come last.

In the viewer, **More** groups the available tools for editing and copying or pasting settings under **Tools**. **File** contains Details, Share and Delete. **Open** lets you show the file in its folder when Ordo knows the path. For vault images, the sheet offers only **Details**.

The **Images** tile on the home screen opens a dedicated gallery with **Timeline** and **Albums** sections. It reads images from the shared MediaStore view for all mounted storage, shows the newest first, and loads thumbnails using Ordo's existing Coil configuration. Saved image-editing recipes are applied to thumbnails; edited images carry the accessible **Edited** icon in the timeline. Without a local file resolution (for example, a content URI without a MediaStore file path), the thumbnail remains unchanged. While a thumbnail loads, the tile remains a quiet surface; if loading fails (missing, unreadable, or damaged file), the same rounded tile shows a centered `broken_image` icon in `onSurfaceVariant`, with the TalkBack hint **Preview unavailable**, and no file-name text in the tile.

Moving a picture to the vault closes every viewer that contains it, even if you rotate the device during the move. This also applies if you renamed the picture in Details or the file list and then changed its name back.

If you open another picture under the old name right after a rename, its new window stays open when you move the original to the vault. If you rename the second picture and move it to the vault, its window closes. An older window may still show the original or reload the second picture under the old name. Ordo closes that window in either case.

## Timeline

- `DATE_TAKEN` is authoritative. If the value is absent or `0`, the gallery uses `DATE_MODIFIED * 1000`.
- Day boundaries follow the device's current time zone.
- Today and yesterday have short headings. The following 30 days are grouped by day with weekday and date; older images appear under month headings.
- Ordering is descending by the determined time. For equal times, MediaStore order remains stable.

The column count follows the available width. When dragged, the existing fast-scroll bar shows the month of the visible section. An image opens the built-in image viewer; its swipe list has the same order. As in the normal file list, the list passed to the viewer is limited to a window of 200 images around the selected image, so Android's size limit for Activity data is not exceeded.

## Albums

Every image folder reported by MediaStore is an album. Its identity consists of `BUCKET_ID`, storage, and—from Android 10—`RELATIVE_PATH`; folders with the same name at different paths therefore remain separate. A card shows the newest image, folder name, and image count. Camera/DCIM comes first, then Screenshots, followed by the other albums ordered by the time of their newest image. An album uses the same dated view as the timeline. The viewer swipes only through images in that album.

The home screen additionally shows a **Screenshots** tile if `DCIM/Screenshots` or `Pictures/Screenshots` exists. It opens the first folder found; `DCIM/Screenshots` takes precedence.

## In the new design

With **Settings > Appearance > Design > New** the images of the timeline reach from edge to edge: the first image of a day is large (2 × 2 fields), the others fill the columns beside and below it, and every row is full. Two images stand as an equal pair, a single one gets the row for itself. The heading names the day, the date and the number of images and stays at the top until the next day pushes it away. **Timeline | Albums** floats below the images; on wide screens it stands in the title bar. Albums are cards with the name and the number of images on the picture; only the first one is large, Camera or otherwise the newest.

**More** › **Select** starts a selection without a long press. The title bar then shows **Select all**, and the **X** on the left ends it. Below are **Share**, **Show in folder** (for one image), **Paste settings** (with a copied recipe) and, at the end, **Delete**.

**Memories** stands above “Today” when there are images from this day in earlier years: one card per year, a tap opens its images in the image viewer. Only `DATE_TAKEN` counts; screenshots are left out.

The image viewer shows the image on black, above it the day and time it was taken instead of the file name (which is under **Details**), below it **Edit**, **Share**, **Details** and **Delete** and a film strip of the neighbouring images. The film strip is there only for files on the device and not in a phone's landscape orientation; a tap hides everything. The classic design keeps its even grid and the file name.

## Search

Search in the toolbar filters by part of the file name, ignoring case and accents. Recognized dates are instead evaluated as a local range in the device's current time zone:

- Day: `10.12.2026`, `10. Dezember`, `heute`, `gestern`, and the English words
- Month: `Dezember 2026` or `12/2026`
- Year: `2025`
- Range: `1.12.–10.12.2026`

German and English month names are recognized; numeric forms work regardless of language. Invalid dates remain a normal name search. Results appear in the same dated view and also form the viewer's swipe list.

## Multiple selection

A long press on an image starts selection. In the gallery, the file list's shared action bar shows **Share**, **Delete**, **Paste settings** (only with a copied recipe), and **Cancel**, in that order. The labeled buttons use the existing style with a minimum height of 64 dp and complete TalkBack labels. Paste settings may use two lines. Only what the grid shows is selected: a search keeps only its matches selected, and switching to the albums ends the selection. Rotating keeps it.

Sharing uses the file list's sharing helper: one image with `ACTION_SEND`, multiple images with `ACTION_SEND_MULTIPLE`, each with all selected originals, `ClipData`, explicit read permission, and the Android chooser. Local files receive Ordo provider URIs; images without a file path are shared through their MediaStore URI.

Delete asks for confirmation as in the file list and runs through `FileJobService.delete`. With the recycle bin enabled, suitable local files go to Ordo's recycle bin. `TrashUndo` offers **Undo**; a visible selection bar is used as the Snackbar anchor. After confirmation, the selection is empty. Deletions in progress are immediately hidden from the grid, date groups, and albums. On completion, data is read again so skipped or failed deletions reappear. Restores also trigger a refresh; stale read results from before the job ended are discarded.

Without a local file path, Delete uses the same content path as the image viewer. Such images cannot be moved to Ordo's recycle bin: the confirmation explicitly states the number of images that will be permanently deleted and that this cannot be undone. For a mixed selection, it names the recycle-bin and permanent subsets separately; the local images remain recoverable. Missing deletion permissions are reported through the existing FileJob error dialogs. Permanent deletion is also explicitly confirmed when the recycle bin is disabled. The setting for the additional **Delete permanently** action is honored for selections that are fully eligible for the recycle bin.

The manual regression test is in [e2e/gallery-selection-review.md](../../e2e/gallery-selection-review.md).

## Formats

The gallery and file list use the same Coil loader. For HEIC/HEIF, AVIF, and JPEG XL, it inspects file contents rather than only the extension or MIME type. Android's platform decoder remains the first path; the native fallback is used only if a small sample cannot be decoded. The image viewer does not send these formats to the tile decoder, which does not support them, and limits fallback decoding to 4,096 pixels per edge.

For these formats the fallback decoder checks for cancellation between reads and before native decoding. A native call already in progress may still run to completion.

## Refresh and access

While the gallery is visible, it observes MediaStore Images. Many notifications during copying or deletion are combined using the same throttled refresh as on the home screen. Without storage access, the familiar permission action appears instead of the gallery. **More** › **Show as list** continues to open the existing image file list.

The interface uses the shared theme attributes and inset helpers. It therefore follows light, dark, and black modes, as well as both the Material Components and Material 3 theme families.

## Settings

The gallery’s menu opens the page of Ordo Images under **Settings** (`settings_pictures.xml`), as in Ordo Music and Ordo Video. The
search in Ordo’s settings finds every one of its rows.

- **Start with** the timeline (default), the albums or **As you left it** applies to every way into the gallery: home-screen icon, side menu and the **Images** tile. In the new design Back leads to that section first and then out; with “As you left it” it leaves at once, otherwise the section shown last would never be the albums. Opening one particular picture shows that picture.
- **Size of the pictures:** “Normal” is the number of columns the width asks for; “Small” has a third more, “Large” a third fewer (phone: 4, 3 or 2). Only the arrangement changes, the place in the timeline stays.
- **Hidden albums:** “Hide albums” shows every album with its cover and number of pictures; ticked ones are missing from the timeline, the memories and the album list. Without access, the dialog shows the same message and access action as the gallery and loads after access is granted without reopening. Saved hidden albums remain listed even without access. The page says how many there are and lists them, one tap shows one again, even while its folder is empty or its SD card is out. The gallery’s search still finds their pictures. Only Ordo Images remembers it (`GALLERY_HIDDEN_ALBUMS`, `gallery/GallerySettings.kt`): file manager, search, storage analysis and backup do not read it, and the files stay as they are. It is no protection against prying eyes; the vault is for that.
- **Exported copies:** format, size and “Remove location and camera details” are the same settings as in the export dialog (`IMAGE_EXPORT_*`): what is chosen here is preselected there, and what you choose there is shown here afterwards.
