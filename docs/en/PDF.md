# Reading PDFs in Ordo

The title bar shows the file name above the page numbers. Long names are shortened with an ellipsis. All open PDF windows follow the file when you rename or move it in Ordo. Moving it into the vault closes those windows.

The file list shows a PDF icon. Automatic previews are off for now because drawing even a small file can use a lot of memory. Tap the file to read it.

Ordo ships PDFium for this, the PDF engine of Chrome, without JavaScript. Pages look the same on every Android version. Ordo draws pages in a separate process. Ordo measures memory use when this process starts. Pages drawn with more pixels can use more memory above that starting point, up to a fixed limit. If Ordo cannot set up the safeguards on your device, the document stays closed. An interruption may mean the file needed too much memory or time. If only one page fails, you can still turn to another page. Damaged PDFs show a message. If a PDF is password-protected, Ordo asks for the password and does not save it.

Tap the page to hide the bar; tap again or go back to bring it back. Press and hold a word to select text, and move the handles to change the selection within the page. Then copy it. Scanned pages without text say so. In the menu you can switch to continuous scrolling and open the contents, if the PDF has any. When you zoom in, the visible part is redrawn sharply, even on large plans. Links in the PDF lead to their page and back; before opening a web or email address, Ordo shows you where it leads and asks. “Find” shows how often a word occurs and jumps forward and back. Upper and lower case and accents make no difference.

If a page fails to load, tap “Retry” on that page. For documents longer than 65,000 pages, Ordo shows a notice and opens only the first 65,000. Search covers those pages. You can turn pages while Ordo searches. When you rotate the screen, the search resumes from the current match. If the drawing service repeatedly becomes unavailable, search stops and keeps the matches found so far.

When Ordo detects that an open file has changed or been replaced, it shows a notice, reloads the file and discards the selection, search and entered password. Detection depends on the information available from the storage provider. If you delete an open file, you may still be able to read it until you rotate the screen or reopen the document.

The contents stay open when you rotate the screen. Selection handles appear above the text at the bottom edge. You can scroll through the full web address before opening a link. For email links, Ordo passes on only the recipients shown.

As before, reading PDFs in the vault requires Android 8 or later. The limits still need [testing on devices](../../e2e/README.md#pdf-memory-check).
