/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.Parcel
import android.os.Parcelable
import java8.nio.file.Path
import me.zhanghai.android.files.compat.writeParcelableListCompat
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.util.LinkedMapSet
import me.zhanghai.android.files.util.ProcessMemory
import me.zhanghai.android.files.util.readParcelableListCompat

class FileItemSet() : LinkedMapSet<Path, FileItem>(FileItem::path), Parcelable {
    /** Empty when it was too large to be parceled and the process that had it is gone. */
    constructor(parcel: Parcel) : this() {
        val token = parcel.readString()
        if (token == null) {
            addAll(parcel.readParcelableListCompat())
        } else {
            (ProcessMemory.get(token) as? FileItemSet)?.let { addAll(it) }
        }
    }

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        if (size <= ProcessMemory.MAX_PARCELED_FILES) {
            parcel.writeString(null)
            parcel.writeParcelableListCompat(toList(), flags)
        } else {
            parcel.writeString(ProcessMemory.put(this))
        }
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<FileItemSet> {
        override fun createFromParcel(parcel: Parcel): FileItemSet = FileItemSet(parcel)

        override fun newArray(size: Int): Array<FileItemSet?> = arrayOfNulls(size)
    }
}

fun fileItemSetOf(vararg files: FileItem) = FileItemSet().apply { addAll(files) }
