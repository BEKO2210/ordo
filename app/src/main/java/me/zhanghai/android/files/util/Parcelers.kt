/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import me.zhanghai.android.files.app.appClassLoader
import me.zhanghai.android.files.compat.writeParcelableListCompat

object BundleParceler : Parceler<Bundle?> {
    override fun create(parcel: Parcel): Bundle? = parcel.readBundle(appClassLoader)

    override fun Bundle?.write(parcel: Parcel, flags: Int) {
        parcel.writeBundle(this)
    }
}

object ParcelableParceler : Parceler<Any?> {
    override fun create(parcel: Parcel): Any? = parcel.readParcelable(appClassLoader)

    override fun Any?.write(parcel: Parcel, flags: Int) {
        parcel.writeParcelable(this as Parcelable?, flags)
    }
}

object ParcelableListParceler : Parceler<List<Any?>> {
    override fun create(parcel: Parcel): List<Any?> =
        parcel.readParcelableListCompat(appClassLoader)

    override fun List<Any?>.write(parcel: Parcel, flags: Int) {
        @Suppress("UNCHECKED_CAST")
        parcel.writeParcelableListCompat(this as List<Parcelable?>, flags)
    }
}

/**
 * A list that may hold thousands of paths: above [ProcessMemory.MAX_PARCELED_FILES] only a token is parceled, and
 * after the end of the process the list comes back empty.
 */
object LargeListParceler : Parceler<List<Any?>> {
    override fun create(parcel: Parcel): List<Any?> {
        val token = parcel.readString() ?: return ParcelableListParceler.create(parcel)
        @Suppress("UNCHECKED_CAST")
        return ProcessMemory.get(token) as? List<Any?> ?: emptyList()
    }

    override fun List<Any?>.write(parcel: Parcel, flags: Int) {
        if (size <= ProcessMemory.MAX_PARCELED_FILES) {
            parcel.writeString(null)
            with(ParcelableListParceler) { write(parcel, flags) }
        } else {
            parcel.writeString(ProcessMemory.put(this))
        }
    }
}

object ValueParceler : Parceler<Any?> {
    override fun create(parcel: Parcel): Any? = parcel.readValue(appClassLoader)

    override fun Any?.write(parcel: Parcel, flags: Int) {
        parcel.writeValue(this)
    }
}
