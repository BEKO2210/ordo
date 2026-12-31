# Ordo PDF

Open **Ordo PDF** from the side menu. It has its own card in Recents. Use the tile picker to add its tile to Ordo’s home page. On first launch you can enable its icon or dismiss the offer. Later, Settings › Built-in apps lets you turn the icon on or off, pick its colour and choose which apps appear in the side menu. Both the tile and the icon start off.

The Continue reading card shows your page and progress. Tap it to pick up where you left off. Pins mark documents in All PDFs. Switch between grid and list using More or Settings. The initial view is a grid with page counts when previews are on and a list when previews are off. Pinned, Recent and Folders take you straight to those views. Search looks at file names. Press and hold a PDF to select several files. You can move, copy, share or delete them. Under More you can pin, unpin or move them to the vault. You can also hide files and rename several PDFs from the same folder together. You can undo a move to the trash.

Ordo PDF uses Android’s file index. It leaves out hidden files, trash and the vault. Before moving PDFs to the vault, Ordo shows how many you selected. The confirmation dialog uses the same screenshot protection as the window behind it. Moving a file into the vault removes its preview, reading position, history and pin from Ordo PDF.

A separate isolated service draws first-page previews. Ordo caches them only in memory and clears the cache under memory pressure. Oversized, locked and damaged PDFs keep the PDF icon. Previews start off on devices Android classifies as low on RAM.

On the home screen, More groups tools under Library, Appearance and Ordo PDF. Select files, sort them or switch between list and grid. Appearance shows the home screen in the selected colour and the current app icon. A check mark identifies the selected colour in the palette.

In Ordo PDF settings you can control previews and history and choose a colour for the library and reader. Choose the Ordo colour to follow the file manager. Turning history off clears saved reading positions too. In the reader, PDF home opens Ordo PDF and Open Ordo takes you to the file manager.

## Reading

The new reader places Back, the file name and the page count on one line. Long names keep their ending. TalkBack reads the full name. In the classic design the page count sits below the name. All open PDF windows follow the file when you rename or move it in Ordo. Moving it into the vault closes those windows.

Ordo ships PDFium for this, the PDF engine of Chrome, without JavaScript. Pages look the same on every Android version. Ordo draws pages in a separate process. Ordo measures memory use when this process starts. Pages drawn with more pixels can use more memory above that starting point, up to a fixed limit. If Ordo cannot set up the safeguards on your device, the document stays closed. An interruption may mean the file needed too much memory or time. If only one page fails, you can still turn to another page. Damaged PDFs show a message. If a PDF is password-protected, Ordo asks for the password and does not save it.

The bottom bar in the new design offers Page, Find, Dark and More. Page lets you jump to a page or open the contents if available. A line under Dark marks dark pages. Moving forward hides the bar. Scroll back or tap the page to restore it. With TalkBack or a hardware keyboard it stays visible as you read. The bottom bar hides while the on-screen keyboard is open. The Search key closes the keyboard and keeps the matches visible. More offers reading modes, page colours and full screen. You can also pin and share public local PDFs there. Tap the page or go back to leave full screen.

Press and hold a word to select text, and move the handles to change the selection within the page. Then copy it. Scanned pages without text say so. When you zoom in, the visible part is redrawn sharply, even on large plans. Links in the PDF lead to their page and back; before opening a web or email address, Ordo shows you where it leads and asks. “Find” shows how often a word occurs and jumps forward and back. Upper and lower case and accents make no difference. Highlights tint the background of each match according to the page colour. An outline identifies the current match on both light and dark pages.

Type Arabic, Hebrew and Persian words as usual. If the PDF supplies the letters of a word in reverse order, search uses their positions on the page. The highlight follows the matching letters.

If a page fails to load, tap “Retry” on that page. For documents longer than 65,000 pages, Ordo shows a notice and opens only the first 65,000. Search covers those pages. You can turn pages while Ordo searches. When you rotate the screen, the search resumes from the current match. If the drawing service repeatedly becomes unavailable, search stops and keeps the matches found so far.

When Ordo detects that an open file has changed or been replaced, it shows a notice, reloads the file and discards the selection, search and entered password. Detection depends on the information available from the storage provider. If you delete an open file, you may still be able to read it until you rotate the screen or reopen the document.

The contents stay open when you rotate the screen. Selection handles appear above the text at the bottom edge. You can scroll through the full web address before opening a link. For email links, Ordo passes on only the recipients shown.

As before, reading PDFs in the vault requires Android 8 or later. The limits still need [testing on devices](../../e2e/README.md#pdf-memory-check).
