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
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.R
import android.util.Log
import java.util.concurrent.Executors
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
    private val cleanup = Executors.newSingleThreadExecutor()
    private const val SAFE_SUFFIX = ".frames.txt"

    // Installed before Settings is initialized. Never initialize LiveData from the crashing thread.
    private fun enabled(context: Context) = defaultSharedPreferences.getBoolean(
        context.getString(R.string.pref_key_offer_crash_reports),
        context.resources.getBoolean(R.bool.pref_default_value_offer_crash_reports)
    )

    fun observeSetting(context: Context) {
        var previous = enabled(context)
        Settings.OFFER_CRASH_REPORTS.observeForever { allowed ->
            if (!allowed || !previous) markHandled(context)
            previous = allowed
        }
        cleanup.execute { discard(context, prefs(context).getLong(KEY_HANDLED, 0)) }
    }

    /** Writes a report for an uncaught exception, then lets the previous handler end the app as before. */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                if (enabled(context)) write(context, "Crash", throwable.stackTraceWithoutMessages())
            } catch (t: Throwable) {
                Log.w("CrashReports", "Cannot save report: " + t.javaClass.name)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /** Once per process, on the first screen: asks to send unsent reports, if the user wants to be asked. */
    fun offer(fragment: Fragment) {
        if (offered) return
        offered = true
        val context = fragment.requireContext().applicationContext
        if (!enabled(context)) return
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        collectExits(context)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                pendingReport(context)
            } ?: return@launch
            // Left meanwhile: a dialog cannot come up any more, so it is offered the next time.
            if (!enabled(context)) return@launch
            if (fragment.childFragmentManager.isStateSaved) offered = false
            else CrashReportDialogFragment.show(report, fragment)
        }
    }

    /** Unsent reports, newest first; null when there is none. */
    internal fun pendingReport(context: Context): String? {
        if (!enabled(context)) return null
        val handled = prefs(context).getLong(KEY_HANDLED, 0)
        val files = reportFiles(context).filter { it.name.endsWith(SAFE_SUFFIX) && timeOf(it.name) > handled }
            .sortedByDescending { timeOf(it.name) }
        if (files.isEmpty()) return null
        return try {
            files.joinToString("\n\n----\n\n") { it.readText() }.take(MAX_TEXT)
        } catch (e: java.io.IOException) {
            // The setting can change while the first screen is reading.
            Log.w("CrashReports", e.stackTraceWithoutMessages())
            null
        }
    }

    fun markHandled(context: Context) {
        val now = System.currentTimeMillis()
        prefs(context).edit().putLong(KEY_HANDLED, now).putLong(KEY_EXIT_SEEN, now).apply()
        cleanup.execute { discard(context, now) }
    }

    // Older reports could contain file names. Never display them, even if deletion fails.
    private fun discard(context: Context, through: Long) {
        for (file in reportFiles(context)) {
            if ((!file.name.endsWith(SAFE_SUFFIX) || timeOf(file.name) <= through) && !file.delete() && file.exists()) {
                Log.w("CrashReports", "Cannot remove report")
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectExits(context: Context) {
        if (!enabled(context)) return
        val prefs = prefs(context)
        val exits = context.getSystemService(ActivityManager::class.java)
            // All of them: Ordo's own five would be pushed out by the helpers below.
            .getHistoricalProcessExitReasons(context.packageName, 0, 0)
            .filter { isOrdoItself(it.processName, context.packageName) }
        if (exits.isEmpty()) return
        val new = newExits(
            exits.map { ExitInfo(it.timestamp, it.reason, it.description) }, prefs.getLong(KEY_EXIT_SEEN, 0),
            reportFiles(context).map { timeOf(it.name) }
        )
        prefs.edit().putLong(KEY_EXIT_SEEN, maxOf(prefs.getLong(KEY_EXIT_SEEN, 0), exits.maxOf { it.timestamp })).apply()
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
        return safeFrames(String(bytes, 0, count))
    }

    private val frame = Regex("""at [\w.$<>-]+\((?:[\w$-]+\.(?:java|kt):\d+|Native Method|Unknown Source)\)""")
    internal fun safeFrames(trace: String): String =
        trace.lineSequence().map { it.trim() }.filter { frame.matches(it) }.joinToString("\n")

    private fun write(context: Context, type: String, details: String) {
        if (!enabled(context)) return
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        val now = System.currentTimeMillis()
        File(directory, "$now$SAFE_SUFFIX").writeText(
            format(
                now, type, details, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", "${Build.MANUFACTURER} ${Build.MODEL}"
            )
        )
        stale(reportFiles(context).map { it.name }).forEach {
            val file = File(directory, it)
            if (!file.delete() && file.exists()) Log.w("CrashReports", "Cannot remove stale report")
        }
        if (!enabled(context)) discard(context, now)
    }

    private fun reportFiles(context: Context): List<File> =
        File(context.filesDir, DIRECTORY).listFiles().orEmpty().filter { it.name.endsWith(".txt") }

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

    /** The PDF service ends itself at its limits and a WebView has helpers of its own: Ordo stays open then. */
    internal fun isOrdoItself(processName: String?, packageName: String) = processName == packageName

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
        "${utc(exit.timestamp)} ${exitName(exit)}" + exit.description?.takeIf {
            it == "Input dispatching timed out" || it.matches(Regex("""MemoryLimiter:AnonSwap \d+MB"""))
        }?.let { ": $it" }.orEmpty()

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
