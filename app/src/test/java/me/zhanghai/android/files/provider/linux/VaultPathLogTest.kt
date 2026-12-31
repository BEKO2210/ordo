/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.system.OsConstants
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class VaultPathLogTest {
    @get:Rule val folder = TemporaryFolder()
    private val secret = "private-vault-name.jpg"

    private fun checkLogs(action: () -> Unit) {
        val stderr = ByteArrayOutputStream()
        val previous = System.err
        ShadowLog.reset()
        try {
            System.setErr(PrintStream(stderr))
            action()
        } finally {
            System.setErr(previous)
        }
        assertFalse(stderr.toString().contains(secret))
        for (entry in ShadowLog.getLogs()) {
            assertFalse(secret in entry.msg.orEmpty())
            assertFalse(secret in entry.throwable?.stackTraceToString().orEmpty())
        }
    }

    @Test
    fun optionalLinuxAttributesNeverPrintThePathOrANestedMessage() {
        val path = folder.newFile(secret).path.toByteString()
        fun error(operation: String, errno: Int) = SyscallException(operation, errno, IOException(secret))
        mockkObject(LinuxUserPrincipalLookupService)
        try {
            every { LinuxUserPrincipalLookupService.getUserById(any()) } throws error("getpwuid", OsConstants.EIO)
            every { LinuxUserPrincipalLookupService.getGroupById(any()) } throws error("getgrgid", OsConstants.EIO)
            checkLogs {
                for (noFollow in listOf(true, false)) {
                    val view = LocalLinuxFileAttributeView(path, noFollow)
                    SyscallLog.fileContext = { throw error("getfilecon", OsConstants.ENOTSUP) }
                    assertNull(view.readAttributes().seLinuxContext())
                    SyscallLog.fileContext = { throw error("getfilecon", OsConstants.ENODATA) }
                    assertEquals(ByteString.EMPTY, view.readAttributes().seLinuxContext())
                }
            }
        } finally {
            SyscallLog.reset()
            unmockkObject(LinuxUserPrincipalLookupService)
        }
    }

    @Test
    @Config(sdk = [29])
    fun androidTenDeletionCallbackDoesNotPrintTheRemovedName() {
        useRobolectricApplication()
        val finished = CountDownLatch(1)
        val file = object : File(folder.root, secret) {
            override fun getCanonicalFile(): File {
                // Queue behind the catch block on MediaScanner's own worker.
                Handler(checkNotNull(Looper.myLooper())).post { finished.countDown() }
                throw IOException(path, IllegalStateException(path))
            }
        }
        mockkStatic(MediaScannerConnection::class)
        try {
            every { MediaScannerConnection.scanFile(any(), any(), null, any()) } answers {
                lastArg<MediaScannerConnection.OnScanCompletedListener>().onScanCompleted(file.path, Uri.EMPTY)
            }
            checkLogs {
                MediaScanner.scan(file, isDeleted = true)
                assertTrue(finished.await(10, TimeUnit.SECONDS))
            }
        } finally {
            unmockkStatic(MediaScannerConnection::class)
        }
    }
}
