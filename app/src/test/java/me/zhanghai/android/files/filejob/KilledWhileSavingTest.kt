/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.concurrent.CountDownLatch
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.BitmapRecipeRenderer
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.RotateOperation
import me.zhanghai.android.files.editor.image.exportFiles
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.viewer.audio.CoverChange
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.audio.SongTagIo
import me.zhanghai.android.files.viewer.audio.TagChanges
import me.zhanghai.android.files.viewer.audio.TagField
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

/** What Ordo writes beside the file jobs, killed at every step: the old or the new file, and nothing left behind. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KilledWhileSavingTest : KillTestBase() {
    /** [action] leaves the old or the new content of [file], whichever it is. */
    private fun assertOldOrNew(
        file: File, precious: List<ByteArray> = emptyList(),
        smallerHarm: (String, String, ByteArray) -> Boolean = { _, _, _ -> false }, action: () -> Unit
    ) {
        val old = file.takeIf { it.exists() }?.readBytes()
        action()
        val new = file.readBytes()
        if (old == null) file.delete() else file.writeBytes(old)
        val rules = Rules(precious, listOfNotNull(old, new), smallerHarm = smallerHarm, check = { files ->
            "$file is gone".takeIf { old != null && file.path !in files }
        })
        killAtEveryStep(rules, false, action)
        if (old == null) file.delete() else file.writeBytes(old)
        killAtEveryStep(rules, true, action)
    }

    @Test
    fun aPlaylist() {
        val store = PlaylistStore(File(storage, "Music/Playlists"))
        store.write("Mix.m3u8", listOf("/a.mp3"))
        assertOldOrNew(File(store.dir, "Mix.m3u8")) { store.write("Mix.m3u8", listOf("/a.mp3", "/b.mp3")) }
    }

    @Test
    fun theEditOfAPicture() {
        val picture = put(storage, "a.jpg")
        val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
        fun save(quarterTurns: Int) = store.save(picture.toPath(), EditRecipe(listOf(RotateOperation(quarterTurns))))
        save(1)
        assertOldOrNew(File(storage, "a.jpg" + EditRecipeStore.SUFFIX), listOf(picture.readBytes())) { save(2) }
    }

    @Test
    fun theTagsOfASong() {
        val song = File(storage, "song.mp3")
        song.writeBytes(javaClass.getResourceAsStream("/tags/song.mp3")!!.use { it.readBytes() })
        assertOldOrNew(song) {
            SongTagIo.write(
                song, TagChanges(mapOf(TagField.TITLE to "New"), CoverChange.Keep), File(application.cacheDir, "tags")
            )
        }
        assertEquals("New", SongTagIo.read(song)[TagField.TITLE])
    }

    private val bitmap = lazy { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888) }

    private fun picture(name: String): File = File(storage, name).also { file ->
        file.outputStream().use { bitmap.value.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** [meanwhile], the names are known already, but the picture is still being made. */
    private fun export(picture: File, meanwhile: () -> Unit = {}): File {
        val outputs = exportFiles(storage, picture.nameWithoutExtension, "jpg")
        meanwhile()
        return BitmapRecipeRenderer.write(bitmap.value, picture, outputs, ImageExportFormat.JPEG, stripMetadata = true)
    }

    /** A kill exactly between taking the name and giving it to the picture leaves it empty: see BitmapRecipeRenderer. */
    @Test
    fun theCopyOfAnEditedPicture() {
        val picture = picture("a.jpg")
        assertOldOrNew(File(storage, "a-bearbeitet.jpg"), listOf(picture.readBytes()), { before, path, bytes ->
            bytes.isEmpty() && before.startsWith("io.File.renameTo($path)")
        }) { export(picture) }
    }

    @Test
    fun theCopyOfAnEditedPictureOnACardThatRenamesOverNothing() {
        DiskSteps.refusesToRenameOverIn = storage
        try {
            theCopyOfAnEditedPicture()
            assertEquals(setOf("a.jpg", "a-bearbeitet.jpg"), storage.list()!!.toSet())
        } finally {
            DiskSteps.refusesToRenameOverIn = null
        }
    }

    /** Else a power cut may give the picture its part name back, and the clean-up at the next start deletes it. */
    @Test
    fun theNameOfAnExportedPictureIsOnTheDiskBeforeItsRecordGoes() {
        val picture = picture("a.jpg")
        val steps = mutableListOf<String>()
        SyscallLog.before = { if (it == "fsync ${storage.path}") steps += "folder" }
        DiskSteps.watch({ call ->
            if (call.renameTarget == File(storage, "a-bearbeitet.jpg")) steps += "name"
            if (call.renameTarget?.name == "part-files") steps += "record"
        }) { export(picture) }
        assertEquals(listOf("record", "name", "folder", "record"), steps)
    }

    @Test
    fun theCopyOfAnEditedPictureTakesNoFilesPlace() {
        // The usual, one with a line break, and one so long that a number leaves less room for it.
        for (name in listOf("a", "a\nb", "a".repeat(250))) {
            val picture = picture("$name.jpg")
            val first = File(storage, "${name.take(240)}-bearbeitet.jpg")
            val second = File(storage, "${name.take(238)}-bearbeitet-2.jpg")
            val written = export(picture) {
                first.writeText("somebody else's")
                second.writeText("and another")
            }
            assertEquals("${name.take(238)}-bearbeitet-3.jpg", written.name)
            assertEquals("somebody else's", first.readText())
            assertEquals("and another", second.readText())
            assertEquals(300, BitmapFactory.decodeFile(written.path).width)
        }
        assertEquals(12, storage.list()!!.size)
    }

    /** Another app is just as fast: it may only take a name that is free, and so may Ordo. */
    @Test
    fun aNameTakenAtTheLastMomentIsNotTakenAway() {
        val picture = picture("a.jpg")
        val taken = mutableListOf<File>()
        DiskSteps.watch({ call ->
            for (name in listOf("a-bearbeitet.jpg", "a-bearbeitet-2.jpg")) {
                val file = File(storage, name)
                if (("createNewFile" in call.method || file.path in "$call") && file.createNewFile()) {
                    file.writeText("somebody else's")
                    taken += file
                }
            }
        }) { export(picture) }
        assertTrue(taken.isNotEmpty())
        taken.forEach { assertEquals("somebody else's", it.readText()) }
        assertEquals(2 + taken.size, storage.list()!!.size)
    }

    /** All of them have been told the same free name. */
    @Test
    fun exportsAtTheSameTimeNeverTakeTheSameName() {
        val picture = picture("a.jpg")
        val ready = CountDownLatch(20)
        List(20) {
            thread { export(picture) { ready.countDown(); ready.await() } }
        }.forEach { it.join() }
        assertEquals(21, storage.list()!!.size)
        assertTrue(storage.listFiles()!!.all { it.length() > 0 })
    }

    /** The edit comes out of the vault with its picture and must be whole, or the picture cannot be edited any more. */
    @Test
    fun aPictureWithItsEditOutOfTheVault() {
        val picture = put(storage, "a.jpg")
        val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
        val edit = store.save(picture.toPath(), EditRecipe(listOf(RotateOperation(1)))).toFile()
        val contents = listOf(picture, edit).map { it.readBytes() }
        MoveToVaultJob(listOf(picture.linux)).runJobOk()
        assertTrue(!edit.exists())
        killAtEveryStep(Rules(contents.take(1), contents.drop(1), check = { files ->
            // In the vault it lies in the information of the picture.
            "the edit is gone".takeIf { edit.path !in files && Vault.store.entries().none { "edit" in Vault.store.kept(it) } }
        })) { RestoreVaultJob(Vault.store.entries()).runJobOk() }
        assertTrue(edit.exists())
    }
}
