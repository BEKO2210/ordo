/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java8.nio.file.Files
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.OnlyOn
import me.zhanghai.android.files.testing.RealServer
import me.zhanghai.android.files.testing.RealServerRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** Whole file jobs between the device and a real server, and within the server; see [RealServer] for how to run it. */
@RunWith(RealServerRunner::class)
@Config(sdk = [33])
class RealServerFileJobTest(private val kind: String) : FileJobTestBase() {
    private lateinit var server: RealServer

    @Before
    fun connect() {
        server = RealServer(kind)
    }

    @After
    fun disconnect() {
        if (::server.isInitialized) server.close()
    }

    private val expected = mapOf(
        "Älbum" to "/", "Älbum/a.txt" to "a", "Älbum/100% #1.txt" to "b", "Älbum/sub" to "/",
        "Älbum/sub/deep" to "/", "Älbum/sub/deep/c.txt" to "c", "Älbum/empty" to "/", "Älbum/none.txt" to ""
    )

    private fun album(root: File) {
        for ((name, content) in expected) {
            val file = File(root, name)
            if (content == "/") {
                file.mkdirs()
            } else {
                file.parentFile!!.mkdirs()
                file.writeText(content)
            }
        }
    }

    @Test(timeout = 120_000)
    fun aTreeIsCopiedUpAndDown() {
        album(dir("src"))
        val back = dir("back")

        CopyFileJob(listOf(File(dir("src"), "Älbum").path()), server.path("")).runJobOk()
        assertEquals(expected, tree(server.folder))
        CopyFileJob(listOf(server.path("Älbum")), back.path()).runJobOk()

        assertEquals(expected, tree(back))
        assertEquals(expected, tree(dir("src")))
    }

    @Test(timeout = 120_000)
    fun aTreeIsMovedUpWithinAndDown() {
        album(dir("src"))
        File(server.folder, "inner").mkdir()

        MoveFileJob(listOf(File(dir("src"), "Älbum").path()), server.path("")).runJobOk()
        assertEquals(emptyMap<String, String>(), tree(dir("src")))
        assertEquals(expected + ("inner" to "/"), tree(server.folder))

        MoveFileJob(listOf(server.path("Älbum")), server.path("inner")).runJobOk()
        assertEquals(expected, tree(File(server.folder, "inner")))

        MoveFileJob(listOf(server.path("inner/Älbum")), dir("back").path()).runJobOk()
        assertEquals(expected, tree(dir("back")))
        assertEquals(mapOf("inner" to "/"), tree(server.folder))
    }

    /** The skipped file and its folder stay where they are, on the server as well. */
    @Test(timeout = 120_000)
    fun aSkippedFileStaysOnTheServer() {
        album(server.folder)
        file("back/Älbum/sub/deep/c.txt", "mine")
        val prompts = ScriptedPrompts().apply {
            onConflict = { source, _ ->
                val action = if (source.attributesNoFollowLinks.isDirectory) {
                    FileJobConflictAction.MERGE_OR_REPLACE
                } else {
                    FileJobConflictAction.SKIP
                }
                ConflictResult(action, null, false)
            }
        }

        MoveFileJob(listOf(server.path("Älbum")), dir("back").path()).runJobOk(prompts)

        assertEquals(expected + ("Älbum/sub/deep/c.txt" to "mine"), tree(dir("back")))
        assertEquals(
            mapOf("Älbum" to "/", "Älbum/sub" to "/", "Älbum/sub/deep" to "/", "Älbum/sub/deep/c.txt" to "c"),
            tree(server.folder)
        )
    }

