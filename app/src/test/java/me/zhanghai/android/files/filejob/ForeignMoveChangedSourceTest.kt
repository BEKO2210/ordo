/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.ReportedFileMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class ForeignMoveChangedSourceTest : FileJobTestBase() {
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
