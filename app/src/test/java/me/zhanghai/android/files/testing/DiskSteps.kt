/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.function.Consumer
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal

/**
 * Stops at every single change something makes on the disk. [record] keeps a copy of [folders] from right before each of
 * them: a killed process leaves one of these. [watch] lets a test do something at a change, or let it fail.
 *
 * With [powerCut] a file whose content was not synced is empty, as after a power loss on f2fs and ext4: they keep the
 * names, but not yet what is in the files.
 *
 * shortcut: FileChannel.force() counts for all files, as it does not tell which one it is; and names are never lost.
 */
class DiskSteps(private val folders: List<File>, private val powerCut: Boolean = false) {
    /** [before]: the change that did not happen any more. */
    class State(val before: String, private val trees: Map<File, Map<String, Any>>, private val times: Map<File, Long>) {
        /** All files get times two days earlier than they had: what the killed process left is older than the next one. */
        fun putBack(ageMillis: Long = TWO_DAYS) {
            for ((folder, tree) in trees) {
                folder.listFiles()?.forEach { it.deleteRecursively() }
                folder.mkdirs()
                for ((path, what) in tree) {
                    val file = File(folder, path)
                    when (what) {
                        is ByteArray -> file.writeBytes(what)
                        is String -> Files.createSymbolicLink(file.toPath(), Paths.get(what))
                        else -> file.mkdirs()
                    }
                }
                for (path in tree.keys) {
                    val file = File(folder, path)
                    if (!Files.isSymbolicLink(file.toPath())) file.setLastModified(times.getValue(file) - ageMillis)
                }
            }
        }

        internal fun hasSameDiskAs(other: State?): Boolean = other != null && trees == other.trees && times == other.times
    }

    // By the file itself, whatever it is called: its content at the last sync.
    private var synced: Map<Any, ByteArray>? = null

    private val nothing = ByteArray(0)

    // One array per content, so the many copies cost little and compare fast.
    private val contents = hashMapOf(listOf<Any>(0, nothing.contentHashCode()) to nothing)

    fun take(before: String = ""): State {
        val times = HashMap<File, Long>()
        val written = HashMap<Any, ByteArray>()
        val trees = folders.associateWith { folder ->
            folder.walkTopDown().onEnter { it == folder || !Files.isSymbolicLink(it.toPath()) }.filter { it != folder }
                .associate { file ->
                    val attributes = Files.readAttributes(
                        file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
                    )
                    times[file] = attributes.lastModifiedTime().toMillis()
                    file.relativeTo(folder).path to when {
                        attributes.isSymbolicLink -> Files.readSymbolicLink(file.toPath()).toString()
                        attributes.isDirectory -> Unit
                        else -> file.readBytes().let { bytes ->
                            contents.getOrPut(listOf(bytes.size, bytes.contentHashCode())) { bytes }
                        }.also { written[attributes.fileKey()] = it }.let { bytes ->
                            if (!powerCut || synced?.get(attributes.fileKey()).let { it == null && synced == null || it === bytes }) bytes
                            else nothing
                        }
                    }
                }
        }
        val descriptor = before.takeIf { it.startsWith("io.FileDescriptor.sync(") }?.filter { it.isDigit() }
        if (descriptor != null) {
            val file = Files.readSymbolicLink(Paths.get("/proc/self/fd/$descriptor"))
            if (Files.exists(file)) {
                val key = Files.readAttributes(file, BasicFileAttributes::class.java).fileKey()
                written[key]?.let { synced = synced!! + (key to it) }
            }
        } else if (synced == null || ".force(" in before) {
            synced = written
        }
        return State(before, trees, times)
    }

    /** Every different state of the disk while [action] runs on this thread, the last one with all of it done. */
    fun record(action: () -> Unit): List<State> {
        val states = mutableListOf<State>()
        fun step(before: String) {
            take(before).takeUnless { it.hasSameDiskAs(states.lastOrNull()) }?.let { states += it }
        }
        watch({ if (!it.isRead) step("$it") }, action)
        step("the end")
        return states
    }

    /** One change on the disk that is about to be made, or a read. */
    class Call(private val call: Array<Any?>) {
        val method: String
            get() = (call[0] as String).substringAfterLast("java.").substringAfterLast("nio.")

        /** The new name of a rename, null for any other call. */
        val renameTarget: File?
            get() = if (method == "io.File.renameTo") (call[1] as Array<*>)[0] as File else null

        val isRead: Boolean
            get() = method.endsWith(".read")

        /** The call does not happen and reports [error], or "false" where that is all java.io.File says. */
        fun fail(error: IOException) {
            if (method.startsWith("io.File.")) call[2] = error else throw error
        }

        override fun toString(): String = method + (call[1] as Array<*>).joinToString(prefix = "(", postfix = ")") {
            if (it is ByteArray) "${it.size} bytes" else "$it"
        }
    }

    companion object {
        private const val TWO_DAYS = 2 * 24 * 60 * 60 * 1000L

        /** As some drivers for cards: java.io.File cannot rename over a file in this folder. */
        var refusesToRenameOverIn: File? = null

        /**
         * Runs [action] with [onCall] told of every change this thread makes on the disk, except for what [onCall] does
         * itself and what Android writes for settings: it does that on this thread or on its own, as it likes.
         */
        fun watch(onCall: (Call) -> Unit, action: () -> Unit) {
            DiskHooks.install()
            val thread = Thread.currentThread()
            var isBusy = false
            System.getProperties()[DiskHooks.LISTENER] = Consumer<Array<Any?>> {
                if (Thread.currentThread() === thread && !isBusy &&
                    Throwable().stackTrace.none { frame -> frame.className == "android.app.SharedPreferencesImpl" }) {
                    isBusy = true
                    try {
                        val call = Call(it)
                        onCall(call)
                        val target = call.renameTarget
                        if (target != null && refusesToRenameOverIn?.let { folder -> target.startsWith(folder) } == true &&
                            target.exists()) call.fail(IOException("Exists"))
                    } finally {
                        isBusy = false
                    }
                }
            }
            try {
                action()
            } finally {
                System.getProperties().remove(DiskHooks.LISTENER)
            }
        }
    }
}

/**
 * The journals of a new process: they know what is on the disk of this test's app, and no copy is running. It does not know
 * either which servers let nobody rename.
 */
internal fun startJournalsAgain() {
    fun field(name: String) = PartFileJournal::class.java.getDeclaredField(name).apply { isAccessible = true }
    for ((journal, name) in listOf(partFileJournal!! to "part-files", replaceJournal!! to "replaced-files")) {
        field("file").set(journal, File(application.noBackupFilesDir, name))
        (field("live").get(journal) as MutableList<*>).clear()
    }
    (ForeignCopyMove::class.java.getDeclaredField("renameRefused").apply { isAccessible = true }.get(null) as MutableSet<*>)
        .clear()
}