    @Test(timeout = 120_000)
    fun aConflictOnTheServerIsReplacedOrRenamed() {
        val source = file("a.txt", "new")
        File(server.folder, "a.txt").writeText("the old one")

        CopyFileJob(listOf(source.path()), server.path("")).runJobOk(
            ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.RENAME, name = "b.txt") }
        )
        assertEquals(mapOf("a.txt" to "the old one", "b.txt" to "new"), tree(server.folder))
        CopyFileJob(listOf(source.path()), server.path("")).runJobOk(
            ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }
        )
        assertEquals(mapOf("a.txt" to "new", "b.txt" to "new"), tree(server.folder))
    }

    @Test(timeout = 120_000)
    fun aTreeIsDeletedAndNothingBesideIt() {
        album(server.folder)
        repeat(60) { File(server.folder, "Älbum/sub/$it.txt").writeText("$it") }
        File(server.folder, "Älbum 2").mkdir()
        File(server.folder, "Älbum 2/keep.txt").writeText("keep")

        DeleteFileJob(listOf(server.path("Älbum"))).runJobOk()

        assertEquals(mapOf("Älbum 2" to "/", "Älbum 2/keep.txt" to "keep"), tree(server.folder))
    }

    @Test(timeout = 120_000)
    fun aFolderIsRenamedWithItsContent() {
        album(server.folder)

        RenameFileJob(server.path("Älbum"), "älbum").runJobOk()
        assertEquals(expected.mapKeys { it.key.replaceFirst("Älbum", "älbum") }, tree(server.folder))
        RenameFileJob(server.path("älbum"), "x #2").runJobOk()
        assertEquals(expected.mapKeys { it.key.replaceFirst("Älbum", "x #2") }, tree(server.folder))
    }

    /** Pulls the network out in the middle, plugs it in at the question and tries again: every file arrives once. */
    @Test(timeout = 180_000)
    fun aMoveCutOffAndRetriedLosesNothing() {
        val content = (1..6).associate { "$it.bin" to "$it".repeat(1_500_000) }
        for (up in listOf(true, false)) {
            val source = if (up) dir("src/box") else File(server.folder, "box").apply { mkdir() }
            content.forEach { (name, text) -> File(source, name).writeText(text) }
            val target = if (up) server.folder else dir("back")
            server.cutAfter(4_000_000)
            val messages = mutableListOf<String>()
            val prompts = ScriptedPrompts().apply {
                onError = { _, message ->
                    messages += message
                    assertTrue(errors.toString(), errors.size < 5)
                    server.cutAfter(Long.MAX_VALUE)
                    ErrorResult(FileJobErrorAction.POSITIVE, false)
                }
                // What arrived although its answer was lost.
                answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE)
            }

            MoveFileJob(
                listOf(if (up) source.path() else server.path("box")), if (up) server.path("") else target.path()
            ).runJobOk(prompts)

            assertTrue(prompts.errors.isNotEmpty())
            val reason = controller.get().getString(R.string.file_job_reason_connection)
            assertEquals(emptyList<String>(), messages.filterNot { reason in it })
            val left = tree(target).filterKeys { !it.contains(".ordo-") }
            assertEquals(content.keys.map { "box/$it" }.toSet() + "box", left.keys)
            content.forEach { (name, text) -> assertTrue(name, text == left["box/$name"]) }
            assertTrue("$up ${tree(source.parentFile!!).keys}", !source.exists())
            File(target, "box").deleteRecursively()
        }
    }

    /** The phone slept, the server hung up: the next tap must work without an error. */
    @Test(timeout = 180_000)
    fun aConnectionDroppedWhileIdleIsReplacedWithoutAWord() {
        File(server.folder, "a.txt").writeText("a")
        assertEquals(listOf("a.txt"), list(""))
        for (pause in listOf(0L, 300L)) {
            server.drop()
            Thread.sleep(pause)
            assertEquals("after $pause ms", listOf("a.txt"), list(""))
        }
        server.drop()
        Thread.sleep(300)
        CopyFileJob(listOf(server.path("a.txt")), dir("back").path()).runJobOk()
        assertEquals(mapOf("a.txt" to "a"), tree(dir("back")))
        server.drop()
        Thread.sleep(300)
        MoveFileJob(listOf(file("b.txt", "b").path()), server.path("")).runJobOk()
        assertEquals("b", File(server.folder, "b.txt").readText())
        server.drop()
        Thread.sleep(300)
        DeleteFileJob(listOf(server.path("a.txt"))).runJobOk()
        assertEquals(mapOf("b.txt" to "b"), tree(server.folder))
    }

    private fun list(name: String) =
        Files.newDirectoryStream(server.path(name)).use { stream -> stream.map { it.fileName.toString() } }

    /** A folder the server does not let anyone write to: a clear reason, and the source of a move stays. */
    @Test(timeout = 120_000)
    fun aLockedFolderKeepsTheSource() {
        val locked = File(server.folder, "locked").apply { mkdir() }
        File(locked, "inside.txt").writeText("inside")
        locked.setWritable(false)
        val source = file("a.txt", "a")
        val messages = mutableListOf<String>()
        val prompts = ScriptedPrompts().apply {
            onError = { _, message ->
                messages += message
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }
        try {
            MoveFileJob(listOf(source.path()), server.path("locked")).runJobOk(prompts)
            MoveFileJob(listOf(server.path("locked/inside.txt")), dir("back").path()).runJobOk(prompts)
            DeleteFileJob(listOf(server.path("locked/inside.txt"))).runJobOk(prompts)
        } finally {
            locked.setWritable(true)
        }

        assertEquals("a", source.readText())
        assertEquals("inside", File(locked, "inside.txt").readText())
        assertEquals(listOf("inside.txt"), locked.list()!!.toList())
        assertEquals(3, messages.size)
        // Apache only says "internal error".
        if (kind != "webdav") {
            val reason = controller.get().getString(R.string.file_job_reason_access)
            assertEquals(emptyList<String>(), messages.filterNot { reason in it })
        }
    }

    /** The answer to an upload comes with its last byte; it must be a question like any other, not the end of the job. */
    @Test(timeout = 120_000)
    @OnlyOn("webdav")
    fun aServerWithoutSpaceIsAskedAboutForEachFile() {
        File(server.folder, "no-space").mkdir()
        val sources = listOf(file("a.txt", "a"), file("b.bin", "b".repeat(3_000_000)))
        val messages = mutableListOf<String>()
        val prompts = ScriptedPrompts().apply {
            onError = { _, message ->
                messages += message
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }

        MoveFileJob(sources.map { it.path() }, server.path("no-space")).runJobOk(prompts)

        val reason = controller.get().getString(R.string.file_job_reason_full)
        assertEquals(messages.toString(), 2, messages.size)
        assertEquals(emptyList<String>(), messages.filterNot { reason in it })
        assertTrue(sources.all { it.exists() })
        assertEquals(mapOf("no-space" to "/"), tree(server.folder))
    }

    /** A link to a folder is deleted as a link; what it points to stays. */
    @Test(timeout = 120_000)
    @OnlyOn("sftp")
    fun aLinkedFolderSurvivesDeletingTheLink() {
        album(server.folder)
        val box = File(server.folder, "box").apply { mkdir() }
        java.nio.file.Files.createSymbolicLink(File(box, "link").toPath(), File("../Älbum").toPath())

        DeleteFileJob(listOf(server.path("box"))).runJobOk()

        assertEquals(expected, tree(server.folder))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = RealServer.KINDS
    }
}
