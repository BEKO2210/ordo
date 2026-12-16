/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.content.Context
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.ai.CommandModel.Part
import me.zhanghai.android.files.ai.CommandModel.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.security.MessageDigest

/** The command model is only ever loaded from the app-private copy whose hash was checked, never from the download. */
@RunWith(RobolectricTestRunner::class)
class CommandModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val bytes = ByteArray(4096) { (it * 31).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val part = Part("test.gguf", bytes.size.toLong(), sha, "https://example.org/test.gguf")
    private val download get() = CommandModel.downloadFile(context, part)
    private val internal get() = CommandModel.file(context, part)

    private fun putDownload(content: ByteArray) = download.apply { parentFile!!.mkdirs() }.writeBytes(content)

    @Test
    fun theLoadedFileIsAppPrivate() {
        assertTrue(CommandModel.file(context).path.startsWith(context.noBackupFilesDir.path))
        assertFalse(CommandModel.downloadFile(context).path.startsWith(context.noBackupFilesDir.path))
    }

    @Test
    fun aDownloadIsCopiedInCheckedAndDeleted() {
        putDownload(bytes)
        assertEquals(State.Verifying, CommandModel.partState(context, part))
        assertTrue(CommandModel.verifyLocked(context, part))
        assertTrue(internal.readBytes().contentEquals(bytes))
        assertFalse(download.exists())
        assertEquals(State.Ready, CommandModel.partState(context, part))
    }

    @Test
    fun aFileCheckedInSharedStorageByAnEarlierVersionIsCopiedInNotDownloadedAgain() {
        putDownload(bytes)
        // What the earlier version stored after hashing the download in place.
        context.getSharedPreferences("command_model", Context.MODE_PRIVATE).edit()
            .putBoolean("verified:${part.fileName}:$sha", true)
            .putString("stamp:${part.fileName}:$sha", "${download.length()}:${download.lastModified()}").commit()
        assertEquals(State.Verifying, CommandModel.partState(context, part))
        assertTrue(CommandModel.verifyLocked(context, part))
        assertTrue(internal.readBytes().contentEquals(bytes))
        assertFalse(download.exists())
        assertEquals(State.Ready, CommandModel.partState(context, part))
    }

    @Test
    fun aTamperedFileIsRejected() {
        val tampered = bytes.copyOf().also { it[100] = (it[100] + 1).toByte() }
        putDownload(tampered)
        assertFalse(CommandModel.verifyLocked(context, part))
        assertFalse(internal.exists())
        assertFalse(File(internal.path + ".part").exists())
        assertFalse(download.exists())
        assertEquals(State.Missing, CommandModel.partState(context, part))
        // An unchecked app-private copy with the wrong bytes is not kept either.
        internal.apply { parentFile!!.mkdirs() }.writeBytes(tampered)
        assertEquals(State.Verifying, CommandModel.partState(context, part))
        assertFalse(CommandModel.verifyLocked(context, part))
        assertFalse(internal.exists())
    }

    @Test
    fun removeDeletesCopiesAndDownloadsButNotThePictureModels() {
        val model = CommandModel.file(context).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
        val partial = File(model.path + ".part").apply { writeBytes(bytes) }
        val modelDownload = CommandModel.downloadFile(context).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
        val pictureModel = File(modelDownload.parentFile, "u2netp.onnx").apply { writeBytes(bytes) }
        runBlocking { CommandModel.remove(context) }
        assertFalse(model.exists())
        assertFalse(partial.exists())
        assertFalse(modelDownload.exists())
        assertTrue(pictureModel.exists())
    }

    @Test
    fun staleModelsAreDeletedInBothFolders() {
        val stale = listOf(CommandModel.file(context, part), CommandModel.downloadFile(context, part))
            .onEach { it.parentFile!!.mkdirs(); it.writeBytes(bytes) }
        val current = CommandModel.downloadFile(context).apply { writeBytes(bytes) }
        CommandModel.state(context, CommandDesign.Today)
        stale.forEach { assertFalse(it.path, it.exists()) }
        assertTrue(current.exists())
    }

    @Test
    fun spaceCoversTheDownloadAndTheCopyOfTheLargestPart() {
        assertEquals(2 * CommandModel.SIZE, CommandModel.needBytes(listOf(CommandModel.MODEL)))
        assertEquals(2 * CommandModel.SIZE + part.size, CommandModel.needBytes(listOf(CommandModel.MODEL, part)))
    }
}
