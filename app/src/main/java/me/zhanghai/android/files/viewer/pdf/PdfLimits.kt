/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import me.zhanghai.android.files.BuildConfig

private const val MIB = 1024L * 1024
internal const val PDF_MAX_RSS_KIB = 280L * 1024
internal const val PDF_MAX_AS_BYTES = 344 * MIB

internal data class PdfMemory(val vmKiB: Long, val rssKiB: Long, val anonAndShmemKiB: Long? = null) {
    init {
        require(vmKiB in 1..(Long.MAX_VALUE - PDF_MAX_AS_BYTES) / 1024)
        require(rssKiB > 0)
    }
}

private fun String.kib(field: String) =
    substringAfter("\n$field:", "").trimStart().takeWhile(Char::isDigit).toLongOrNull()

internal fun parsePdfMemory(status: String): PdfMemory {
    val anon = status.kib("RssAnon")
    val shared = status.kib("RssShmem")
    return PdfMemory(
        requireNotNull(status.kib("VmSize")), requireNotNull(status.kib("VmRSS")),
        if (anon != null && shared != null) anon + shared else null
    )
}

internal fun pdfMemory(phase: String): PdfMemory {
    val status = File("/proc/self/status").readText()
    val memory = parsePdfMemory(status)
    if (BuildConfig.DEBUG) {
        Log.i("PdfGuard", "$phase pid=${Process.myPid()} t=${SystemClock.elapsedRealtime()} " +
            "VmSize=${memory.vmKiB} VmPeak=${status.kib("VmPeak")} " +
            "VmRSS=${memory.rssKiB} VmHWM=${status.kib("VmHWM")} anonShmem=${memory.anonAndShmemKiB}")
    }
    return memory
}

// One immutable baseline per process, including across page turns, recovery and preview requests.
internal class PdfLimits(private val start: PdfMemory, pixelBytes: Int) {
    init { require(pixelBytes in 0..PDF_MAX_PIXELS * 4) }

    // SM-X910: +121.3 MiB RSS, +189.6 MiB AS. Subtract two ~21 MiB buffers and round
    // up to 32 MiB blocks. Budget a third buffer for temporary work. See ARCHITECTURE.md.
    // The ceilings hold the formula for the largest page (64 MB of pixels): 240 MiB of AS left it 17 MiB and failed at random.
    private val buffers = 3L * pixelBytes
    val rssGrowthKiB = minOf(PDF_MAX_RSS_KIB, (96 * MIB + buffers) / 1024)
    // Not by page size: Android puts the libraries of its PDF reader at random distances. With 160 MiB for opening, one
    // file in about a dozen was refused.
    val addressLimit = start.vmKiB * 1024 + PDF_MAX_AS_BYTES

    fun exceeded(now: PdfMemory): Boolean {
        val total = now.rssKiB - start.rssKiB
        val resident = if (now.anonAndShmemKiB != null && start.anonAndShmemKiB != null)
            now.anonAndShmemKiB - start.anonAndShmemKiB else total
        return resident > rssGrowthKiB || total > PDF_MAX_RSS_KIB || now.vmKiB * 1024 > addressLimit
    }
}
