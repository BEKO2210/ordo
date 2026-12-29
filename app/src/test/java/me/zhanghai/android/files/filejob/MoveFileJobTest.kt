/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import java.io.File
import java8.nio.file.AccessDeniedException
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.document.DocumentMoveTest
import me.zhanghai.android.files.provider.document.createDocumentTreeRootPath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** Moving within one volume (a rename) and to another one (copy, then delete the source). */
class MoveFileJobTest : FileJobTestBase() {
    /** The target on a second volume: a move there cannot be a rename. */
    private val otherVolume = NioTestFileSystem()

    private fun album(): File = dir("src/album").also {
        file("a.txt", parent = it)
        file("sub/b.txt", parent = it)
        dir("empty", it)
    }

    private val albumTree = mapOf(
        "album" to "/", "album/a.txt" to "a.txt", "album/sub" to "/", "album/sub/b.txt" to "sub/b.txt",
        "album/empty" to "/"
    )

    @Test
    fun moveOnTheSameVolumeMovesTheWholeTree() {
        val album = album()
        val note = file("src/note.txt")
        val target = dir("target")

        MoveFileJob(listOf(album.path(), note.path()), target.path()).runJobOk()

        assertEquals(albumTree + ("note.txt" to "src/note.txt"), tree(target))
        assertEquals(emptyMap<String, String>(), tree(dir("src")))
    }

    @Test
    fun moveToAnotherVolumeCopiesThenDeletesTheSource() {
        val album = album()
        File(album, "big.bin").writeBytes(Random(5).nextBytes(100_000))
        val bytes = File(album, "big.bin").readBytes()
        val target = dir("target")

        MoveFileJob(listOf(album.path()), otherVolume.path(target)).runJobOk()

        assertEquals(albumTree + ("album/big.bin" to String(bytes)), tree(target))
        assertArrayEquals(bytes, File(target, "album/big.bin").readBytes())
        assertEquals(emptyMap<String, String>(), tree(dir("src")))
    }

    @Test
    fun moveToAnotherVolumeKeepsTheModificationTime() {
        val source = file("src/a.txt").apply { setLastModified(1_500_000_000_000) }
        val target = dir("target")

        MoveFileJob(listOf(source.path()), otherVolume.path(target)).runJobOk()

        assertEquals(1_500_000_000_000, File(target, "a.txt").lastModified())
    }

