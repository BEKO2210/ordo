/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.app.ActivityManager
import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.Formatter
import me.zhanghai.android.files.R
import java.io.IOException
import java.util.Locale

/** Not enough memory is free right now to load the model; nothing was loaded. */
class NotEnoughMemory(val needBytes: Long, val freeBytes: Long) : IOException("needs $needBytes bytes, $freeBytes free")

/**
 * What an AI feature needs and what this device has, in the numbers people know from the box. Every feature that loads a
 * model says it with these, before the download.
 */
object DeviceMemory {
    /**
     * For the small models (picture tools, voices in videos): a "2 GB" phone. The picture tools took 0.7 to 0.8 GB for the
     * whole app (Tab S9 Ultra, docs/BILDER-BEARBEITUNG.md).
     */
    const val SMALL_AI_RAM = 1_500_000_000L

    fun info(context: Context) = ActivityManager.MemoryInfo().also {
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
    }

    /** Whether [workBytes] can be taken now and Android still stays above the mark where it starts to close apps. */
    fun fits(info: ActivityManager.MemoryInfo, workBytes: Long): Boolean =
        !info.lowMemory && info.availMem - info.threshold >= workBytes

    private val BOX_SIZES = intArrayOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 24, 32)

    /** The size on the box: Android reports less, since the system keeps a part for itself (an "8 GB" phone about 7.5). */
    internal fun boxGigabytes(totalMem: Long): Int =
        BOX_SIZES.firstOrNull { it.toLong() shl 30 >= totalMem } ?: ((totalMem + (1L shl 30) - 1) shr 30).toInt()

    /** "8 GB", in the user's language. */
    fun boxSize(totalMem: Long): String = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
        .format(Measure(boxGigabytes(totalMem), MeasureUnit.GIGABYTE))

    /** "Memory: 8 GB (needs 6 GB)". */
    fun memoryLine(context: Context, ramBytes: Long, minRam: Long): String =
        context.getString(R.string.ai_check_ram, boxSize(ramBytes), boxSize(minRam))

    /** "Free space: 20 GB (needs 5.7 GB)". */
    fun spaceLine(context: Context, freeBytes: Long, needBytes: Long): String = context.getString(R.string.ai_check_space,
        Formatter.formatShortFileSize(context, freeBytes), Formatter.formatShortFileSize(context, needBytes))

    /** "Your device has 4 GB of memory, this needs at least 6 GB." */
    fun tooLittle(context: Context, ramBytes: Long, minRam: Long): String =
        context.getString(R.string.ai_needs_more_memory, boxSize(ramBytes), boxSize(minRam))
}
