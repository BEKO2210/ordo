/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text.home

import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.attribute.FileTime
import java8.nio.file.spi.FileSystemProvider
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileSortOptions.By
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.home.HomeRepositoryLoadTest.FakeMedia
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.NewText
import me.zhanghai.android.files.viewer.text.TextDraft
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.text.TextOrigin
import me.zhanghai.android.files.viewer.text.TextPlace
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.TextViewStore
import me.zhanghai.android.files.viewer.text.nameOf
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TextLibraryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context get() = RuntimeEnvironment.getApplication()
    private var id = 0L

    @Before
    fun setUp() {
        useRobolectricApplication()
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
        TextPlaceStore(context).clear()
        TextDrafts.startAgain()
    }

    @After
    fun tearDown() = Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)

    private fun file(name: String, text: String = "x"): File =
        File(temp.root, name).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun row(file: File, mimeType: String? = null, modified: Long = ++id): Array<Any?> =
        arrayOf(++id, file.path, file.name, mimeType, file.length(), modified)

    @Test
    fun aNameTellsWhatKindOfTextItIs() {
        val kinds = mapOf(
            "a.txt" to TextKind.NOTES, "README.MD" to TextKind.NOTES, "a.kt" to TextKind.CODE, "a.json" to TextKind.CODE,
            "a.html" to TextKind.CODE, "a.csv" to TextKind.CODE, "a.log" to TextKind.CODE, "syslog.log.3" to TextKind.CODE,
            "a.pdf" to null, "a.docx" to null, "a.jpg" to null, "a.zip" to null, "Makefile" to null, "a" to null, "" to null
        )
        for ((name, kind) in kinds) assertEquals(name, kind, TextKind.of(name, null))
        for (name in listOf(
            "a.ics", "a.ical", "a.vcf", "a.eml", "a.srt", "a.vtt", "a.ass", "a.ssa", "a.nfo", "a.lst", "a.dic",
            "a.properties", ".gitignore", ".editorconfig", "a.ICALENDAR", "a.vcard", "a.vcs", "a.ifb"
        )) assertEquals(name, TextKind.CODE, TextKind.of(name, null))
        assertEquals(TextKind.CODE, TextKind.of("a.ts", "application/typescript"))
        assertNull("a film", TextKind.of("a.ts", "video/mp2ts"))
    }

    /** From the index, newest first; what is hidden or gone is not there. */
    @Test
    fun theTextsAreThoseOfTheIndexThatTheFileListShowsToo() {
        val old = file("a/old.txt")
        val new = file("b/new.kt")
        val hidden = file(".secret/c.txt")
        FakeMedia.rows = listOf(
            row(old, "text/plain", 5), row(new, null, 9), row(hidden, "text/plain", 10), row(File(temp.root, "gone.txt"), "text/plain", 11),
            row(file("p.jpg"), "image/jpeg", 12), row(File(temp.root, "folder.txt").apply { mkdir() }, null, 13)
        )
        assertEquals(listOf(new.path, old.path), TextLibrary.texts(context).map { it.path })
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        assertEquals(listOf(hidden.path, new.path, old.path), TextLibrary.texts(context).map { it.path })
    }

    /** What was hidden from the file list, itself or with its folder, is not named here either. */
    @Test
    fun whatIsHiddenFromTheListIsHiddenHereToo() {
        val (a, b, c) = Triple(file("a/a.txt"), file("b/tief/b.txt"), file("c.txt"))
        FakeMedia.rows = listOf(a, b, c).map { row(it, "text/plain") }
        val hidden = listOf(c, File(temp.root, "b")).map { Paths.get(it.path) }
        val done = java.util.concurrent.CountDownLatch(1)
        me.zhanghai.android.files.settings.HiddenFromView.add(hidden) { done.countDown() }
        me.zhanghai.android.files.testing.idleMainUntil { done.count == 0L }
        try {
            assertEquals(listOf(a.path), TextLibrary.texts(context).map { it.path })
            Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
            assertEquals(3, TextLibrary.texts(context).size)
        } finally {
            me.zhanghai.android.files.settings.HiddenFromView.remove(hidden)
        }
    }

    /** What Ordo itself puts beside pictures and for links is no text of anybody; one that was typed into and not saved stays in sight. */
    @Test
    fun ordosOwnFilesAreNoTexts() {
        val own = listOf("a.jpg.ordo-edit.json", "a.jpg.ordo-edit.json.bak", "b.jpg.ORDO-EDIT.JSON", "Ziel.ordolink", "ZIEL.ORDOLINK").map { file(it) }
        val texts = listOf("ordo-edit.json", "ordolink.txt", "a.json").map { file(it) }
        FakeMedia.rows = (own + texts).map { row(it, "text/plain") }
        assertEquals(texts.map { it.name }.toSet(), TextLibrary.texts(context).map { it.name }.toSet())
        for (file in own + texts) TextPlaceStore.leave(Paths.get(file.path), edited = true) { 1 }
        assertEquals(texts.map { it.name }.toSet(), TextLibrary.edited().map { it.name }.toSet())
        remember(own[0], "getippt")
        try {
            assertEquals(listOf(own[0].path), TextLibrary.drafts().map { it.path })
        } finally {
            forget(own[0])
        }
    }

    @Test
    fun onlyNamelessDraftsShowTheirFirstWords() {
        val folder = File(context.noBackupFilesDir, "text-drafts").apply { mkdirs() }
        File(folder, "one.draft").writeText("  First   day\nShopping")
        File(folder, "two.draft").writeText("Second day\n" + "more ".repeat(5000))
        TextDrafts.startAgain()
        val named = file("notes.txt")
        remember(named, "Private contents")
        try {
            val drafts = TextLibrary.drafts().associateBy { it.draft }
            assertEquals("First day Shopping", drafts.getValue("one").title)
            assertTrue(drafts.getValue("two").title.startsWith("Second day "))
            assertTrue(drafts.getValue("two").title.length <= 160)
            assertEquals(drafts.getValue("one").path, drafts.getValue("two").path)
            assertEquals("notes.txt", drafts.getValue(idOf(named)).title)
        } finally {
            TextDrafts.forget("one")
            TextDrafts.forget("two")
            forget(named)
        }
    }

    @Test
    fun thePreviewsKeepEveryDraftAndLeaveTheIndexSortable() {
        val files = listOf("a10.txt", "a2.txt", "z.kt").mapIndexed { i, name ->
            TextFile("/docs/$name", TextKind.of(name, null)!!, 3L - i, i.toLong())
        }
        val drafts = (1..5).map { TextFile(files[0].path, TextKind.NOTES, 0, 0, it, "draft$it") }
        val edited = (0..5).map { TextFile(if (it == 0) files[0].path else "/docs/$it.txt", TextKind.NOTES, 0, 0, it) }
        val library = TextHomeViewModel.Library(files, edited, drafts)
        fun rows(by: By = By.NAME, vararg expanded: Int) = buildRows(
            library, null, "", null, null, FileSortOptions(by, Order.ASCENDING, false), expanded.toSet()
        ).filterIsInstance<TextHomeRow.Text>().map { it.file }
        val first = drafts.take(4) + edited.drop(1).take(3)
        assertEquals(first + listOf(files[1], files[0], files[2]), rows())
        assertEquals(first + files.reversed(), rows(By.SIZE))
        assertEquals(first + listOf(files[2], files[1], files[0]), rows(By.TYPE))
        assertEquals(drafts + edited.drop(1).take(3) + files, rows(By.LAST_MODIFIED, R.string.text_editor_unsaved))
        assertEquals(drafts.take(4) + edited.drop(1) + files, rows(By.LAST_MODIFIED, R.string.text_home_edited))
    }

    @Test
    fun newListsHaveAnEmptyTaskAndNoChoiceReplacesAnExistingText() {
        val fs = me.zhanghai.android.files.filejob.NioTestFileSystem()
        for (kind in NewText.entries) {
            val file = File(temp.root, kind.name + kind.suffix)
            val path = fs.path(file)
            kind.createIfMissing(path)
            assertEquals(if (kind == NewText.LIST) "- [ ] " else "", file.readText())
            file.writeText("keep")
            kind.createIfMissing(path)
            assertEquals("keep", file.readText())
        }
    }

    @Test
    fun coversReadOnlyOnePrefixAndRejectBinaryOrMalformedText() {
        val input = ("x".repeat(4095) + "海" + "tail").byteInputStream()
        assertEquals(4095, TextPreviews.read(input)!!.length)
        assertEquals(6, input.available())
        assertNull(TextPreviews.read("binary\u0000data".byteInputStream()))
        assertNull(TextPreviews.read(byteArrayOf(0xc0.toByte(), 0xaf.toByte()).inputStream()))
        assertNull(TextPreviews.read(byteArrayOf(0xe2.toByte()).inputStream()))
        val note = TextPreviews.format("# Title\n- [x] **done**\n- [ ] next", TextKind.NOTES, 0xff115533.toInt()) as Spanned
        assertEquals("Title\n☑  done\n☐  next", note.toString())
        assertEquals(2, note.getSpans(0, note.length, StyleSpan::class.java).size)
        val code = TextPreviews.format("val x = 42", TextKind.CODE, 0xff115533.toInt()) as Spanned
        assertTrue(code.getSpans(0, code.length, ForegroundColorSpan::class.java).map { it.foregroundColor }.distinct().size > 1)
    }

    @Test
    fun draftPreviewsSurviveMissingOriginalsButNeverRevealHiddenOrVaultFiles() = runBlocking {
        val missing = file("note.md", "# saved")
        val hidden = file(".private/hidden.md")
        if (FileSystemProvider.installedProviders().none { it.scheme == "content" }) {
            FileSystemProvider.installProvider(ContentFileSystemProvider)
        }
        val vault = Paths.get(URI("content://${context.packageName}.vault/token"))
        try {
            Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
            remember(missing, "# current")
            remember(hidden, "hidden")
            TextDrafts.keep("vault") { TextDraft(TextOrigin(nameOf(vault), null, null, 0, null), "UTF-8", 1, "secret") }
            TextDrafts.drain()
            assertTrue(missing.delete())
            assertTrue(hidden.delete())
            val drafts = TextLibrary.drafts()
            assertTrue(drafts.none { it.draft == "vault" })
            assertNull(TextPreviews.load(drafts.single { it.path == hidden.path }, 0))
            val current = drafts.single { it.path == missing.path }
            assertEquals("current", TextPreviews.load(current, 0).toString())
            assertFalse(missing.isPublicText())
            assertTrue(missing.mkdirs())
            assertEquals("current", TextPreviews.load(current, 0).toString())
            forget(missing)
            assertNull(TextPreviews.load(current, 0))
        } finally {
            forget(missing)
            forget(hidden)
            TextDrafts.forget("vault")
        }
    }

    @Test
    fun onlyAVisiblePublicFileCanHaveACoverOrPin() = runBlocking {
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        val shown = file("shown.md", "saved")
        val hidden = file("private/hide.md", "hidden")
        val huge = file("huge.txt").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(1_048_577) } }
        val link = File(temp.root, "link.txt")
        java.nio.file.Files.createSymbolicLink(link.toPath(), shown.toPath())
        val excluded = listOf(link, hidden, file(".hidden/hidden.txt"), file("${Trash.DIRECTORY_NAME}/gone.txt"), file("gone.txt").apply { delete() })
        val folder = listOf(Paths.get(hidden.parent!!))
        me.zhanghai.android.files.settings.HiddenFromView.add(folder) {}
        me.zhanghai.android.files.testing.idleMainUntil { me.zhanghai.android.files.settings.HiddenFromView.contains(folder.single()) }
        val pins = TextPins()
        pins.clear()
        fun entry(file: File) = TextFile(file.path, TextKind.NOTES, file.length(), 1)
        try {
            for (file in excluded + huge) assertNull(file.name, TextPreviews.load(entry(file), 0xff0055aa.toInt()))
            pins.set((excluded + shown).map { it.path }, true) {}
            assertEquals(listOf(nameOf(Paths.get(shown.path))), pins.readAll().map { it.pathUri })
            assertEquals("saved", TextPreviews.load(entry(shown), 0xff0055aa.toInt()).toString())
            remember(shown, "# draft")
            val draft = TextLibrary.drafts().single { it.path == shown.path }
            assertEquals("draft", TextPreviews.load(draft, 0xff0055aa.toInt()).toString())
            forget(shown)
            assertNull(TextPreviews.load(draft, 0xff0055aa.toInt()))
            val path = Paths.get(shown.path)
            TextPlaceStore.leave(path, true) { 4 }
            FilePlaceStore.drain()
            assertTrue(shown.delete())
            DeletedFiles().use { it.vaulted(path, false) }
            assertTrue(pins.readAll().isEmpty())
            assertTrue(TextPlaceStore(context).readAll().isEmpty())
            assertTrue(TextLibrary.drafts().none { it.path == shown.path })
        } finally {
            me.zhanghai.android.files.settings.HiddenFromView.remove(folder)
            pins.clear()
            forget(shown)
        }
    }

    @Test
    fun continueUsesTheNewestEntryAndPinsStayFirstWhenSorting() {
        val draft = TextFile("/d/a.md", TextKind.NOTES, 0, 3, 5, "a")
        val recent = TextFile("/d/b.md", TextKind.NOTES, 1, 4, 8)
        val pinned = TextFile("/d/c.kt", TextKind.CODE, 1, 1)
        val library = TextHomeViewModel.Library(listOf(recent, pinned), listOf(recent), listOf(draft), setOf(pinned.path))
        val rows = buildRows(library, null, "", null, null, FileSortOptions(By.NAME, Order.ASCENDING, false), emptySet())
            .filterIsInstance<TextHomeRow.Text>()
        assertTrue(rows.first().resume)
        assertEquals(listOf(recent, draft, pinned, recent), rows.map { it.file })
    }

    @Test
    fun aSearchFindsNamesFirstAndThenWhatIsWritten() {
        val texts = listOf(file("a.txt", "nichts"), file("b.txt", "noch Mehl kaufen"), file("mehl.md", "leer"), file("c.bin.txt", "\u0000mehl"))
            .map { TextFile(it.path, TextKind.NOTES, it.length(), 1) }
        val told = mutableListOf<Pair<List<String>, Boolean>>()
        TextLibrary.search(texts, "MEHL") { found, isDone -> told += found.map { it.name } to isDone }
        assertEquals(listOf("mehl.md") to false, told.first())
        assertEquals(listOf("mehl.md", "b.txt") to true, told.last())
        Thread.currentThread().interrupt()
        assertTrue(runCatching { TextLibrary.search(texts, "mehl") { _, _ -> } }.exceptionOrNull() is InterruptedException)
    }

    @Test
    fun whatWasWrittenOnIsListedWithItsLineUntilItIsGoneOrForgotten() {
        val (one, two) = file("eins.txt") to file("zwei.txt")
        val hidden = file(".versteckt.txt")
        for ((file, line) in listOf(one to 4, two to 0, hidden to 1)) {
            TextPlaceStore.leave(Paths.get(file.path), edited = true) { line }
            Thread.sleep(2)
        }
        FilePlaceStore.drain()
        assertEquals(listOf("zwei.txt" to 0, "eins.txt" to 4), TextLibrary.edited().map { it.name to it.line })
        // Only read: the place moves, but nothing new is remembered.
        TextPlaceStore.leave(Paths.get(one.path), edited = false) { 7 }
        TextPlaceStore.leave(Paths.get(file("gelesen.txt").path), edited = false) { 3 }
        FilePlaceStore.drain()
        assertEquals(listOf("eins.txt" to 7, "zwei.txt" to 0), TextLibrary.edited().map { it.name to it.line })
        assertTrue(one.delete())
        assertEquals(listOf("zwei.txt"), TextLibrary.edited().map { it.name })
        try {
            Settings.TEXT_REMEMBER_EDITED.putValue(false)
            TextPlaceStore.leave(Paths.get(file("neu.txt").path), edited = true) { 3 }
            FilePlaceStore.drain()
            assertEquals(listOf("zwei.txt"), TextLibrary.edited().map { it.name })
        } finally {
            Settings.TEXT_REMEMBER_EDITED.putValue(true)
        }
    }

    /** Every character comes back, half of an emoji included, also for a file that is gone, and in a new process. */
    @Test
    fun aDraftStaysUntilItIsForgotten() {
        val path = Paths.get(File(temp.root, "weg.txt").path)
        fun keep(draft: TextDraft) = TextDrafts.keep("a-1") { draft }
        for (text in listOf("Zeile\r\n\ud83d Ende\ufeff", "\n{Zeile}\r\nEnde\ufeff ä \ud83d\ude00", "", "\ud83d")) {
            keep(TextDraft(TextOrigin(nameOf(path), "1:2", FileTime.fromMillis(1234) to 56, 56, "x".encodeUtf8()), "UTF-16LE", 3, text))
            repeat(2) {
                TextDrafts.read("a-1")!!.run {
                    assertEquals(listOf(text, "UTF-16LE", 3, FileTime.fromMillis(1234) to 56L, 56L, "x".encodeUtf8(), "1:2", nameOf(path)),
                        listOf(this.text, encoding, line, origin.stamp, origin.size, origin.digest, origin.node, origin.name))
                }
                TextDrafts.startAgain()
            }
        }
        assertEquals(listOf("a-1" to 3), TextLibrary.drafts().filter { it.path == path.toString() }.map { it.draft to it.line })
        keep(TextDraft(TextOrigin(nameOf(path), null, null, 0, null), "UTF-8", 0, "neu"))
        TextDrafts.startAgain()
        TextDrafts.read("a-1")!!.run { assertEquals(listOf("neu", null, null, null), listOf(this.text, origin.stamp, origin.digest, origin.node)) }
        TextDrafts.forget("a-1")
        assertNull(TextDrafts.read("a-1"))
        assertTrue(TextDrafts.holds(path).isEmpty() && TextLibrary.drafts().isEmpty())
    }

    private fun remember(file: File, text: String) {
        val path = Paths.get(file.path)
        TextPlaceStore.leave(path, edited = true) { 5 }
        val place = TextPlace(path)
        TextDrafts.keep(idOf(file)) { TextDraft(TextOrigin(place.name, place.node, null, place.size, place.digest), "UTF-8", 5, text) }
        FilePlaceStore.drain()
        TextDrafts.drain()
    }

    private fun idOf(file: File) = file.path.encodeUtf8().sha256().hex()

    private fun forget(file: File) = TextDrafts.forget(idOf(file))

    private fun remembered(): Pair<Map<String, String>, Set<String>> {
        FilePlaceStore.drain()
        return TextDrafts.list().associate { it.file.toString() to TextDrafts.read(it.id)!!.text } to
            TextPlaceStore(context).readAll().map { File(URI(it.pathUri)).path }.toSet()
    }

    /** Renamed, moved with its folder, into the trash and back, deleted for good. */
    @Test
    fun whatIsRememberedGoesWithTheFile() {
        val a = file("alt/tief/a.txt")
        val b = file("alt/b.txt")
        val other = file("alt-2/c.txt")
        for (file in listOf(a, b, other)) remember(file, file.name)
        TextViewStore.leave(nameOf(Paths.get(b.path)), "read")
        fun viewOf(file: File) = TextViewStore.viewOf(nameOf(Paths.get(file.path)))
        val before = remembered()
        fun path(name: String) = Paths.get(File(temp.root, name).path)
        fun move(source: java8.nio.file.Path, target: java8.nio.file.Path) {
            File(target.toString()).parentFile!!.mkdirs()
            assertTrue(File(source.toString()).renameTo(File(target.toString())))
            TextMemory.moved(source, target)
        }
        move(path("alt"), path("neu"))
        val moved = listOf("neu/tief/a.txt" to "a.txt", "neu/b.txt" to "b.txt", "alt-2/c.txt" to "c.txt")
            .associate { (name, text) -> File(temp.root, name).path to text }
        assertEquals(moved to moved.keys, remembered())
        assertEquals("read" to null, viewOf(File(temp.root, "neu/b.txt")) to viewOf(b))
        val trash = "${temp.root}/.OrdoTrash/files/1-neu"
        move(path("neu"), Paths.get(trash))
        assertEquals("nothing in the trash is listed", listOf("c.txt"), TextLibrary.drafts().map { it.name })
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        assertEquals("also with hidden files", listOf("c.txt"), TextLibrary.drafts().map { it.name })
        move(Paths.get(trash), path("alt"))
        assertEquals(before, remembered())
        // What was typed was not in the file that was deleted.
        TextMemory.deleted(path("alt"))
        assertEquals(before.first to setOf(other.path), remembered())
    }

    /** A file that replaces another one brings its text along; the unsaved text of the replaced one is not thrown away for it. */
    @Test
    fun noUnsavedTextIsLostWhenAFileReplacesAnother() {
        val (a, b) = file("a.txt") to file("b.txt", "anders")
        remember(a, "von a")
        remember(b, "von b")
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        assertEquals(listOf(b.path to "von a", b.path to "von b"),
            TextDrafts.find(Paths.get(b.path)).map { it.file.toString() to TextDrafts.read(it.id)!!.text }.sortedBy { it.second })
    }

    /** By its number or its content a file may be the one that was written on: a reason to ask before the vault, and no more when it is opened. */
    @Test
    fun aFileThatLooksTheSameIsOnlyAskedAbout() {
        val file = file("a.txt", "geheim")
        val copy = file("copy.txt", "geheim")
        val other = file("o.txt", "anders")
        remember(file, "neu")
        fun isHeld(file: File) = TextDrafts.holds(Paths.get(file.path)).isNotEmpty()
        fun isFound(file: File) = TextDrafts.find(Paths.get(file.path)).isNotEmpty()
        assertEquals("a copy beside it", true to false, isHeld(copy) to isFound(copy))
        assertEquals(emptySet<String>(), TextDrafts.holds(Paths.get(copy.path), setOf(idOf(file))))
        val renamed = File(temp.root, "b.txt")
        assertTrue(file.renameTo(renamed))
        for (file in listOf(renamed, copy)) assertEquals(true to true, isHeld(file) to isFound(file))
        assertFalse(isHeld(other) || isFound(other))
        forget(file)
        assertFalse(isHeld(renamed))
    }

    /** One pass over the index, however many other files it names; the number goes into the report, the bound is generous. */
    @Test
    fun aFullPhoneIsReadInOnePass() {
        val texts = (0 until 2000).map { file("t$it.txt", "Zeile\n".repeat(200)) }
        val photo = file("p.jpg")
        FakeMedia.rows = texts.map { row(it, "text/plain") } + List(48_000) { row(photo, "image/jpeg") }
        var start = System.nanoTime()
        val found = TextLibrary.texts(context)
        val listed = (System.nanoTime() - start) / 1_000_000
        assertEquals(2000, found.size)
        start = System.nanoTime()
        TextLibrary.search(found, "gibt es nicht") { _, _ -> }
        println("TextLibrary: 50000 rows, 2000 texts in $listed ms; searched in ${(System.nanoTime() - start) / 1_000_000} ms")
        assertTrue("$listed ms", listed < 10_000)
    }
}
