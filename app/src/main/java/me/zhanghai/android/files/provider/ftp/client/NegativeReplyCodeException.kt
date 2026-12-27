package me.zhanghai.android.files.provider.ftp.client

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException

class NegativeReplyCodeException(
    private val replyCode: Int,
    replyString: String
) : IOException(replyString) {
    /** Not allowed or not known to the server: the command itself, or this name. */
    val isRefusal: Boolean
        get() = replyCode == FTPReply.FILE_UNAVAILABLE || replyCode == FTPReply.FILE_NAME_NOT_ALLOWED
            || replyCode == FTPReply.UNRECOGNIZED_COMMAND || replyCode == FTPReply.COMMAND_NOT_IMPLEMENTED

    fun toFileSystemException(file: String?, other: String? = null): FileSystemException =
        when (replyCode) {
            FTPReply.NOT_LOGGED_IN, FTPReply.NEED_ACCOUNT_FOR_STORING_FILES ->
                AccessDeniedException(file, other, message)
            // These two also stand for "not allowed" and "there already"; only the text tells them apart.
            FTPReply.FILE_UNAVAILABLE, FTPReply.FILE_NAME_NOT_ALLOWED -> when {
                DENIED.containsMatchIn(message.orEmpty()) -> AccessDeniedException(file, other, message)
                EXISTS.containsMatchIn(message.orEmpty()) -> FileAlreadyExistsException(file, other, message)
                replyCode == FTPReply.FILE_UNAVAILABLE -> NoSuchFileException(file, other, message)
                else -> InvalidFileNameException(file, other, message)
            }
            else -> FileSystemException(file, other, message)
        }.apply { initCause(this@NegativeReplyCodeException) }

    private companion object {
        // ProFTPD, vsftpd, Pure-FTPd, FileZilla; IIS; Apache FtpServer.
        val DENIED = Regex("(permission|access is) denied|no permission|not permitted", RegexOption.IGNORE_CASE)
        val EXISTS = Regex("(file|already) exists", RegexOption.IGNORE_CASE)
    }
}

internal fun FTPClient.createNegativeReplyCodeException() =
    NegativeReplyCodeException(replyCode, replyString)

internal fun FTPClient.throwNegativeReplyCodeException(): Nothing {
    throw createNegativeReplyCodeException()
}
