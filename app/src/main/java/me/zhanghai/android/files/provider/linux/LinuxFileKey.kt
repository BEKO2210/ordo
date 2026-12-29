/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.linux

import android.os.Parcelable
import java.io.File
import me.zhanghai.android.files.analysis.DuplicateStamp
import kotlinx.parcelize.Parcelize

@Parcelize
internal data class LinuxFileKey(
    private val deviceId: Long,
    private val inodeNumber: Long
) : Parcelable {
    fun onSameDevice(other: LinuxFileKey) = deviceId == other.deviceId

    // FAT can allocate a new inode after eviction. A match with unequal keys
    // permits a content comparison, never deletion or replacement on its own.
    fun matches(other: LinuxFileKey, path: String): Boolean =
        onSameDevice(other) && (this == other || DuplicateStamp.mayRecycleInode(File(path)))
}
