/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.app.DownloadManager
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDownloadManager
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
    fun anIoErrorDuringAdoptKeepsACorrectDownload() {
        putDownload(bytes)
        val broken = object : File(download.path) {
            override fun length(): Long = bytes.size.toLong()
            override fun inputStream(): java.io.FileInputStream = throw java.io.IOException("No space left")
        }
        assertEquals(CommandModel.Adopt.IoError, CommandModel.adoptResult(part, broken, internal))
        assertTrue(download.exists())
        assertTrue(download.readBytes().contentEquals(bytes))
        assertFalse(internal.exists())
    }

    @Test
    fun verifyLockedKeepsTheDownloadWhenThePrivateCopyCannotBeWritten() {
        putDownload(bytes)
        val parent = internal.parentFile!!
        parent.parentFile?.mkdirs()
        parent.deleteRecursively()
        File(parent.path).writeText("not-a-directory")
        assertFalse(CommandModel.verifyLocked(context, part))
        assertTrue(download.exists())
        assertTrue(download.readBytes().contentEquals(bytes))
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

    private val withPart = CommandDesign.WithAdapter(CommandDesign.Today, part)
    private val prefs get() = context.getSharedPreferences("command_model", Context.MODE_PRIVATE)
    private val manager get() = context.getSystemService(DownloadManager::class.java)

    /** The DownloadManager entry the app stored for [part], as the system service reports it. */
    private fun request(of: Part = part): ShadowDownloadManager.ShadowRequest =
        shadowOf(shadowOf(manager).getRequest(prefs.getLong("download_id:${of.fileName}:${of.sha256}", -1))!!)

    @Test
    fun aStartedDownloadIsFollowedThroughTheSystemService() {
        assertEquals(State.Missing, CommandModel.partState(context, part))
        assertTrue(CommandModel.startDownload(context, false, withPart))
        // The model itself is huge and missing too: both were queued, Wi-Fi only.
        assertEquals(2, shadowOf(manager).requestCount)
        assertFalse(request().allowedOverMetered)
        assertEquals(part.url, request().uri.toString())
        request().status = DownloadManager.STATUS_RUNNING
        request().bytesSoFar = 1000
        assertEquals(State.Downloading(1000, part.size, paused = false, waitingForWifi = false),
            CommandModel.partState(context, part))
        request().status = DownloadManager.STATUS_PAUSED
        assertEquals(true, (CommandModel.partState(context, part) as State.Downloading).paused)
        request().status = DownloadManager.STATUS_FAILED
        assertEquals(State.Failed(noSpace = false), CommandModel.partState(context, part))
        request().status = DownloadManager.STATUS_SUCCESSFUL
        assertEquals(State.Verifying, CommandModel.partState(context, part))
    }

    @Test
    fun aRunningDownloadKeepsItsBytesAndAFailedOneIsRequeued() {
        assertTrue(CommandModel.startDownload(context, false, withPart))
        val first = request()
        first.status = DownloadManager.STATUS_RUNNING
        // Pressed again while it runs: the same job goes on.
        assertTrue(CommandModel.startDownload(context, true, withPart))
        assertEquals(first.id, request().id)
        first.status = DownloadManager.STATUS_FAILED
        assertTrue(CommandModel.startDownload(context, true, withPart))
        assertTrue(request().allowedOverMetered)
        // The old job is gone from the system, so its result cannot come back for the new one.
        assertEquals(null, shadowOf(manager).getRequest(first.id))
    }

    @Test
    fun aCompleteDownloadIsNotFetchedAgain() {
        putDownload(bytes)
        assertTrue(CommandModel.startDownload(context, false, withPart))
        // Only the (missing) model was queued; the adapter waits for its hash check.
        assertEquals(1, shadowOf(manager).requestCount)
        assertTrue(download.exists())
        assertEquals(CommandModel.SIZE, CommandModel.missingBytes(context, withPart))
    }

    @Test
    fun aDownloadOfAnOlderModelFileIsForgotten() {
        val old = manager.enqueue(android.app.DownloadManager.Request(android.net.Uri.parse("https://example.org/old.gguf")))
        prefs.edit().putLong("download_id", old).putString("download_for", "qwen-old.gguf").commit()
        shadowOf(shadowOf(manager).getRequest(old)).status = DownloadManager.STATUS_FAILED
        // Not "failed": that result was for another file.
        assertEquals(State.Missing, CommandModel.partState(context, CommandModel.MODEL))
        assertEquals(null, shadowOf(manager).getRequest(old))
        assertFalse(prefs.contains("download_id"))
    }

    @Test
    fun aClearedDownloadEntryStillGetsItsFileChecked() {
        prefs.edit().putLong("download_id:${part.fileName}:$sha", 4711).putString("download_for:${part.fileName}:$sha",
            part.fileName).commit()
        assertEquals(State.Missing, CommandModel.partState(context, part))
        putDownload(bytes)
        assertEquals(State.Verifying, CommandModel.partState(context, part))
    }

    @Test
    fun aCheckedFileThatChangedIsHashedAgain() {
        putDownload(bytes)
        assertTrue(CommandModel.verifyLocked(context, part))
        assertEquals(State.Ready, CommandModel.partState(context, part))
        // Same size, other bytes, other time: never taken as checked.
        internal.writeBytes(bytes.copyOf().also { it[0] = (it[0] + 1).toByte() })
        internal.setLastModified(internal.lastModified() + 10_000)
        assertEquals(State.Verifying, CommandModel.partState(context, part))
        assertFalse(CommandModel.verifyLocked(context, part))
        assertFalse(internal.exists())
        assertEquals(State.Missing, CommandModel.partState(context, part))
    }

    @Test
    fun aRejectedAdapterShowsAsFailedUntilItIsDownloadedAgain() {
        putDownload(bytes)
        assertTrue(CommandModel.verifyLocked(context, part))
        CommandModel.rejectAdapter(context, part)
        assertFalse(internal.exists())
        assertEquals(State.Failed(noSpace = false), CommandModel.partState(context, part))
        // Retrying clears the mark.
        CommandModel.startDownload(context, false, withPart)
        assertTrue(CommandModel.partState(context, part) !is State.Failed)
    }

    @Test
    fun notFoundIsOnlySaidForAnAddOn() {
        assertEquals(State.Failed(noSpace = false, notFound = true), CommandModel.failed(part, 404))
        assertEquals(State.Failed(noSpace = false, notFound = false), CommandModel.failed(CommandModel.MODEL, 404))
        assertEquals(State.Failed(noSpace = true), CommandModel.failed(CommandModel.MODEL,
            DownloadManager.ERROR_INSUFFICIENT_SPACE))
    }

    @Test
    fun verifyNeedsEveryPart() {
        putDownload(bytes)
        val design = withPart
        // The adapter is fine, the model is missing: not ready.
        assertFalse(runBlocking { CommandModel.verify(context, design) })
        assertEquals(State.Missing, CommandModel.state(context, design))
    }

    @Test
    fun removeCancelsRunningDownloads() {
        val design = withPart
        CommandModel.startDownload(context, false, design)
        assertEquals(2, shadowOf(manager).requestCount)
        runBlocking { CommandModel.remove(context) }
        assertEquals(0, shadowOf(manager).requestCount)
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun theDeviceCheckCountsWhatIsAlreadyThere() {
        val empty = CommandModel.check(context, CommandDesign.Today)
        putDownload(bytes)
        val design = withPart
        val check = CommandModel.check(context, design)
        assertEquals(CommandModel.needBytes(listOf(CommandModel.MODEL, part)), check.needBytes)
        assertTrue(check.freeBytes >= bytes.size)
        assertFalse(check.ramOk)
        // No llama.cpp on the JVM: never offered.
        assertFalse(check.ok)
        assertFalse(empty.ok)
    }

    @Test
    fun spaceCoversTheDownloadAndTheCopyOfTheLargestPart() {
        assertEquals(2 * CommandModel.SIZE, CommandModel.needBytes(listOf(CommandModel.MODEL)))
        assertEquals(2 * CommandModel.SIZE + part.size, CommandModel.needBytes(listOf(CommandModel.MODEL, part)))
    }
}