    @Test
    fun moveIntoItsOwnSubfolderIsRefusedAndTheSourceStays() {
        val album = album()
        val before = tree(album)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) }

        MoveFileJob(listOf(album.path()), File(album, "sub").path()).runJobOk(prompts)

        assertEquals(listOf(string(R.string.file_job_cannot_move_into_itself_title)), prompts.errors)
        assertEquals(before, tree(album))
    }

    @Test
    fun mergeIntoAnExistingFolderOnAnotherVolumeKeepsSkippedFilesInTheSource() {
        val album = album()
        file("target/album/a.txt", "old")
        val target = dir("target")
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

        MoveFileJob(listOf(album.path()), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(listOf("album", "a.txt"), prompts.conflicts)
        assertEquals(albumTree + ("album/a.txt" to "old"), tree(target))
        // The skipped file and the folders holding it stay; nothing that was not moved is lost.
        assertEquals(mapOf("album" to "/", "album/a.txt" to "a.txt"), tree(dir("src")))
    }

    @Test
    fun cancelDuringACrossVolumeMoveLosesNothing() {
        val source = dir("src")
        val names = listOf("1.bin", "2.bin", "3.bin", "4.bin")
        val content = names.associateWith { Random(it.hashCode()).nextBytes(50_000) }
        content.forEach { (name, bytes) -> File(source, name).writeBytes(bytes) }
        val target = dir("target")
        var reads = 0
        fs.beforeRead = { if (++reads == 2) Thread.currentThread().interrupt() }

        MoveFileJob(listOf(source.path()), otherVolume.path(target)).runJobOk()

        val left = source.listFiles()!!.map { it.name }.toSet()
        val moved = File(target, "src").listFiles()!!.map { it.name }.toSet()
        assertEquals(1, moved.size)
        assertEquals(names.toSet(), left + moved)
        assertTrue((left intersect moved).isEmpty())
        content.forEach { (name, bytes) ->
            val file = if (name in moved) File(target, "src/$name") else File(source, name)
            assertArrayEquals(bytes, file.readBytes())
        }
        assertFalse(Thread.interrupted())
    }

    /** A folder that cannot be listed and is skipped must survive a volume that deletes folders with their content. */
    private fun moveKeepsASkippedUnreadableFolder(action: FileJobErrorAction, all: Boolean) {
        val source = dir("src")
        file("a/b/x.txt", "x", source)
        file("a/y.txt", "y", source)
        val target = dir("target")
        fs.recursiveDelete = true
        fs.beforeList = { if (it.toString().endsWith("/src/a/b")) throw AccessDeniedException(it.toString()) }
        val prompts = ScriptedPrompts().apply { answerErrors(action, all) }

        MoveFileJob(listOf(source.path()), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("x", File(source, "a/b/x.txt").readText())
        assertEquals("y", File(target, "src/a/y.txt").readText())
        assertFalse(File(source, "a/y.txt").exists())
    }

    @Test
    fun skipKeepsAnUnreadableFolder() = moveKeepsASkippedUnreadableFolder(FileJobErrorAction.NEGATIVE, false)

    @Test
    fun skipAllKeepsAnUnreadableFolder() = moveKeepsASkippedUnreadableFolder(FileJobErrorAction.NEGATIVE, true)

    @Test
    fun backKeepsAnUnreadableFolder() = moveKeepsASkippedUnreadableFolder(FileJobErrorAction.CANCELED, false)

    @Test
    fun aFileAddedToTheSourceDuringAMoveStays() {
        val source = dir("src")
        file("a.txt", "a", source)
        val target = dir("target")
        fs.recursiveDelete = true
        fs.beforeRead = { File(source, "new.txt").takeIf { !it.exists() }?.writeText("new") }

        MoveFileJob(listOf(source.path()), otherVolume.path(target)).runJobOk()

        assertEquals("a", File(target, "src/a.txt").readText())
        assertEquals("new", File(source, "new.txt").readText())
    }

    @Test
    @Config(sdk = [33])
    fun retryingFolderRemovalKeepsDocumentsThatArrivedDuringTheDialog() {
        val testAuthority = "me.zhanghai.android.files.test.folders"
        val provider = Robolectric.buildContentProvider(DocumentMoveTest.FolderProvider::class.java)
            .create(ProviderInfo().apply {
                authority = testAuthority
                exported = true
                grantUriPermissions = true
            }).get()
        provider.root = dir("cloud")
        val root = DocumentsContract.buildTreeDocumentUri(testAuthority, "/").createDocumentTreeRootPath()
        for (move in listOf(true, false)) {
            val album = dir("album-$move", provider.root)
            val sources = listOf(root.resolve(album.name))
            var attempts = 0
            provider.beforeDelete = { if (++attempts == 1) throw IllegalStateException("offline") }
            val prompts = ScriptedPrompts().apply {
                onError = { _, _ ->
                    assertEquals(1, errors.size)
                    file("new.txt", "new", album)
                    ErrorResult(FileJobErrorAction.POSITIVE, false)
                }
            }

            if (move) MoveFileJob(sources, dir("target").path()).runJobOk(prompts)
            else DeleteFileJob(sources, permanently = true).runJobOk(prompts)

            assertEquals(listOf(string(R.string.file_job_delete_error_title)), prompts.errors)
            assertEquals(1, attempts)
            assertEquals(mapOf("new.txt" to "new"), tree(album))
        }
    }
}
