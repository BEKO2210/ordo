/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.legalName
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.isValidNewFileName
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.shadows.ShadowToast

private fun File.times(): List<java.nio.file.attribute.FileTime> {
    // Reading can update atime and renaming changes ctime. Compare mtime and birth time before reading.
    val attrs = Files.readAttributes(toPath(), BasicFileAttributes::class.java)
    return listOf(attrs.lastModifiedTime(), attrs.creationTime(), attrs.lastAccessTime())
}

class FileLawTest : KillTestBase() {
    // Against a hang only: a slow machine was cut off in the middle at 9 s, and a restore then looked incomplete.
    @Test(timeout = 60_000)
    fun renameBackPreservesNameTimesAndBytes() {
        val dir = dir("rename", storage)
        draws(12617, edges = listOf("a", "A", "é", "e\u0301", "-a", "a ", "a.", "😀", "שלום", "x".repeat(255))
            .map { it.toByteArray() }, generate = { legalName().toByteArray() }) { input ->
            val name = input.decodeToString()
            if (!name.isValidNewFileName) return@draws
            val source = File(dir, name)
            val other = File(dir, if (name == "a") "A" else "a")
            val content = bytes(name, input.size)
            try {
                source.writeBytes(content)
                check(source.setLastModified(1_700_000_000_000))
                val times = source.times()
                source.linux.moveTo(other.linux, StandardCopyOption.ATOMIC_MOVE)
                check(dir.list()!!.single() == other.name)
                other.linux.moveTo(source.linux, StandardCopyOption.ATOMIC_MOVE)
                check(dir.list()!!.single() == name && source.times() == times)
                check(source.readBytes().contentEquals(content))
            } finally {
                SyscallLog.calls.clear()
                dir.listFiles()!!.forEach { check(it.delete()) }
            }
        }
    }

    // Against a hang only: a slow machine was cut off in the middle at 9 s, and a restore then looked incomplete.
    @Test(timeout = 60_000)
    fun restoreEvenWhenParentOrNameChanged() {
        // Batch restores like a multi-selection. A collision preserves the occupant and changes only the leaf.
        draws(12618, count = 32, generate = { List(64) { legalName() }.joinToString("\n").toByteArray() }) { input ->
            val names = input.decodeToString().lines().filter { it.isValidNewFileName }
            if (names.isEmpty()) return@draws
            val batch = dir("batch", storage)
            try {
                val originals = names.mapIndexed { i, name ->
                    val parent = dir("p$i", batch)
                    val source = put(parent, name, i)
                    check(source.setLastModified(1_700_000_000_000 + i * 1000L))
                    val times = source.times()
                    val record = Trash.moveToTrashEntry(source.linux)
                    check(!source.exists())
                    val entry = Trash.parseInfo(record.id, storage.path, Trash.readInfo(record.infoFile)!!)!!
                    when (i % 3) {
                        1 -> source.writeText("occupied")
                        2 -> check(parent.delete())
                    }
                    Triple(entry, source, times)
                }
                val job = RestoreTrashJob(originals.map { it.first })
                job.runJob()
                check(job.restoredPaths.size == names.size)
                originals.forEachIndexed { i, (entry, source, times) ->
                    val restored = File(job.restoredPaths[i].toString())
                    if (i % 3 == 1) {
                        check(restored != source && restored.parent == source.parent && source.readText() == "occupied")
                    } else check(restored == source)
                    check(restored.times() == times && restored.readBytes().contentEquals(bytes(source.name, i)))
                    check(!entry.file.exists() && !entry.infoFile.exists())
                }
            } finally {
                ShadowToast.reset()
                SyscallLog.calls.clear()
                check(batch.deleteRecursively())
                check(File(storage, Trash.DIRECTORY_NAME).deleteRecursively())
            }
        }
    }

    @Test
    fun twoGenerationsShareNoPayload() {
        val source = File(storage, "a.jpg")
        val entries = listOf("first", "second").map {
            source.writeText(it)
            Trash.moveToTrashEntry(source.linux)
        }
        RestoreTrashJob(entries).runJob()
        check(source.readText() == "first" && File(storage, "a (1).jpg").readText() == "second")
    }
}

@org.junit.runner.RunWith(org.junit.runners.Parameterized::class)
class TreeLawTest(private val seed: Int) {
    companion object {
        @JvmStatic
        @org.junit.runners.Parameterized.Parameters(name = "seed={0}")
        fun seeds() = (12630..12645).toList()
    }

    @get:Rule val folder = TemporaryFolder()
    @get:Rule val noJournal = NoJournal()

    // Against a hang only: a slow machine was cut off in the middle at 9 s, and a restore then looked incomplete.
    @Test(timeout = 60_000)
    fun thirtyOperationsAgreeWithModel() {
        val fs = NioTestFileSystem()
        val root = folder.root
        // 128 independent histories of 30 random operations. A byte chooses the operation and its operands.
        draws(seed, count = 128, generate = { nextBytes(30) }) { history ->
            val directories = mutableSetOf<String>()
            val model = linkedMapOf<String, List<Byte>>()
            try {
                for ((i, byte) in history.withIndex()) {
                    val choice = byte.toInt() and 255
                    val leaf = "${choice % 3}/f$i"
                    val target = File(root, leaf)
                    val op = if (model.isEmpty()) 0 else choice % 4
                    if (op != 3) directories.add(leaf.substringBefore('/'))
                    if (op == 0) {
                        target.parentFile!!.mkdirs()
                        val data = history.copyOfRange(0, i + 1)
                        target.writeBytes(data)
                        model[leaf] = data.toList()
                    } else {
                        val key = model.keys.elementAt((choice / 4) % model.size)
                        val path = fs.path(File(root, key))
                        if (op == 3) {
                            path.delete()
                            model.remove(key)
                        } else {
                            target.parentFile!!.mkdirs()
                            if (op == 1) path.copyTo(fs.path(target)) else path.moveTo(fs.path(target))
                            model[leaf] = model.getValue(key)
                            if (op == 2) model.remove(key)
                        }
                    }
                }
                val disk = root.walkTopDown().filter { it.isFile }.associate {
                    it.relativeTo(root).path to it.readBytes().toList()
                }
                check(disk == model)
                check(root.walkTopDown().filter { it != root && it.isDirectory }
                    .map { it.relativeTo(root).path }.toSet() == directories)
            } finally {
                root.listFiles()!!.forEach { check(it.deleteRecursively()) }
            }
        }
    }
}
