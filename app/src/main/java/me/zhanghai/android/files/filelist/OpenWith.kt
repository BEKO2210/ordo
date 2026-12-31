/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.file.prefersExternalViewer
import me.zhanghai.android.files.player.isPlayableAudio
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPathUri
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.text.isTextEditorType

/**
 * Ordo opens pictures, music, videos, PDFs and text files in its own viewers. For each of these kinds the user can
 * hand a tap to other apps instead (Settings > Files, #497): Android then opens the app chosen there, or asks.
 */
object OpenWith {
    /** A kind as the setting stores it, with its sign; the names are `settings_open_in_other_apps_entries`. */
    class Kind(val key: String, @DrawableRes val iconRes: Int, @ColorRes val colorRes: Int)

    val KINDS = listOf(
        Kind("IMAGES", R.drawable.image_icon_white_24dp, R.color.home_images),
        Kind("AUDIO", R.drawable.audio_icon_white_24dp, R.color.home_audio),
        Kind("VIDEO", R.drawable.video_icon_white_24dp, R.color.home_videos),
        Kind("PDF", R.drawable.settings_pdf_icon_white_24dp, R.color.home_documents),
        Kind("TEXT", R.drawable.text_file_icon_white_24dp, R.color.home_downloads)
    )

    /** The kind of a type Ordo has a viewer for, as stored in the setting, or null. */
    fun kindOf(mimeType: MimeType, name: String? = null): String? = when {
        mimeType.isImage -> "IMAGES"
        mimeType.isPlayableAudio -> "AUDIO"
        mimeType.isVideo -> "VIDEO"
        mimeType == MimeType.PDF -> "PDF"
        mimeType.isTextEditorType(name) -> "TEXT"
        else -> null
    }

    fun isHandedToOtherApps(mimeType: MimeType, otherApps: Set<String>, name: String? = null): Boolean =
        kindOf(mimeType, name) in otherApps

    /** Set on a start of [OpenFileActivity] that must end in Ordo's own viewer whatever the setting says. */
    const val EXTRA_IN_ORDO = "me.zhanghai.android.files.extra.OPEN_IN_ORDO"

    private const val TAKE_BACK_MILLIS = 120_000L

    // Files a tap has just handed to Android, with the time of it. Android's list of apps holds Ordo's own viewers
    // too, and they refuse Ordo's provider addresses from outside: a pick of one of them comes back through
    // takeBack. Only in this process, and nothing of it leaves with the intent.
    private val handedOver = LinkedHashMap<String, Triple<Path, MimeType, Long>>()

    /**
     * Whether a tap on this file goes to another app. Not for shared media, which no other app may be granted, and
     * not when nothing else can open the type or Ordo is the app Android would start anyway.
     */
    fun handsOver(context: Context, path: Path, mimeType: MimeType): Boolean {
        if (!mimeType.prefersExternalViewer && !mimeType.isHandedToOtherApps(path.name)) return false
        if (excluded(path)) return false
        val uri = path.fileProviderUri
        if (!hasOtherViewer(context, uri.createViewIntent(mimeType))) return false
        remember(path, mimeType, uri)
        return true
    }

    private fun excluded(path: Path) = Trash.isSharedMedia(path.toString()) || VaultProvider.isVault(path)

    /** A chooser may return to Ordo even when a normal tap stays in Ordo. Keep the path out of the intent. */
    internal fun remember(path: Path, mimeType: MimeType, uri: Uri?) {
        if (excluded(path) || uri?.authority != BuildConfig.FILE_PROVIDIER_AUTHORITY) return
        synchronized(handedOver) {
            handedOver[uri.toString()] = Triple(path, mimeType, SystemClock.elapsedRealtime())
            while (handedOver.size > 16) handedOver.remove(handedOver.keys.first())
        }
    }

    internal fun chooser(path: Path, mimeType: MimeType): Intent {
        val view = path.createOpenIntent(mimeType)
        remember(path, mimeType, view.data)
        return view.withChooser()
    }

    internal fun hasOtherViewer(context: Context, intent: Intent): Boolean {
        val target = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        return target != null && target.packageName != context.packageName
    }

    /**
     * For Ordo's exported viewers: true when [activity] was picked in Android's list for a file Ordo itself handed
     * over a moment ago. The file then opens the trusted way and [activity] finishes.
     */
    fun takeBack(activity: Activity): Boolean {
        val key = activity.intent.data?.toString() ?: return false
        // A direct tap after cancelling the chooser already has its own path and possibly a folder queue.
        val (path, mimeType, time) = synchronized(handedOver) {
            if (key !in handedOver) return false
            if (runCatching { activity.intent.extraPathUri != null }.getOrDefault(true)) return false
            handedOver.remove(key)
        } ?: return false
        if (!isFresh(time, SystemClock.elapsedRealtime())) return false
        activity.startActivity(OpenFileActivity.createOwnIntent(path, mimeType).putExtra(EXTRA_IN_ORDO, true))
        activity.finish()
        return true
    }

    internal fun isFresh(handedOverAt: Long, now: Long): Boolean = now - handedOverAt in 0..TAKE_BACK_MILLIS
}

internal fun MimeType.isHandedToOtherApps(name: String): Boolean =
    OpenWith.isHandedToOtherApps(this, Settings.OPEN_IN_OTHER_APPS.valueCompat, name)
