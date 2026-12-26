/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.RealServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** Whole file jobs between the device and a real server, and within the server; see [RealServer] for how to run it. */
@RunWith(ParameterizedRobolectricTestRunner::class)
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

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = RealServer.KINDS
    }
}
