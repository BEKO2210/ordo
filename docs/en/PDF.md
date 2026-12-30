# Reading PDFs in Ordo

The file list shows a PDF icon. Automatic previews are off for now because drawing even a small file can use a lot of memory. Tap the file to read it.

Ordo ships PDFium for this, the PDF engine of Chrome, without JavaScript. Pages look the same on every Android version. Ordo draws pages in a separate process. Ordo measures memory use when this process starts. Pages drawn with more pixels can use more memory above that starting point, up to a fixed limit. If Ordo cannot set up the safeguards on your device, the document stays closed. An interruption may mean the file needed too much memory or time. If only one page fails, you can still turn to another page. Damaged or password-protected PDFs show the usual message. There is no password entry field.

Tap the page to hide the bar; tap again or go back to bring it back. Press and hold a word to select text, and move the handles to change the selection within the page. Then copy it. Scanned pages without text say so. “Find” shows how often a word occurs and jumps forward and back. Upper and lower case and accents make no difference.

For its own files, Ordo remembers failures separately from your reading position to prevent another automatic preview. A change in size or modification time counts as a new file. Tapping the file tries again. Vault files, temporary archive copies and files from other apps leave no such marker.

As before, reading PDFs in the vault requires Android 8 or later. The limits still need [testing on devices](../../e2e/README.md#pdf-memory-check).
