/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text.home

import java.io.File
import java.net.URI
import java8.nio.file.Paths
import me.zhanghai.android.files.home.HomeRepositoryLoadTest.FakeMedia
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextDraft
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import okio.ByteString.Companion.toByteString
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
        TextDrafts.list().forEach { TextDrafts.forget(it.file) }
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
            "a.html" to TextKind.CODE, "a.csv" to TextKind.CODE, "a.log" to TextKind.LOGS, "syslog.log.3" to TextKind.LOGS,
            "a.pdf" to null, "a.docx" to null, "a.jpg" to null, "a.zip" to null, "Makefile" to null, "a" to null, "" to null
        )
        for ((name, kind) in kinds) assertEquals(name, kind, TextKind.of(name, null))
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
            TextPlaceStore.leave(Paths.get(file.path), line, edited = true)
            Thread.sleep(2)
        }
        FilePlaceStore.drain()
        assertEquals(listOf("zwei.txt" to 0, "eins.txt" to 4), TextLibrary.edited().map { it.name to it.line })
        // Only read: the place moves, but nothing new is remembered.
        TextPlaceStore.leave(Paths.get(one.path), 7, edited = false)
        TextPlaceStore.leave(Paths.get(file("gelesen.txt").path), 3, edited = false)
        FilePlaceStore.drain()
        assertEquals(listOf("eins.txt" to 7, "zwei.txt" to 0), TextLibrary.edited().map { it.name to it.line })
        assertTrue(one.delete())
        assertEquals(listOf("zwei.txt"), TextLibrary.edited().map { it.name })
        try {
            Settings.TEXT_REMEMBER_EDITED.putValue(false)
            TextPlaceStore.leave(Paths.get(file("neu.txt").path), 3, edited = true)
            FilePlaceStore.drain()
            assertEquals(listOf("zwei.txt"), TextLibrary.edited().map { it.name })
        } finally {
            Settings.TEXT_REMEMBER_EDITED.putValue(true)
        }
    }

    /** Every character comes back, half of an emoji included, also for a file that is gone. */
    @Test
    fun aDraftStaysUntilItIsForgotten() {
        val path = Paths.get(File(temp.root, "weg.txt").path)
        val text = "Zeile\r\n\ud83d Ende\ufeff"
        TextDrafts.keep(path, TextDraft(text, "UTF-16LE", 3, 1234L, 56L, byteArrayOf(1, -2)))
        TextDrafts.read(path)!!.run {
            assertEquals(listOf(text, "UTF-16LE", 3, 1234L, 56L, listOf<Byte>(1, -2)),
                listOf(this.text, encoding, line, stampMillis, stampSize, digest!!.toList()))
        }
        assertEquals(listOf(true to 3), TextLibrary.drafts().filter { it.path == path.toString() }.map { it.isDraft to it.line })
        TextDrafts.keep(path, TextDraft("neu", "UTF-8", 0, null, 0, null))
        TextDrafts.read(path)!!.run { assertEquals(listOf("neu", null, null), listOf(this.text, stampMillis, digest)) }
        TextDrafts.forget(path)
        assertNull(TextDrafts.read(path))
        assertTrue(!TextDrafts.holds(path) && TextLibrary.drafts().none { it.path == path.toString() })
    }

    private fun remember(file: File, text: String) {
        val path = Paths.get(file.path)
        TextPlaceStore.leave(path, 5, edited = true)
        val bytes = file.readBytes()
        TextDrafts.keep(path, TextDraft(text, "UTF-8", 5, file.lastModified(), bytes.size.toLong(), bytes.toByteString().sha256().toByteArray()))
        FilePlaceStore.drain()
        TextDrafts.drain()
    }

    private fun remembered(): Pair<Map<String, String>, Set<String>> {
        FilePlaceStore.drain()
        return TextDrafts.list().associate { it.file.toString() to TextDrafts.read(it.file)!!.text } to
            TextPlaceStore(context).readAll().map { File(URI(it.pathUri)).path }.toSet()
    }

    /** Renamed, moved with its folder, into the trash and back, deleted for good. */
    @Test
    fun whatIsRememberedGoesWithTheFile() {
        val a = file("alt/tief/a.txt")
        val b = file("alt/b.txt")
        val other = file("alt-2/c.txt")
        for (file in listOf(a, b, other)) remember(file, file.name)
        val before = remembered()
        fun path(name: String) = Paths.get(File(temp.root, name).path)
        TextMemory.moved(path("alt"), path("neu"))
        val moved = listOf("neu/tief/a.txt" to "a.txt", "neu/b.txt" to "b.txt", "alt-2/c.txt" to "c.txt")
            .associate { (name, text) -> File(temp.root, name).path to text }
        assertEquals(moved to moved.keys, remembered())
        val trash = "${temp.root}/.OrdoTrash/files/1-neu"
        TextMemory.moved(path("neu"), Paths.get(trash))
        assertEquals("nothing in the trash is listed", listOf("c.txt"), TextLibrary.drafts().map { it.name })
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        assertEquals("also with hidden files", listOf("c.txt"), TextLibrary.drafts().map { it.name })
        TextMemory.moved(Paths.get(trash), path("alt"))
        assertEquals(before, remembered())
        TextMemory.deleted(path("alt"))
        assertEquals(mapOf(other.path to "c.txt") to setOf(other.path), remembered())
        TextMemory.deleted(path("alt-2/c.txt"))
        assertEquals(emptyMap<String, String>() to emptySet<String>(), remembered())
    }

    /** A file that replaces another one brings its text along; the unsaved text of the replaced one is not thrown away for it. */
    @Test
    fun noUnsavedTextIsLostWhenAFileReplacesAnother() {
        val (a, b) = file("a.txt") to file("b.txt", "anders")
        remember(a, "von a")
        remember(b, "von b")
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        assertEquals(setOf("von a", "von b"), remembered().first.values.toSet())
        listOf(a, b).forEach { TextDrafts.forget(Paths.get(it.path)) }
    }

    /** Renamed by another app, the file is still known by what it is; another file with the same text is not taken for it. */
    @Test
    fun aFileRenamedOutsideOfOrdoStillHasItsUnsavedText() {
        val file = file("a.txt", "geheim")
        val copy = file("copy.txt", "geheim")
        val other = file("o.txt", "anders")
        remember(file, "neu")
        assertFalse(TextDrafts.holds(Paths.get(copy.path)))
        val renamed = File(temp.root, "b.txt")
        assertTrue(file.renameTo(renamed))
        assertTrue("the same file", TextDrafts.holds(Paths.get(renamed.path)))
        // Another number, as after a restart or a copy by another app: the text tells, and in doubt it is said to be it.
        assertTrue(TextDrafts.holds(Paths.get(copy.path)))
        assertFalse(TextDrafts.holds(Paths.get(other.path)))
        TextDrafts.forget(Paths.get(file.path))
        assertFalse(TextDrafts.holds(Paths.get(renamed.path)))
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
