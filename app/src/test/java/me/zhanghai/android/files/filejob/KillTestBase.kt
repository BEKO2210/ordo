/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Environment
import android.system.OsConstants
import com.google.crypto.tink.StreamingAead
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlin.random.Random
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.NioUtilsCompat
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.awaitVaultSession
import me.zhanghai.android.files.vault.VaultStore
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * The jobs on the real Linux provider (only its system calls are java.nio, see [ShadowSyscall]), killed at every single
 * change they make on the disk ([killAtEveryStep]), or with every one of them failing ([failAtEveryStep]).
 */
@Config(
    shadows = [ShadowSyscall::class, ShadowFolderSync::class, ShadowZipReadArchive::class, ShadowZipArchiveWriter::class],
    instrumentedPackages = [SYSCALL_PACKAGE, ARCHIVER_PACKAGE]
)
abstract class KillTestBase : FileJobTestBase() {
    /** The internal storage with the trash; [card] is a second volume, where a move is a copy and a delete. */
    protected lateinit var storage: File
    protected lateinit var card: File

    @Before
    fun setUpVolumes() {
        SyscallLog.reset()
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
        Settings.TRASH_ENABLED.putValue(true)
        @Suppress("DEPRECATION")
        storage = Environment.getExternalStorageDirectory().apply { mkdirs() }
        card = dir("card")
        SyscallLog.volumes = listOf(card.path)
        // The trash knows volumes by their path under /storage, which does not exist here.
        val root = storage.path
        mockkObject(Trash)
        every { Trash.rootOf(any()) } answers {
            val path = firstArg<String>()
            if (path.startsWith("$root/")) root.takeUnless { path.startsWith("$root/${Trash.DIRECTORY_NAME}/") }
            else null
        }
        mockkObject(NioUtilsCompat)
        every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
            val fd = secondArg<java.io.FileDescriptor>()
            if (thirdArg<Int>() and OsConstants.O_ACCMODE == OsConstants.O_RDONLY) FileInputStream(fd).channel
            else FileOutputStream(fd).channel
        }
        startAgain()
        openVault()
        VaultSession.unlock {}
    }

    @After
    fun tearDownVolumes() {
        VaultSession.lock()
        awaitVaultSession()
        unmockkObject(Trash)
        unmockkObject(NioUtilsCompat)
        SyscallLog.reset()
        storage.listFiles()?.forEach { it.deleteRecursively() }
    }

    /** What a new process knows: only what is on the disk. */
    protected fun startAgain() {
        startJournalsAgain()
        val directory = File(application.noBackupFilesDir, "vault")
        VaultStore::class.java.field("directory").set(Vault.store, directory)
        // Not where there is no vault yet: looking does not make one.
        if (directory.exists() || File(application.noBackupFilesDir, "vault.keyset").exists()) openVault()
    }

    /** As the first use of the vault in a process: with the key that is on the disk, or a new one. */
    protected fun openVault() {
        val aead = try {
            Vault::class.java.getDeclaredMethod("loadOrCreateAead").apply { isAccessible = true }.invoke(Vault)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
        VaultStore::class.java.field("aead").set(Vault.store, aead as StreamingAead)
    }

    private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }

    /** What AppInitializers does on its background threads. */
    private fun startApp() {
        startAgain()
        putBackReplacedFiles()
        cleanUpLeftOverPartFiles()
        Trash.purgeExpired()
        Vault.cleanUp()
    }

    protected fun bytes(name: String, size: Int = 150_000): ByteArray = Random(name.hashCode()).nextBytes(size)

    /** A file with content of its own. */
    protected fun put(parent: File, name: String, size: Int = 150_000): File =
        File(parent, name).apply {
            parentFile!!.mkdirs()
            writeBytes(bytes(name, size))
        }

    protected val File.linux: Path
        get() = Paths.get(path)

    /** Where the user finds files, by the paths they had before: folders, trash and vault. */
    private fun filesOfTheUser(): Map<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        for (folder in listOf(storage, card)) {
            folder.walkTopDown().onEnter { it.name != Trash.DIRECTORY_NAME }
                .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }.forEach { files[it.path] = it.readBytes() }
        }
        for (entry in Trash.entries()) {
            entry.file.walkTopDown().filter { it.isFile }.forEach {
                files["trash of " + entry.originalPath + it.path.removePrefix(entry.file.path)] = it.readBytes()
            }
        }
        if (File(application.noBackupFilesDir, "vault").isDirectory) {
            val unreadable = mutableListOf<String>()
            for (entry in Vault.store.entries(unreadable)) {
                files["vault of " + entry.originalPath] = Vault.store.open(entry).use { it.readBytes() }
            }
            unreadable.forEach { files["unreadable in the vault: $it"] = ByteArray(0) }
        }
        return files
    }

    private val folders: List<File>
        get() = listOf(storage, card, application.noBackupFilesDir)

    /**
     * What must hold at every moment: each of [precious] is whole in at least one place where the user finds it, and
     * nothing is there that is neither one of them nor in [other] (what an operation may replace or make) nor whole by
     * [isWhole]. [check] gets the files for what else must hold. [leftovers]: part files may stay behind.
     */
    protected class Rules(
        val precious: List<ByteArray>,
        val other: List<ByteArray> = emptyList(),
        val isWhole: (String, ByteArray) -> Boolean = { _, _ -> false },
        val leftovers: Boolean = false,
        /** Copies whose source stays are not synced one by one: after a power cut a new one may be empty. */
        val isSourceKept: Boolean = false,
        /** The one step where something else is accepted, as the smaller harm: what comes next, and what is there. */
        val smallerHarm: (before: String, path: String, bytes: ByteArray) -> Boolean = { _, _, _ -> false },
        val check: (Map<String, ByteArray>) -> String? = { null }
    )

    private fun Rules.broken(powerCut: Boolean = false, before: String = ""): List<String> {
        val files = filesOfTheUser().let { files ->
            if (!powerCut || !isSourceKept) files
            else files.filter { (path, bytes) -> (precious + other).any { it.contentEquals(bytes) } || isWhole(path, bytes) }
        }
        val broken = mutableListOf<String>()
        precious.forEachIndexed { i, bytes ->
            if (files.none { (path, it) -> !isLeftover(path) && it.contentEquals(bytes) }) broken += "file $i is lost"
        }
        files.forEach { (path, bytes) ->
            if (".ordo-bak" in path) {
                // The old version of a file that was replaced: with both there, the next start cannot know whose the new
                // one is, and an old version too many is no loss. It must be whole, then.
                if ((precious + other).none { it.contentEquals(bytes) }) broken += "half an old file: $path"
            } else if (isLeftover(path)) {
                if (!leftovers && !powerCut) broken += "left behind: $path"
            } else if ((precious + other).none { it.contentEquals(bytes) } && !isWhole(path, bytes) &&
                !smallerHarm(before, path, bytes)) {
                broken += "half a file (${bytes.size} bytes): $path"
            }
        }
        check(files)?.let { broken += it }
        return broken
    }

    private fun report(what: String, runs: Int, problems: List<String>) {
        println("FAULTS $what: $runs runs, ${problems.size} problems")
        assertTrue("Only $runs steps were seen", runs > 0)
        assertTrue(problems.take(12).joinToString("\n", "$what: ${problems.size} problems\n"), problems.isEmpty())
    }

    /**
     * Runs [action], then puts every state of the disk it went through back, starts the app on it and looks. After a
     * [powerCut] a part file may stay, as its record is not synced.
     */
    protected fun killAtEveryStep(rules: Rules, powerCut: Boolean = false, action: () -> Unit) {
        val states = DiskSteps(folders, powerCut).record(action)
        assertTrue("Nothing changed on the disk", states.size > 1)
        val problems = states.flatMapIndexed { step, state ->
            state.putBack()
            startApp()
            rules.broken(powerCut, state.before).map { "killed at step $step, before ${state.before}: $it" }
        }
        report(if (powerCut) "power cut" else "kill", states.size, problems)
    }

    /**
     * Runs [action] once for every change it makes on the disk (and every read, with [reads]), always from the same start,
     * and does [fault] at that one. Then the files must be right as they are, and after the next start as well. While the
     * disk [isDead] nothing can be put right, so then only the next start counts.
     */
    protected fun atEveryStep(
        what: String, rules: Rules, reads: Boolean = false, action: () -> Unit, isDead: Boolean = false,
        after: () -> Unit = {}, fault: (DiskSteps.Call, isFirst: Boolean) -> Unit
    ) {
        val steps = DiskSteps(folders)
        val start = steps.take()
        val problems = mutableListOf<String>()
        var step = 0
        while (true) {
            start.putBack()
            startAgain()
            var calls = 0
            var at: String? = null
            DiskSteps.watch({
                if (reads || !it.isRead) {
                    if (calls == step) at = "$it"
                    if (calls++ >= step) fault(it, calls == step + 1)
                }
            }) { runCatching(action).onFailure { if (it is AssertionError) throw it } }
            Thread.interrupted()
            ShadowToast.reset()
            after()
            if (at == null) break
            if (!isDead) rules.broken().mapTo(problems) { "$what at step $step, $at: $it" }
            // As old as after a kill, see putBack().
            steps.take().putBack()
            startApp()
            rules.broken().mapTo(problems) { "$what at step $step, $at, after the next start: $it" }
            ++step
        }
        start.putBack()
        report(what, step, problems)
    }

    /**
     * Every way the disk can fail an operation, at every step: once, from there on, a read, access that is taken away, the
     * card pulled out, and the user's cancel.
     */
    protected fun failAtEveryStep(rules: Rules, action: () -> Unit) {
        atEveryStep("full", rules, false, action) { call, isFirst ->
            if (isFirst) call.fail(IOException("No space left on device"))
        }
        atEveryStep("dead", rules, true, action, isDead = true) { call, _ -> call.fail(IOException("I/O error")) }
        atEveryStep("unreadable", rules, true, action) { call, isFirst ->
            if (isFirst && call.isRead) call.fail(IOException("I/O error"))
        }
        atEveryStep("refused", rules, false, action, isDead = true) { call, _ -> call.fail(AccessDeniedException("")) }
        // Nothing on it can be found any more, until it is in again.
        val away = File(folder.root, "card pulled out")
        atEveryStep("pulled out", rules, true, action, isDead = true, after = {
            if (away.exists()) {
                assertTrue("something was made where the card was", !card.exists())
                assertTrue(away.renameTo(card))
            }
        }) { _, isFirst -> if (isFirst) assertTrue(card.renameTo(away)) }
        atEveryStep("cancel", rules, false, action) { _, isFirst -> if (isFirst) Thread.currentThread().interrupt() }
    }

    /**
     * [action] writes every new name to the disk before it is done. Else a power cut may undo the last rename, also after the
     * user has deleted the originals: the file has its part name again, and the next start deletes such files.
     */
    protected fun assertNamesAreSynced(action: () -> Unit) {
        SyscallLog.calls.clear()
        action()
        val calls = SyscallLog.calls.toList()
        val names = calls.withIndex().filter { (_, call) ->
            // One to another volume is only a try, and refused.
            call.startsWith("rename ") && !isLeftover(call) &&
                call.removePrefix("rename ").split(" -> ").map { SyscallLog.volumeOf(it) }.distinct().size == 1
        }
        assertTrue("$calls", names.isNotEmpty())
        for ((i, call) in names) {
            val folder = File(call.substringAfterLast(" -> ")).parent
            assertTrue("No sync of the folder after: $call", "fsync $folder" in calls.drop(i))
        }
    }

    private fun isLeftover(path: String): Boolean = path.substringAfterLast('/').let { it.startsWith(".") && ".ordo-" in it }
}
