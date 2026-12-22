/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.StringRes
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.remote.RemoteFileSystemException

/** What went wrong and what helps, in words for everybody. An error without such words keeps its technical text. */
internal fun Throwable.toUserMessage(context: Context): String =
    userMessageRes()?.let { context.getString(it) } ?: toString()

@StringRes
internal fun Throwable.userMessageRes(): Int? {
    val causes = generateSequence(this) { it.cause }.take(10).toList()
    val errno = causes.firstNotNullOfOrNull { (it as? SyscallException)?.errno ?: (it as? ErrnoException)?.errno }
    return when {
        causes.any { it is FileInUseException } -> R.string.file_job_reason_in_use
        causes.any { it is RemoteFileSystemException } -> R.string.file_job_reason_root
        causes.any { it is InvalidFileNameException } -> R.string.file_job_reason_name
        // Java streams only carry the system's text.
        errno == OsConstants.ENOSPC || errno == OsConstants.EDQUOT
            || causes.any { "ENOSPC" in it.message.orEmpty() } -> R.string.file_job_reason_full
        errno == OsConstants.EFBIG || causes.any { "EFBIG" in it.message.orEmpty() } -> R.string.file_job_reason_too_big
        errno == OsConstants.EIO || errno == OsConstants.ENODEV || errno == OsConstants.ENXIO
            || errno == OsConstants.ENOTCONN -> R.string.file_job_reason_drive
        causes.any { it is ReadOnlyFileSystemException } -> R.string.file_job_reason_read_only
        causes.any { it is AccessDeniedException } -> R.string.file_job_reason_access
        causes.any { it is NoSuchFileException } -> R.string.file_job_reason_gone
        causes.any {
            it is ConnectException || it is NoRouteToHostException || it is SocketException
                || it is SocketTimeoutException || it is UnknownHostException
        } -> R.string.file_job_reason_connection
        else -> null
    }
}

private const val INVALID_NAME_CHARACTERS = "\"*/:<>?\\|"

/**
 * [name] as SD cards, USB sticks, Windows servers and Android's shared storage accept it, the way Android itself
 * changes it; null when there is nothing to change.
 */
internal fun adaptFileName(name: String): String? =
    name.map { if (it in INVALID_NAME_CHARACTERS || it.code < 0x20 || it.code == 0x7f) '_' else it }.joinToString("")
        .takeIf { it != name }

/** The bytes missing in [free] for [needed], or null when it fits or [free] is unknown (0). */
internal fun missingSpace(needed: Long, free: Long): Long? = (needed - free).takeIf { free > 0 && it > 0 }
