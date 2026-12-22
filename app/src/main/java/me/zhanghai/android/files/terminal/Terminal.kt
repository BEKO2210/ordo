/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.terminal

import android.app.PendingIntent
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import java.util.concurrent.atomic.AtomicInteger
import me.zhanghai.android.files.util.startActivitySafe

enum class TerminalApp {
    ASK,
    TERMUX,
    TERM_HERE
}

enum class TermuxProblem {
    EXTERNAL_APPS_DISABLED,
    NO_STORAGE_ACCESS,
    NOT_INSTALLED,
    OTHER
}

internal sealed class TerminalOpenDecision {
    data class Open(val app: TerminalApp) : TerminalOpenDecision()
    data class Choose(val apps: List<TerminalApp>) : TerminalOpenDecision()
    data object TermuxNotInstalled : TerminalOpenDecision()
    data object FallbackToTermHere : TerminalOpenDecision()
}

object Terminal {
    const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val TERMUX_RESULT_EXTRA = "result"
    const val TERMUX_RESULT_ERROR_EXTRA = "err"
    const val TERMUX_RESULT_ERROR_MESSAGE_EXTRA = "errmsg"

    fun installedApps(context: Context): List<TerminalApp> {
        val packageManager = context.packageManager
        return buildList {
            if (isPackageInstalled(TERMUX_PACKAGE, packageManager)) {
                add(TerminalApp.TERMUX)
            }
            if (findTermHereComponent(packageManager) != null) {
                add(TerminalApp.TERM_HERE)
            }
        }
    }

    fun openTermHere(path: String, context: Context) {
        val componentName =
            findTermHereComponent(context.packageManager)
                ?: ComponentName("jackpal.androidterm", "jackpal.androidterm.TermHere")
        val stream = termHereUri(path)
        val intent = Intent()
            .setComponent(componentName)
            .setAction(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_STREAM, stream)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri("", stream) }
        context.startActivitySafe(intent)
    }

    fun openTermux(path: String, context: Context): Boolean {
        return try {
            context.startService(
                termuxIntent(path, context, nextTermuxRequestCode.getAndIncrement())
            ) != null
        } catch (e: SecurityException) {
            e.printStackTrace()
            false
        } catch (e: RuntimeException) {
            e.printStackTrace()
            false
        }
    }

    fun termuxResultAction(context: Context): String =
        "${context.packageName}.action.TERMUX_RUN_COMMAND_RESULT"

    fun termuxActivityIntent(): Intent =
        Intent().setClassName(TERMUX_PACKAGE, "com.termux.app.TermuxActivity")

    private fun findTermHereComponent(packageManager: PackageManager): ComponentName? =
        packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("*/*"), 0)
            .firstOrNull { it.activityInfo.name.endsWith(".TermHere") }?.activityInfo
            ?.let { ComponentName(it.packageName, it.name) }

    private fun isPackageInstalled(packageName: String, packageManager: PackageManager): Boolean =
        try {
            packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
}

fun termuxProblem(errmsg: String?): TermuxProblem {
    val message = errmsg.orEmpty()
    return when {
        message.contains("allow-external-apps", ignoreCase = true) ->
            TermuxProblem.EXTERNAL_APPS_DISABLED
        message.contains("working directory", ignoreCase = true) ||
            message.contains("not readable", ignoreCase = true) ||
            message.contains("Permission Denied", ignoreCase = true) -> TermuxProblem.NO_STORAGE_ACCESS
        else -> TermuxProblem.OTHER
    }
}

internal fun terminalOpenDecision(
    defaultApp: TerminalApp,
    installedApps: List<TerminalApp>
): TerminalOpenDecision = when {
    defaultApp == TerminalApp.TERMUX && TerminalApp.TERMUX !in installedApps ->
        TerminalOpenDecision.TermuxNotInstalled
    defaultApp != TerminalApp.ASK && defaultApp in installedApps ->
        TerminalOpenDecision.Open(defaultApp)
    installedApps.isNotEmpty() -> TerminalOpenDecision.Choose(installedApps)
    else -> TerminalOpenDecision.FallbackToTermHere
}

internal fun termuxIntent(path: String, context: Context, requestCode: Int): Intent = Intent()
    .setClassName("com.termux", "com.termux.app.RunCommandService")
    .setAction("com.termux.RUN_COMMAND")
    .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/login")
    .putExtra("com.termux.RUN_COMMAND_WORKDIR", path)
    .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
    .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
    .putExtra(
        "com.termux.RUN_COMMAND_PENDING_INTENT",
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(Terminal.termuxResultAction(context)).setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    )

private const val TERMUX_PACKAGE = "com.termux"
private val nextTermuxRequestCode = AtomicInteger()

/**
 * The folder as a path-only Uri, as TermHere reads it (getPath()). Encoded, so a "#" or "?" in a name
 * does not start a fragment or query; no file:// scheme, which Android refuses to send (FileUriExposedException).
 */
internal fun termHereUri(path: String): Uri = Uri.Builder().path(path).build()
