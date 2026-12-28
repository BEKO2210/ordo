/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Crash reports without any library or network: a crash, and on Android 11+ an ANR or native crash Android recorded,
 * becomes a short text in the app's private storage. On the next start Ordo asks once whether to send it by email;
 * nothing leaves the device unless the user taps Send.
 */
object CrashReports {
    const val EMAIL = "belkis.aslani@gmail.com"

    private const val DIRECTORY = "crash"
    private const val KEEP = 5
    const val MAX_TEXT = 64 * 1024
    // The handler writes its report just before the process dies; Android then records the same crash.
    private const val SAME_CRASH_MS = 10_000L

    private const val PREFS = "crash_reports"
    private const val KEY_EXIT_SEEN = "exit_seen"
    private const val KEY_HANDLED = "handled"

    private var offered = false

    /** Writes a report for an uncaught exception, then lets the previous handler end the app as before. */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                write(context, "Crash in thread \"${thread.name}\"", throwable.stackTraceToString())
            } catch (t: Throwable) {
                // The report is a courtesy; the crash itself must go on unchanged.
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Once per process, on the first screen: asks to send unsent reports, if the user wants to be asked. */
    fun offer(fragment: Fragment) {
        if (offered) return
        offered = true
        val context = fragment.requireContext().applicationContext
        val enabled = Settings.OFFER_CRASH_REPORTS.valueCompat
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        collectExits(context)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                // Switched off: what is there now is not offered later either, once switched back on.
                if (enabled) pendingReport(context) else null.also { markHandled(context) }
            } ?: return@launch
            // Left meanwhile: a dialog cannot come up any more, so it is offered the next time.
            if (fragment.childFragmentManager.isStateSaved) offered = false
            else CrashReportDialogFragment.show(report, fragment)
        }
    }

    /** Unsent reports, newest first; null when there is none. */
    private fun pendingReport(context: Context): String? {
        val handled = prefs(context).getLong(KEY_HANDLED, 0)
        val files = reportFiles(context).filter { timeOf(it.name) > handled }.sortedByDescending { timeOf(it.name) }
        if (files.isEmpty()) return null
        return files.joinToString("\n\n----\n\n") { it.readText() }.take(MAX_TEXT)
    }

    fun markHandled(context: Context) =
        prefs(context).edit().putLong(KEY_HANDLED, System.currentTimeMillis()).apply()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectExits(context: Context) {
        val prefs = prefs(context)
        val exits = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 5)
        if (exits.isEmpty()) return
        val new = newExits(
            exits.map { ExitInfo(it.timestamp, it.reason, it.description) }, prefs.getLong(KEY_EXIT_SEEN, 0),
            reportFiles(context).map { timeOf(it.name) }
        )
        prefs.edit().putLong(KEY_EXIT_SEEN, exits.maxOf { it.timestamp }).apply()
        if (new.isEmpty()) return
        val details = new.joinToString("\n\n") { exit ->
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                exits.first { it.timestamp == exit.timestamp }.traceInputStream?.use { readStart(it) }
            } else null
            listOfNotNull(exitLine(exit), trace).joinToString("\n")
        }
        write(context, "Closed by Android", details)
    }

    private fun readStart(input: InputStream): String {
        val bytes = ByteArray(MAX_TEXT)
        var count = 0
        while (count < bytes.size) {
            val read = input.read(bytes, count, bytes.size - count)
            if (read < 0) break
            count += read
        }
        return String(bytes, 0, count)
    }

    private fun write(context: Context, type: String, details: String) {
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        val now = System.currentTimeMillis()
        File(directory, "$now.txt").writeText(
            format(
                now, type, details, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", "${Build.MANUFACTURER} ${Build.MODEL}"
            )
        )
        stale(directory.list().orEmpty().toList()).forEach { File(directory, it).delete() }
    }

    private fun reportFiles(context: Context): List<File> =
        File(context.filesDir, DIRECTORY).listFiles().orEmpty().toList()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun timeOf(name: String) = name.substringBefore('.').toLongOrNull() ?: 0

    private fun utc(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(time))

    internal fun format(
        time: Long, type: String, details: String, app: String, android: String, device: String
    ): String =
        "Ordo $app\nAndroid $android\nDevice: $device\nTime: ${utc(time)}\n$type\n\n${details.take(MAX_TEXT)}"

    /** Report file names that go, keeping the newest [KEEP]. */
    internal fun stale(names: List<String>): List<String> = names.sortedByDescending { timeOf(it) }.drop(KEEP)

    internal data class ExitInfo(val timestamp: Long, val reason: Int, val description: String?)

    /**
     * Exits since [lastSeen] worth a report, oldest first. A Java crash the handler already wrote (one of
     * [reportTimes] just before it) is left out, and a low-memory kill alone is Android making room, not a fault:
     * it only goes along as a note.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    internal fun newExits(exits: List<ExitInfo>, lastSeen: Long, reportTimes: List<Long>): List<ExitInfo> {
        val new = exits.filter { exit ->
            exit.timestamp > lastSeen && exitName(exit) != null &&
                !(exit.reason == ApplicationExitInfo.REASON_CRASH &&
                    reportTimes.any { exit.timestamp - it in 0..SAME_CRASH_MS })
        }.sortedBy { it.timestamp }
        return if (new.any { it.reason != ApplicationExitInfo.REASON_LOW_MEMORY }) new else emptyList()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    internal fun exitLine(exit: ExitInfo): String =
        "${utc(exit.timestamp)} ${exitName(exit)}" + exit.description?.let { ": $it" }.orEmpty()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exitName(exit: ExitInfo): String? = when (exit.reason) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "Crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory"
        // Android 17's app memory limit (llama.cpp, ONNX): its own reason from API 37.2, before that REASON_OTHER
        // with "MemoryLimiter:AnonSwap" in the description.
        ApplicationExitInfo.REASON_MEMORY_LIMITER -> "Memory limit"
        ApplicationExitInfo.REASON_OTHER ->
            if (exit.description?.contains("MemoryLimiter") == true) "Memory limit" else null
        else -> null
    }
}
