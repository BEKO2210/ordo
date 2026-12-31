/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.AsyncTask
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.os.storage.StorageVolume
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlin.coroutines.Continuation
import kotlin.coroutines.suspendCoroutine
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.BackgroundActivityStarter
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.compat.checkSelfPermissionCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.isPrimaryCompat
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.compat.stateCompat
import me.zhanghai.android.files.compat.uuidCompat
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.file.asDocumentTreeUriOrNull
import me.zhanghai.android.files.file.documentTreeUri
import me.zhanghai.android.files.file.storageVolume
import me.zhanghai.android.files.provider.common.UserAction
import me.zhanghai.android.files.provider.common.UserActionRequiredException
import me.zhanghai.android.files.provider.document.createDocumentTreeRootPath
import me.zhanghai.android.files.provider.document.documentTreeUri
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.valueCompat

/**
 * SD cards and USB sticks on Android 7 to 10. The storage permission only lets apps read them there (vold starts sdcardfs
 * with write access for the primary volume alone), and some sticks not even that; only the system's own question gives
 * write access, as a document tree. Lists and players keep the direct path, whatever changes files takes
 * [writablePath]. From Android 11 on, all-files access covers every volume.
 */
object VolumeAccess {
    /** Tests look at the thread it runs on. */
    internal var canWrite: (File) -> Boolean = File::canWrite

    /** Whether Ordo can write to a volume itself, by its folder. Stays until the volume goes, as what a question promised. */
    private val writable = ConcurrentHashMap<File, Boolean>()

    /** The mounted volumes are [volumes] now: looks at the new ones in the background, a card can take its time. */
    fun onVolumesChanged(volumes: List<StorageVolume>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return
        val directories = volumes.filter { !it.isPrimaryCompat && it.stateCompat == Environment.MEDIA_MOUNTED }
            .map { it.pathFileCompat }
        writable.keys.retainAll(directories.toSet())
        directories.filterNot(writable::containsKey).forEach { AsyncTask.THREAD_POOL_EXECUTOR.execute { isWritable(it) } }
    }

    /** Not known yet on the main thread counts as no: then nothing promises a trash the volume may not have. */
    private fun isWritable(directory: File): Boolean {
        writable[directory]?.let { return it }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            AsyncTask.THREAD_POOL_EXECUTOR.execute { isWritable(directory) }
            return false
        }
        val isWritable = canWrite(directory)
        // Without the storage permission the answer is no and changes with it.
        if (application.checkSelfPermissionCompat(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED) return isWritable
        return writable.putIfAbsent(directory, isWritable) ?: isWritable
    }

    /** The volume [path] lies on when Ordo can only change it through the system; null for every other path. */
    fun volumeOf(path: Path): StorageVolume? = if (path.isLinuxPath) volumeOf(path.toFile()) else null

    fun volumeOf(path: File): StorageVolume? {
        if (Build.VERSION.SDK_INT !in Build.VERSION_CODES.N until Build.VERSION_CODES.R ||
            Settings.ROOT_STRATEGY.valueCompat == RootStrategy.ALWAYS) return null
        val file = path.normalize()
        val volume = StorageVolumeListLiveData.valueCompat
            .find { !it.isPrimaryCompat && file.startsWith(it.pathFileCompat) } ?: return null
        val directory = volume.pathFileCompat
        return volume.takeIf {
            it.uuidCompat != null && it.stateCompat == Environment.MEDIA_MOUNTED && !isWritable(directory) &&
                OWN_DIRECTORIES.none { own -> file.startsWith(File(directory, "$own/${application.packageName}")) }
        }
    }

    /** [path] in the document tree the user allowed; null without that permission or where none is needed. */
    fun systemPath(path: Path): Path? {
        val volume = volumeOf(path) ?: return null
        if (!exactName(path)) return null
        val treeUri = volume.documentTreeUri.value
        if (contentResolver.persistedUriPermissions.none { it.uri == treeUri && it.isWritePermission }) return null
        val root = treeUri.createDocumentTreeRootPath()
        val relative = path.toFile().normalize().toRelativeString(volume.pathFileCompat)
        return if (relative.isEmpty()) root else root.resolve(relative)
    }

    /**
     * The way back from [systemPath]. Everything Ordo remembers about a file (colours, hidden, playlists, places, edits,
     * thumbnails, MediaStore) is under the direct path, so whoever changes a file through the system looks it up here.
     */
    fun directPath(path: Path): Path {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R || !path.isDocumentPath || !path.isAbsolute) return path
        val volume = path.documentTreeUri.asDocumentTreeUriOrNull()?.storageVolume
            ?.takeIf { !it.isPrimaryCompat && it.uuidCompat != null } ?: return path
        return Paths.get(File(volume.pathFileCompat, path.toString()).path)
    }

    /** [path] in the form Ordo can change: [path] itself nearly always. */
    @Throws(VolumeAccessRequiredException::class)
    fun writablePath(path: Path): Path {
        // A document tree can address only text. Never change a different file under the decoded name.
        if (path.isLinuxPath && !exactName(path)) return path
        val volume = volumeOf(path) ?: return path
        return systemPath(path) ?: throw VolumeAccessRequiredException(path, volume)
    }

    /** [writablePath] that asks the user first where that is needed; for changes outside of a file job. */
    @Throws(VolumeAccessRequiredException::class)
    suspend fun awaitWritablePath(path: Path): Path {
        try {
            return writablePath(path)
        } catch (e: VolumeAccessRequiredException) {
            var userAction: UserAction? = null
            val isGranted = suspendCoroutine<Boolean> { continuation ->
                // A question can be on screen twice, see BackgroundActivityStarter.
                val answered = AtomicBoolean()
                val action = e.getUserAction(object : Continuation<Boolean> {
                    override val context = continuation.context

                    override fun resumeWith(result: Result<Boolean>) {
                        if (answered.compareAndSet(false, true)) continuation.resumeWith(result)
                    }
                }, application)
                userAction = action
                BackgroundActivityStarter.startActivity(
                    action.intent, action.title, action.message, application, isQuestion = true
                )
            }
            userAction?.let { BackgroundActivityStarter.cancel(it.intent) }
            // "Cancel" is about this change, even if another job got the permission meanwhile.
            if (!isGranted) throw e
            return writablePath(path)
        }
    }

    // An app may always write to its own folders, on every volume.
    private val OWN_DIRECTORIES = listOf("Android/data", "Android/media", "Android/obb")
}

/** Android wants to ask the user itself before Ordo changes anything on [volume]. */
class VolumeAccessRequiredException(path: Path, private val volume: StorageVolume) :
    UserActionRequiredException(path.toString()) {
    override fun getUserAction(continuation: Continuation<Boolean>, context: Context): UserAction =
        UserAction(
            VolumeAccessDialogActivity::class.createIntent().putArgs(
                VolumeAccessDialogFragment.Args(volume) { continuation.resumeWith(Result.success(it)) }
            ),
            context.getString(R.string.storage_access_title),
            context.getString(R.string.storage_access_message_format, volume.getDescriptionCompat(context))
        )
}
