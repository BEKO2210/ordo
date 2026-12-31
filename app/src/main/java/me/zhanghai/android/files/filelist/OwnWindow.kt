/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.WorkerThread
import androidx.core.graphics.drawable.toBitmap
import java8.nio.file.Path
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.extraPathUriStrings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.video.vault.VaultVideos
import okio.ByteString.Companion.encodeUtf8

/** Only for taps inside Ordo. Neither the window key nor the card title is proof of a trusted launch. */
internal object OwnWindow {
    private const val PREFIX = "viewer:"
    private const val EXTRA_NAME = "me.zhanghai.android.files.extra.VIEWER_NAME"

    private val viewers = mapOf(
        ImageViewerActivity::class.java.name to BuiltInApp.IMAGES,
        AudioPlayerActivity::class.java.name to BuiltInApp.MUSIC,
        VideoPlayerActivity::class.java.name to BuiltInApp.VIDEO,
        PdfViewerActivity::class.java.name to BuiltInApp.PDF,
        TextEditorInternalActivity::class.java.name to BuiltInApp.TEXT,
        TextEditorActivity::class.java.name to BuiltInApp.TEXT
    )

    private fun isVault(uri: String, packageName: String): Boolean {
        fun vaultAuthority(authority: String?) =
            authority.equals("$packageName.vault", ignoreCase = true) ||
                authority.equals("${BuildConfig.APPLICATION_ID}.vault", ignoreCase = true)
        if (VaultVideos.isVault(uri)) return true
        if (!uri.startsWith("content:", ignoreCase = true)) return false
        val parsed = Uri.parse(uri)
        val authority = parsed.authority?.substringAfterLast('@')
        if (vaultAuthority(authority)) return true
        if (authority != BuildConfig.FILE_PROVIDIER_AUTHORITY) return false
        // FileProvider puts the encoded original URI in a single path segment.
        val embedded = parsed.path?.removePrefix("/")?.let(Uri::decode) ?: return false
        return VaultVideos.isVault(embedded) || vaultAuthority(Uri.parse(embedded).authority?.substringAfterLast('@'))
    }

    private fun hasVaultUri(intent: Intent, packageName: String): Boolean =
        intent.extraPathUriStrings.any { isVault(it, packageName) }

    private fun key(uri: String) = PREFIX + uri.encodeUtf8().sha256().hex()

    /** Keep the original explicit intent, including grants, image neighbours and launch tokens. */
    suspend fun launch(
        context: Context,
        path: Path,
        intent: Intent,
        name: String?,
        start: (Intent) -> Unit
    ) {
        val component = intent.component
        if (!Settings.OPEN_FILES_IN_OWN_WINDOW.valueCompat || component == null ||
            component.packageName != context.packageName || component.className !in viewers ||
            intent.action != Intent.ACTION_VIEW || hasVaultUri(intent, context.packageName)) {
            start(intent)
            return
        }
        // The gallery may use a MediaStore URI for the same path the file list opens via FileProvider.
        val uri = path.toUri().toString()
        if (isVault(uri, context.packageName)) {
            start(intent)
            return
        }
        ShortcutTasks.open(context, key(uri), start = start) {
            // The private trampoline would finish the root of the new task. Do its handoff here,
            // only after deciding that the editor needs a new window.
            if (component.className == TextEditorInternalActivity::class.java.name) {
                intent.setClass(context, TextEditorActivity::class.java)
                TextEditorActivity.markInternal(intent)
            }
            intent.putExtra(EXTRA_NAME, name)
        }
    }

    fun isDocument(intent: Intent): Boolean =
        intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0 &&
            intent.getStringExtra(ShortcutTasks.EXTRA_KEY)?.startsWith(PREFIX) == true

    /**
     * Remove even cards whose process died before the file was moved to the vault.
     * TextEditorActivity handles its own cards since Save As may have changed the document.
     */
    @WorkerThread
    fun forget(context: Context, uris: Set<String>) {
        val keys = uris.mapTo(hashSetOf(), ::key)
        for (task in context.getSystemService(ActivityManager::class.java).appTasks) {
            try {
                val intent = task.taskInfo?.baseIntent ?: continue
                val component = intent.component ?: continue
                if (component.packageName != context.packageName) continue
                val viewer = viewers[component.className] ?: continue
                if (viewer == BuiltInApp.TEXT) continue
                intent.setExtrasClassLoader(OwnWindow::class.java.classLoader)
                if (isDocument(intent) && intent.getStringExtra(ShortcutTasks.EXTRA_KEY) in keys) {
                    task.finishAndRemoveTask()
                }
            } catch (_: IllegalArgumentException) {
                // Already closed.
            }
        }
    }

    fun present(activity: Activity) {
        description(activity, activity.intent)?.let { activity.setTaskDescription(it) }
    }

    @Suppress("DEPRECATION")
    internal fun description(context: Context, intent: Intent): ActivityManager.TaskDescription? {
        if (!isDocument(intent) || hasVaultUri(intent, context.packageName)) return null
        val component = intent.component ?: return null
        if (component.packageName != context.packageName) return null
        val app = viewers[component.className] ?: return null
        val title = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() } ?: context.getString(app.labelRes)
        val icon = app.aliasPrefix?.let {
            LauncherIcons.icon(context, it, LauncherIcons.chosenColor(context, it))
        }
        return ActivityManager.TaskDescription(title, icon?.toBitmap(96, 96))
    }
}
