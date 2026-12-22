/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import android.os.Environment
import java.io.File
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java8.nio.file.Path
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Success
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShowFileListLiveDataTest {
    private val fs = NioTestFileSystem()
    private lateinit var source: File

    @Before
    fun setUp() {
        useRobolectricApplication()
        @Suppress("DEPRECATION")
        source = File(Environment.getExternalStorageDirectory(), "show-live-data-${System.nanoTime()}")
        source.mkdirs()
        // The Linux provider needs native syscalls: reading a Linux path's attributes is routed to the java.nio one.
        mockkStatic("me.zhanghai.android.files.file.FileItemKt")
        every { match<Path> { it is LinuxPath }.loadFileItem(any()) } answers {
            fs.path(File(firstArg<Path>().toString())).loadFileItem()
        }
    }

    @After
    fun tearDown() {
        unmockkStatic("me.zhanghai.android.files.file.FileItemKt")
        source.deleteRecursively()
    }

    @Test
    fun requestTokensAcceptOnlyShowPlansAndReleaseMakesThemVoid() {
        val show = request(CommandPlan(action = "show", source = "test"))
        val token = ShowFileListLiveData.Request.register(show)
        val intent = Intent().putExtra(FileListActivity.EXTRA_SHOW_TOKEN, token)
        assertSame(show, ShowFileListLiveData.Request.from(intent))

        ShowFileListLiveData.Request.release(intent)

        assertNull(ShowFileListLiveData.Request.from(intent))
        val move = request(CommandPlan(action = "move", source = "test"))
        val moveIntent = Intent().putExtra(
            FileListActivity.EXTRA_SHOW_TOKEN, ShowFileListLiveData.Request.register(move)
        )
        assertNull(ShowFileListLiveData.Request.from(moveIntent))
        ShowFileListLiveData.Request.release(moveIntent)
        assertNull(ShowFileListLiveData.Request.from(Intent()))
    }

    @Test
    fun loadsMatchingFilesAndAppliesTheListQueryCaseInsensitively() {
        File(source, "Quarterly Report.txt").writeText("report")
        File(source, "photo.jpg").writeText("photo")
        File(source, ".hidden Report.txt").writeText("hidden")
        val liveData = ShowFileListLiveData(
            request(CommandPlan(action = "show", source = "test")), "REPORT"
        )
        val states = mutableListOf<Any>()
        liveData.observeForever { it?.let(states::add) }

        assertTrue(states.first() is Loading<*>)
        idleMainUntil { liveData.value is Success }
        assertEquals(
            listOf("Quarterly Report.txt"), liveData.value!!.value!!.map { it.path.fileName.toString() }
        )

        File(source, "Second report.md").writeText("second")
        liveData.loadValue()
        assertTrue(liveData.value is Loading)
        assertEquals(listOf("Quarterly Report.txt"), liveData.value!!.value!!.map { it.path.fileName.toString() })
        idleMainUntil { liveData.value is Success && liveData.value!!.value!!.size == 2 }
        assertEquals(
            setOf("Quarterly Report.txt", "Second report.md"),
            liveData.value!!.value!!.map { it.path.fileName.toString() }.toSet()
        )
        liveData.close()
    }

    private fun request(plan: CommandPlan) =
        ShowFileListLiveData.Request(plan, listOf(source), "Results", "matching files")
}
