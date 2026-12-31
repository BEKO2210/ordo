/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import androidx.annotation.WorkerThread
import java.util.UUID
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.startActivitySafe
import okio.ByteString.Companion.encodeUtf8

internal object ShortcutTasks {
    const val EXTRA_KEY = "me.zhanghai.android.files.extra.SHORTCUT_WINDOW"
    private val launchMutex = Mutex()

    // A legacy launcher has no caller identity. This reusable token only resumes this folder's
    // window. It never grants access to a folder or travels on to the document task.
    private const val EXTRA_PIN = "me.zhanghai.android.files.extra.FOLDER_PIN"
    private val pins get() = application.getSharedPreferences("folder-pins", Context.MODE_PRIVATE)
    private fun pinKey(path: Path) = path.toUri().toString().encodeUtf8().sha256().hex()

    fun markLegacyPin(intent: Intent, path: Path) {
        val key = pinKey(path)
        val token = pins.getString(key, null) ?: UUID.randomUUID().toString().also {
            pins.edit().putString(key, it).apply()
        }
        intent.putExtra(EXTRA_PIN, token)
    }

    fun isLegacyPin(intent: Intent, path: Path): Boolean {
        val token = intent.getStringExtra(EXTRA_PIN) ?: return false
        return token == pins.getString(pinKey(path), null)
    }

    /** Held while pinned shortcuts are read and changed: a file going into the vault must not get its old name back. */
    val pinnedLock = Any()

    /**
     * Older shortcuts point to the exported activity. Until Android accepts the update (it may throttle
     * background updates) they still open in Ordo. Never change a disabled shortcut.
     */
    @WorkerThread
    fun migrateFilePins(context: Context): Unit = synchronized(pinnedLock) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = context.getSystemService(ShortcutManager::class.java)
            val updates = manager.pinnedShortcuts.mapNotNull { pin ->
                val intent = pin.intent?.takeIf { it.component?.className == OpenFileActivity::class.java.name }
                val path = intent?.extraPath
                if (!pin.isEnabled || path == null) return@mapNotNull null
                ShortcutInfo.Builder(context, pin.id).setShortLabel(pin.shortLabel ?: path.fileName.toString())
                    .setIntent(OpenFileActivity.createShortcutIntent(path, MimeType.guessFromPath(path.toString()))).build()
            }
            if (updates.isNotEmpty()) manager.updateShortcuts(updates)
        } catch (e: IllegalStateException) {
            // The user has not unlocked the device yet.
            e.printStackTrace()
        } catch (e: IllegalArgumentException) {
            e.printStackTrace()
        }
    }

    /** The window of [key] comes back as it was; with [fresh] what was asked for is opened on top of it. */
    suspend fun open(
        context: Context,
        key: String,
        fresh: Boolean = false,
        start: (Intent) -> Unit = { context.startActivitySafe(it) },
        createIntent: () -> Intent
    ) {
        launchMutex.withLock {
            if (!resume(context, key, if (fresh) createIntent().putExtra(EXTRA_KEY, key) else null)) {
                start(documentIntent(createIntent(), key))
            }
        }
    }

    /** A document task for [key]. Extras already on [intent] stay; grant flags stay. */
    private fun documentIntent(intent: Intent, key: String): Intent = intent.apply {
        putExtra(EXTRA_KEY, key)
        if (data == null) setDataAndType(Uri.fromParts("ordo-shortcut", key, null), type)
        flags = flags and (Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS).inv()
        addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }

    suspend fun resume(context: Context, key: String, onTop: Intent? = null): Boolean = withContext(Dispatchers.IO) {
        try {
            val existing = context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                val info = it.taskInfo ?: return@firstOrNull false
                // Before Android 13 one look into the extras reads all of them, and a dialog in a window of its own carries
                // classes only Ordo's own loader knows.
                info.baseIntent.setExtrasClassLoader(ShortcutTasks::class.java.classLoader)
                info.numActivities > 0 && info.baseIntent.getStringExtra(EXTRA_KEY) == key
            } ?: return@withContext false
            // Bringing the task forward keeps editors and selections above its root intact.
            if (onTop == null) existing.moveToFront() else existing.startActivity(context, onTop, null)
            true
        } catch (e: IllegalArgumentException) {
            // Its window closed meanwhile: opened anew.
            e.printStackTrace()
            false
        } catch (e: SecurityException) {
            e.printStackTrace()
            false
        }
    }
}
