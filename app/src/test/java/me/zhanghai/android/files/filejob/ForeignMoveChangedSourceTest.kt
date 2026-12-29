/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.ReportedFileMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class ForeignMoveChangedSourceTest : FileJobTestBase() {
    @Test
    fun lateSourceTimeOrSizeNeedsOnlyOneComparisonAndTransientTimeNone() {
        for (field in listOf("time", "size", "transient")) {
            val source = file("$field.txt", "all bytes")
            assertTrue(source.setLastModified(1_600_000_000_000))
            val target = File(dir("to"), source.name)
            val destination = NioTestFileSystem()
            var published = false
            var checks = 0
            var reads = 0
            var comparisons = 0
            destination.afterMove = { published = true }
            fs.beforeRead = { ++reads }
            destination.beforeRead = { ++comparisons }
            fs.wrapAttributes = { attributes ->
                val late = published
                if (late) ++checks
                object : BasicFileAttributes by attributes {
                    override fun size() = if (!late && field == "size") 0L else attributes.size()
                    override fun lastModifiedTime() = when {
                        field == "time" && !late || field == "transient" && checks == 1 -> FileTime.fromMillis(0)
                        else -> attributes.lastModifiedTime()
                    }
                }
            }

            ForeignCopyMove.move(source.path(), destination.path(target))

            assertFalse(source.exists())
            assertEquals("all bytes", target.readText())
            assertEquals(if (field == "transient") 1 else 2, reads)
            assertEquals(reads - 1, comparisons)
        }
    }

    @Test
    fun unreadableSourceDuringComparisonKeepsBothFiles() {
        val source = file("source.txt", "old")
        val target = File(dir("to"), source.name)
        val destination = NioTestFileSystem()
        destination.afterMove = {
            assertTrue(source.setLastModified(10_000))
            fs.beforeRead = { throw IOException("offline") }
        }
        assertThrows(IOException::class.java) { ForeignCopyMove.move(source.path(), destination.path(target)) }
        assertEquals("old", source.readText())
        assertEquals("old", target.readText())
    }

    @Test
    fun changedSourceIdentityDuringComparisonKeepsBothNames() {
        val source = file("source.txt", "old")
        val target = File(dir("to"), source.name)
        val destination = NioTestFileSystem()
        destination.afterMove = { assertTrue(source.setLastModified(10_000)) }
        destination.beforeRead = { assertTrue(file("twin.txt", "new").renameTo(source)) }
        assertThrows(IOException::class.java) { ForeignCopyMove.move(source.path(), destination.path(target)) }
        assertEquals("new", source.readText())
        assertEquals("old", target.readText())
    }

    @Test
    fun lateSizeTriggersOneReadAndNeverDeletesAReplacementPart() {
        for (swap in listOf(false, true)) {
            val source = file("source-$swap.txt", "old")
            val destination = NioTestFileSystem()
            val target = File(dir("archive-$swap"), source.name)
            val part = ForeignCopyMove.partFile(destination.path(target))
            var reads = 0
            destination.wrapAttributes = { attributes ->
                object : BasicFileAttributes by attributes {
                    override fun size() = 0L
                }
            }
            destination.beforeRead = {
                assertEquals(part, it)
                ++reads
                if (swap) assertTrue(file("other.txt", "new").renameTo(it.toFile()))
                destination.wrapAttributes = { attributes -> attributes }
            }
            if (swap) {
                assertThrows(IOException::class.java) { ForeignCopyMove.move(source.path(), destination.path(target)) }
                assertEquals("new", part.toFile().readText())
                assertEquals("old", source.readText())
            } else {
                ForeignCopyMove.move(source.path(), destination.path(target))
                assertEquals("old", target.readText())
                assertFalse(source.exists())
            }
            assertEquals(1, reads)
        }
    }

    @Test
    fun replacingTheTargetWhileSettingTimesKeepsBothFiles() {
        for (other in listOf("x", "new")) {
            val source = file("source-$other/file.zip", "old")
            val destination = NioTestFileSystem()
            val target = File(dir("archive-$other"), source.name)
            destination.beforeSetTimes = {
                assertEquals(destination.path(target), it)
                assertTrue(file("replacement-$other", other).renameTo(target))
            }
            org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                me.zhanghai.android.files.provider.common.ForeignCopyMove.move(source.path(), destination.path(target))
            }
            assertEquals("old", source.readText())
            assertEquals(other, target.readText())
        }
    }

    @Test
    fun replacingTheSourceWithATwinAfterPublicationCannotDeleteIt() {
        val source = file("source/photo.jpg", "old").apply { setLastModified(1_500_000_000_000) }
        val destination = NioTestFileSystem()
        val target = java.io.File(dir("archive"), source.name)
        destination.afterMove = {
            if (it == destination.path(target)) {
                val twin = file("other.jpg", "new").apply { setLastModified(source.lastModified()) }
                assertTrue(twin.renameTo(source))
            }
        }
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            me.zhanghai.android.files.provider.common.ForeignCopyMove.move(source.path(), destination.path(target))
        }
        assertEquals("new", source.readText())
        assertEquals("old", target.readText())
    }

    @Test
    fun aForeignSourceChangedAfterPublicationIsKeptAndReportedInUse() {
        for (changesSize in listOf(false, true)) {
            val source = file("source-$changesSize/photo.jpg", "old")
            assertTrue(source.setLastModified(1_500_000_000_000))
            val target = dir("target-$changesSize")
            val destination = NioTestFileSystem()
            destination.afterMove = { path ->
                if (path.fileName.toString() == source.name) {
                    source.writeText(if (changesSize) "a longer version" else "new")
                    assertTrue(source.setLastModified(1_600_000_000_000))
                }
            }
            val prompts = ScriptedPrompts().apply {
                onError = { _, message ->
                    assertTrue(message.contains(RuntimeEnvironment.getApplication().getString(R.string.file_job_reason_in_use)))
                    ErrorResult(FileJobErrorAction.NEGATIVE, false)
                }
            }

            MoveFileJob(listOf(source.path()), destination.path(target)).runJobOk(prompts)

            assertEquals(if (changesSize) "a longer version" else "new", source.readText())
            assertEquals(1, prompts.errors.size)
            assertTrue(prompts.conflicts.isEmpty())
            assertTrue(!File(target, source.name).exists())
        }
    }

    @Test
    fun aProviderReportingOnlyOneAttributeStillProtectsAChangedSource() {
        for (reportsSize in listOf(false, true)) {
            val source = file("source-$reportsSize/photo.jpg", "old")
            assertTrue(source.setLastModified(1_500_000_000_000))
            val target = dir("target-$reportsSize")
            fs.wrapAttributes = { attributes ->
                object : BasicFileAttributes by attributes, ReportedFileMetadata {
                    override val reportedSize = attributes.size().takeIf { reportsSize }
                    override val hasLastModifiedTime = !reportsSize
                }
            }
            val destination = NioTestFileSystem()
            destination.afterMove = { path ->
                if (path.fileName.toString() == source.name) {
                    source.writeText(if (reportsSize) "a longer version" else "new")
                    assertTrue(source.setLastModified(1_600_000_000_000))
                }
            }
            val prompts = ScriptedPrompts().apply {
                onError = { _, message ->
                    assertTrue(message.contains(RuntimeEnvironment.getApplication().getString(R.string.file_job_reason_in_use)))
                    ErrorResult(FileJobErrorAction.NEGATIVE, false)
                }
            }

            MoveFileJob(listOf(source.path()), destination.path(target)).runJobOk(prompts)

            assertEquals(if (reportsSize) "a longer version" else "new", source.readText())
            assertEquals(1, prompts.errors.size)
        }
    }

    @Test
    fun aProviderWithoutSizeOrTimeCanStillMoveAFile() {
        val source = file("source/photo.jpg", "photo")
        val target = dir("target")
        fs.wrapAttributes = { attributes ->
            object : BasicFileAttributes by attributes, ReportedFileMetadata {
                override val reportedSize: Long? = null
                override val hasLastModifiedTime = false
            }
        }

        MoveFileJob(listOf(source.path()), NioTestFileSystem().path(target)).runJobOk()

        assertEquals("photo", File(target, source.name).readText())
        assertFalse(source.exists())
    }
}
