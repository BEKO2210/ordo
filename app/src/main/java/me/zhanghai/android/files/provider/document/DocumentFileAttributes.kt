/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.document

import android.net.Uri
import android.os.Parcelable
import java.time.Instant
import java8.nio.file.attribute.FileTime
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.provider.common.AbstractContentProviderFileAttributes
import me.zhanghai.android.files.provider.common.FileTimeParceler
import me.zhanghai.android.files.provider.common.ReportedFileMetadata

@Parcelize
internal class DocumentFileAttributes(
    override val lastModifiedTime: @WriteWith<FileTimeParceler> FileTime,
    override val mimeType: String?,
    override val size: Long,
    override val fileKey: Parcelable,
    private val flags: Int,
    override val reportedSize: Long? = size,
    override val hasLastModifiedTime: Boolean = true
) : AbstractContentProviderFileAttributes(), ReportedFileMetadata {
    fun flags(): Int = flags

    companion object {
        fun from(
            lastModifiedTimeMillis: Long?,
            mimeType: String?,
            size: Long?,
            flags: Int,
            uri: Uri
        ): DocumentFileAttributes {
            val lastModifiedTime = FileTime.from(Instant.ofEpochMilli(lastModifiedTimeMillis ?: 0))
            val fileKey = uri
            return DocumentFileAttributes(lastModifiedTime, mimeType, size ?: 0, fileKey, flags, size,
                lastModifiedTimeMillis != null)
        }
    }
}
