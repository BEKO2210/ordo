/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.StringRes
import at.bitfire.dav4jvm.exception.HttpException
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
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
import me.zhanghai.android.files.provider.common.PendingReplacementException
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.UnsavedTextException
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.remote.RemoteFileSystemException
import me.zhanghai.android.files.storage.VolumeAccessRequiredException

/** What went wrong and what helps, in words for everybody. An error without such words keeps its technical text. */
internal fun Throwable.toUserMessage(context: Context): String =
    // Never a class name: it says nothing to anybody but us, and the log has it.
    userMessageRes()?.let { context.getString(it) } ?: localizedMessage?.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.file_job_reason_unknown)

@StringRes
internal fun Throwable.userMessageRes(): Int? {
    val causes = generateSequence(this) { it.cause }.take(10).toList()
    val errno = causes.firstNotNullOfOrNull { (it as? SyscallException)?.errno ?: (it as? ErrnoException)?.errno }
    return when {
        causes.any { it is DamagedVaultNameException } -> R.string.file_job_vault_damaged_name
        causes.any { it is PendingReplacementException } -> R.string.file_job_reason_pending_replacement
        causes.any { it is UnsavedTextException } -> R.string.file_job_reason_unsaved_text
        causes.any { it is FileInUseException } -> R.string.file_job_reason_in_use
        causes.any { it is RemoteFileSystemException } -> R.string.file_job_reason_root
        causes.any { it is InvalidFileNameException } -> R.string.file_job_reason_name
        // Java streams only carry the system's text.
        errno == OsConstants.ENOSPC || errno == OsConstants.EDQUOT
            || causes.any {
                "ENOSPC" in it.message.orEmpty() || "No space left on device" in it.message.orEmpty()
                    || it is HttpException && it.code == HTTP_INSUFFICIENT_STORAGE
                    || it is SMBApiException && it.status == NtStatus.STATUS_DISK_FULL
            } -> R.string.file_job_reason_full
        errno == OsConstants.EFBIG || causes.any { "EFBIG" in it.message.orEmpty() } -> R.string.file_job_reason_too_big
        errno == OsConstants.EIO || errno == OsConstants.ENODEV || errno == OsConstants.ENXIO
            || errno == OsConstants.ENOTCONN -> R.string.file_job_reason_drive
        // The inside of an archive says it with the second.
        causes.any { it is ReadOnlyFileSystemException || it is UnsupportedOperationException } -> R.string.file_job_reason_read_only
        causes.any { SERVER_REMOVED_TEXTS.any { text -> it.message.orEmpty().startsWith(text) } } ->
            R.string.file_job_reason_server_removed
        causes.any { it is AccessDeniedException || it is VolumeAccessRequiredException } -> R.string.file_job_reason_access
        causes.any { it is NoSuchFileException } -> R.string.file_job_reason_gone
        causes.any {
            it is ConnectException || it is NoRouteToHostException || it is SocketException
                || it is SocketTimeoutException || it is UnknownHostException || it is TransportException
                || LOST_CONNECTION_TEXTS.any { text -> text in it.message.orEmpty() }
        } -> R.string.file_job_reason_connection
        else -> null
    }
}

private const val HTTP_INSUFFICIENT_STORAGE = 507

/** Our own network clients, asked for a server that is not among the storages any more. */
private val SERVER_REMOVED_TEXTS = listOf("No password found for ", "No authentication found for ")

/** How sshj, smbj, OkHttp and an SMB server say it, in this order; none of them has an exception for it alone. */
private val LOST_CONNECTION_TEXTS = listOf(
    "Broken transport", "Share has already been closed", "unexpected end of stream",
    "STATUS_NETWORK_NAME_DELETED", "STATUS_NETWORK_SESSION_EXPIRED", "STATUS_USER_SESSION_DELETED"
)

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
