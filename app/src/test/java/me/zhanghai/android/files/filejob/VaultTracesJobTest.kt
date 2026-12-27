/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.clearVault
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLog

/** What still names a file once it is in the vault: its edit, playlists, remembered places, and logcat. */
class VaultTracesJobTest : FileJobTestBase() {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val playlists by lazy {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Playlists")
            .apply { mkdirs() }
    }

    @Before
    fun countTestFilesAsLocal() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        clearVault()
    }

    @After
    fun cleanUp() {
        playlists.setWritable(true)
        playlists.deleteRecursively()
        unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        unmockkStatic(Paths::class)
        clearVault()
    }

    private fun preferences(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun skipErrors() = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

    private fun moveToVault(vararg files: File, prompts: ScriptedPrompts = ScriptedPrompts()) =
        MoveToVaultJob(files.map { it.path() }).runJobOk(prompts)

    private fun restoreAll(prompts: ScriptedPrompts = ScriptedPrompts()) =
        RestoreVaultJob(Vault.store.entries()).runJobOk(prompts)

    /** A picture with its edit, and the edit of a newer Ordo that this one could not read. */
    private fun editedPicture(name: String = "holiday.jpg"): File {
        file("$name.ordo-edit.json", "{\"version\":1,\"operations\":[\"Grüße\"]}")
        file("$name.ordo-edit.json.bak", "{\"version\":99}")
        return file(name, "picture")
    }

    @Test
    fun theEditOfAPictureGoesIntoTheVaultAndComesBackWithIt() {
        val picture = editedPicture()
        val other = file("other.jpg.ordo-edit.json", "{}")
        val before = tree(folder.root)

        moveToVault(picture)

        assertEquals(mapOf(other.name to "{}"), tree(folder.root))
        assertEquals("holiday.jpg", Vault.store.entries().single().name)

        restoreAll()

        assertEquals(before, tree(folder.root))
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** "Select all" takes the side files too: they are in the vault with the picture by then, no reason to complain. */
    @Test
    fun sideFilesChosenWithTheirPictureAreNoError() {
        val picture = editedPicture()
        val before = tree(folder.root)

        moveToVault(*folder.root.listFiles()!!.sortedArray())

        assertEquals(emptyMap<String, String>(), tree(folder.root))
        assertEquals(picture.path, Vault.store.entries().single().originalPath)

        restoreAll()

        assertEquals(before, tree(folder.root))
    }

    @Test
    fun aRestoredEditNeverReplacesTheOneOfAnotherPicture() {
        moveToVault(editedPicture())
        file("holiday.jpg.ordo-edit.json", "another edit")

        restoreAll()

        assertEquals(
            mapOf(
                "holiday.jpg.ordo-edit.json" to "another edit", "holiday (1).jpg" to "picture",
                "holiday (1).jpg.ordo-edit.json" to "{\"version\":1,\"operations\":[\"Grüße\"]}",
                "holiday (1).jpg.ordo-edit.json.bak" to "{\"version\":99}"
            ),
            tree(folder.root)
        )
    }

    /** The edit is the user's work: while it cannot be written, the vault keeps the only copy. */
    @Test
    fun aPictureWhoseEditCannotBeWrittenBackStaysInTheVault() {
        moveToVault(editedPicture())
        val prompts = ScriptedPrompts()
        // The picture is out; what is written after it fails until the second try.
        prompts.onError = { _, _ ->
            assertEquals(1, Vault.store.entries().size)
            File(folder.root, "holiday.jpg.ordo-edit.json").delete()
            ErrorResult(FileJobErrorAction.POSITIVE, false)
        }
        fs.afterMove = { if (it.fileName.toString() == "holiday.jpg") dir("holiday.jpg.ordo-edit.json") }

        restoreAll(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("picture", File(folder.root, "holiday.jpg").readText())
        assertTrue(File(folder.root, "holiday.jpg.ordo-edit.json").readText().contains("Grüße"))
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** Runs [block] and returns what it wrote to logcat, where Android sends System.err too. */
    private fun logOf(block: () -> Unit): String {
        ShadowLog.reset()
        val error = System.err
        val written = ByteArrayOutputStream()
        System.setErr(PrintStream(written, true))
        try {
            block()
        } finally {
            System.setErr(error)
        }
        return written.toString() +
            ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}\n${it.throwable?.stackTraceToString().orEmpty()}" }
    }

    @Test
    fun errorsOfVaultJobsReachLogcatWithoutTheName() {
        val file = file("secret.txt")
        val moveLog = logOf {
            fs.beforeDelete = { throw IOException("Cannot delete $it") }
            moveToVault(file, prompts = skipErrors())
        }
        fs.beforeDelete = {}
        moveToVault(file)
        val restoreLog = logOf {
            folder.root.setWritable(false)
            assumeLocked(folder.root.canWrite())
            restoreAll(skipErrors())
        }

        for (log in listOf(moveLog, restoreLog)) {
            assertTrue(log, "Exception" in log)
            assertFalse(log, "secret" in log)
        }
    }
}
