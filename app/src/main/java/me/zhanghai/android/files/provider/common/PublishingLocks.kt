/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.File
import java.io.InterruptedIOException
import java8.nio.file.Path
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import java.util.concurrent.locks.ReentrantLock

internal object PublishingLocks {
    // Hash collisions share a lock, so visiting more folders never grows the registry.
    private val locks = Array(256) { ReentrantLock() }

    fun lockFor(target: Path): ReentrantLock {
        if (target is LinuxPath) return lockFor(target.toByteString())
        val parent = target.toAbsolutePath().parent ?: target.toAbsolutePath()
        val canonical = try {
            parent.toRealPath()
        } catch (_: UnsupportedOperationException) {
            parent.normalize()
        }
        return locks[canonical.toUri().hashCode() and 255]
    }

    fun lockFor(target: ByteString): ReentrantLock {
        val slash = target.lastIndexOf('/'.code.toByte())
        val parent = if (slash < 0) ".".toByteString() else target.substring(0, slash + 1)
        val text = parent.toString()
        val canonical = if (text.toByteString() == parent) {
            File(text).canonicalPath.toByteString()
        } else {
            try {
                Syscall.realpath(parent)
            } catch (e: SyscallException) {
                throw e.toFileSystemException(text)
            }
        }
        return locks[canonical.hashCode() and 255]
    }

    inline fun <T> withTarget(target: Path, action: () -> T): T = withLock(lockFor(target), action)

    inline fun <T> withTarget(target: ByteString, action: () -> T): T = withLock(lockFor(target), action)

    inline fun <T> withLock(lock: ReentrantLock, action: () -> T): T {
        try {
            lock.lockInterruptibly()
        } catch (e: InterruptedException) {
            throw InterruptedIOException().apply { initCause(e) }
        }
        try {
            return action()
        } finally {
            lock.unlock()
        }
    }
}
