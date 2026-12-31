/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.file.MpegTsSniffer
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.player.isAudioOnlyWebm
import me.zhanghai.android.files.player.isPlayableAudio
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.createInstallPackageIntent
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.canOpenAsText
import me.zhanghai.android.files.viewer.text.isTextEditorType
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity

/** Android 8 and later launch the pinned intent as Ordo. Only this private target may hand a shortcut on. */
class OpenFileLaunchActivity : OpenFileActivity()

open class OpenFileActivity : AppActivity(), OpenArchiveDialogFragment.Listener {
    private var isOwnStart = false
    private val pickedOrdo get() = isOwnStart && intent.getBooleanExtra(OpenWith.EXTRA_IN_ORDO, false)
    private val isPinned get() = this is OpenFileLaunchActivity
    private var pendingArchive: Path? = null
    private var openingArchive: Path? = null
    private var isArchiveDialogVisible = false
    private val pickArchiveTarget = registerForActivityResult(FileListActivity.OpenDirectoryContract()) { target ->
        val source = pendingArchive
        pendingArchive = null
        if (source != null && target != null) {
            FileJobService.copy(listOf(source.createArchiveRootPath()), target, this)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intent = intent
        // Only Ordo's own screens may start the installer; a shortcut or another app only gets to see inside the APK.
        // The nonce is one-shot: keep the result across recreation so a rotate does not become a foreign start.
        isOwnStart = savedInstanceState?.getBoolean(STATE_OWN_START)
            ?: FileListOrigin.consume(intent.getStringExtra(FileListOrigin.EXTRA))
        intent.removeExtra(FileListOrigin.EXTRA)
        pendingArchive = savedInstanceState?.getString(STATE_ARCHIVE_SOURCE)?.let { Paths.get(URI(it)) }
        openingArchive = savedInstanceState?.getString(STATE_ARCHIVE_OPEN)?.let { Paths.get(URI(it)) }
        openingArchive?.let {
            openArchivePath(it)
            return
        }
        isArchiveDialogVisible = supportFragmentManager.fragments.any { it is OpenArchiveDialogFragment }
        if (pendingArchive != null || isArchiveDialogVisible) return
        val path = intent.extraPath
        if (path == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            // The type comes from the file, never from the intent: this activity is exported, and a type
            // another app names would choose which app gets the file (and whether the installer opens).
            // Everything below works on the resolved name, so a symlink swapped in afterwards changes nothing, and a
            // name outside shared storage looks the same whether it exists or not.
            val shared = withContext(Dispatchers.IO) {
                canonicalSharedFile(path)?.let { canonical ->
                    val isFile = File(canonical).isFile
                    Triple(isFile, Paths.get(canonical), if (isFile) openFileMimeType(canonical) else null)
                }
            }
            // The same type decides whether to resume the old window and which viewer to open (notably for .ts).
            // A missing file may still have an editor with unsaved changes.
            val handedOver = isPinned && shared?.let { it.third?.isHandedToOtherApps(it.second.name) } == true
            if (!isOwnStart && !handedOver &&
                ShortcutTasks.resume(this@OpenFileActivity, "file:${path.toUri()}")) {
                finish()
                return@launch
            }
            if (shared == null) {
                // Never close silently: a tap that does nothing looks like a broken app.
                showToast(R.string.file_open_unavailable)
            } else {
                val (isFile, canonicalPath, mimeType) = shared
                if (!isFile) {
                    showToast(R.string.file_open_unavailable)
                } else if (mimeType != null) {
                    openFile(canonicalPath, mimeType)
                }
            }
            if (!isFinishing && !isApkDialogVisible && !isArchiveDialogVisible) finish()
        }
    }

    // This activity is exported for home-screen shortcuts, so any app can call it: only files on shared
    // storage (never Ordo's own data, Android/data, Android/obb or the trash; Android/media only for Ordo's own
    // starts), and the viewer only gets to read.
    private fun canonicalSharedFile(path: Path): String? {
        if (path.isArchivePath || !path.isLinuxPath) {
            return null
        }
        // Android/media only for Ordo's own screens (Recent, lists): another app must not make Ordo hand out a
        // messenger's files; openFile then keeps such a file inside Ordo's own viewers.
        return sharedFileCanonical(path.toString()) {
            Trash.rootOf(it) != null || isOwnStart && Trash.isSharedMedia(it) ||
                // Only a stamped return from the chooser can reopen FileJobService's read-only archive copy.
                pickedOrdo && AppPrivateStorage.isInsideOpenCache(it, AppPrivateStorage.openCache(this))
        }
    }

    private suspend fun openFile(path: Path, mimeType: MimeType) {
        if (pickedOrdo && OpenWith.kindOf(mimeType, path.name) == null && !mimeType.canOpenAsText(path.name)) {
            showToast(R.string.file_open_unavailable)
            return
        }
        if (Trash.isSharedMedia(path.toString()) &&
            !(mimeType.isImage || mimeType.isVideo || mimeType.isPlayableAudio)) {
            // Only pictures, videos and audio from Android/media, and only in Ordo's viewers: no grant leaves the app.
            showToast(R.string.file_open_unavailable)
            return
        }
        if ((isOwnStart || isPinned) && path.name.endsWith(OrdoLink.EXTENSION, ignoreCase = true)) {
            startActivitySafe(FileListActivity.createOpenLinkIntent(path))
            return
        }
        if (mimeType.isApk) {
            openApk(path)
            return
        }
        if (path.isArchiveFile(mimeType)) {
            val file = withContext(Dispatchers.IO) {
                try { path.loadFileItem() } catch (e: IOException) { null }
            }
            if (file == null) {
                showToast(R.string.file_open_unavailable)
            } else {
                // Home was pressed while the file was read: no dialog can be shown before the user is back.
                withStarted {
                    isArchiveDialogVisible = true
                    OpenArchiveDialogFragment.show(file, this)
                }
            }
            return
        }
        // Only for a start from Ordo itself (#497) or from its shortcut of this file.
        val isTrusted = isOwnStart || isPinned
        val other = isTrusted && !pickedOrdo && OpenWith.handsOver(this, path, mimeType)
        val asText = if (isTrusted) mimeType.canOpenAsText(path.name) else mimeType.isTextEditorType(null)
        val intent = if (asText && !other) {
            Uri.fromFile(File(path.toString())).createViewIntent(mimeType)
                .setClass(this, TextEditorActivity::class.java)
        } else {
            // Only Ordo's own screens hand on the right to write.
            val view = if (isOwnStart) path.createOpenIntent(mimeType) else path.fileProviderUri.createViewIntent(mimeType)
            view.apply {
                // Handed to other apps: the intent stays open and Android picks the app.
                if (other) return@apply
                if (mimeType.isImage) {
                    setClass(this@OpenFileActivity, ImageViewerActivity::class.java)
                    ImageViewerActivity.putExtras(this, listOf(path), 0)
                } else if (mimeType == MimeType.PDF) {
                    setClass(this@OpenFileActivity, PdfViewerActivity::class.java)
                    // The path was checked above, so the PDF viewer may open this provider URI.
                    FileListOrigin.stamp(this)
                } else if (mimeType.isPlayableAudio || mimeType.isVideo && path.isAudioOnlyWebm()) {
                    setClass(this@OpenFileActivity, AudioPlayerActivity::class.java)
                } else if (mimeType.isVideo) {
                    setClass(this@OpenFileActivity, VideoPlayerActivity::class.java)
                }
                if (component != null) extraPath = path
            }
        }
        if (intent.component == null && !isTrusted) {
            // Another app could register as the viewer of this type and so get a read grant to any file it names.
            showToast(R.string.file_open_unavailable)
            return
        }
        if (isOwnStart) {
            OwnWindow.launch(this, path, intent, path.name) { target ->
                target.putPlayerQueue(listOf(path), 0)
                startActivitySafe(target)
            }
        } else {
            startFileActivity(intent, path)
        }
    }

    private suspend fun startFileActivity(target: Intent, playerFile: Path? = null) {
        if (isOwnStart) {
            startActivitySafe(target)
        } else if (target.component == null) {
            // Another app gets a window of its own, as from the launcher; this task is not in Recents.
            startActivitySafe(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            val path = intent.extraPath ?: return
            ShortcutTasks.open(this, "file:${path.toUri()}") {
                if (playerFile != null) target.putPlayerQueue(listOf(playerFile), 0)
                target
            }
        }
    }

    private var isApkDialogVisible = false

    override fun openArchive(file: FileItem) {
        isArchiveDialogVisible = false
        openArchivePath(file.listablePath)
    }

    private fun openArchivePath(path: Path) {
        openingArchive = path
        lifecycleScope.launch {
            startFileActivity(FileListActivity.createViewIntent(path))
            finish()
        }
    }

    override fun extractArchive(file: FileItem) {
        isArchiveDialogVisible = false
        pendingArchive = file.path
        pickArchiveTarget.launch(file.path.parent)
    }

    override fun archiveDialogDismissed() {
        isArchiveDialogVisible = false
        if (pendingArchive == null && !isChangingConfigurations) finish()
    }

    private suspend fun openApk(path: Path) {
        if (!isOwnStart) {
            viewApk(path)
            return
        }
        when (Settings.OPEN_APK_DEFAULT_ACTION.valueCompat) {
            OpenApkDefaultAction.INSTALL -> installApk(path)
            OpenApkDefaultAction.VIEW -> viewApk(path)
            OpenApkDefaultAction.ASK -> {
                isApkDialogVisible = true
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.file_open_apk_message)
                    .setPositiveButton(R.string.install) { _, _ -> installApk(path) }
                    .setNegativeButton(R.string.view) { _, _ -> lifecycleScope.launch { viewApk(path) } }
                    .setNeutralButton(android.R.string.cancel, null)
                    .setOnDismissListener { finish() }
                    .show()
            }
        }
    }

    private fun installApk(path: Path) {
        startActivitySafe(path.fileProviderUri.createInstallPackageIntent())
    }

    private suspend fun viewApk(path: Path) {
        startFileActivity(FileListActivity.createViewIntent(path.createArchiveRootPath()))
    }

    private fun openFileMimeType(path: String): MimeType {
        val guessed = MimeType.guessFromPath(path)
        // Same rule as the file list: a ".ts" file that holds an MPEG transport stream is video.
        return if (guessed.value == "application/typescript" && MpegTsSniffer.isMpegTs(path)) {
            MpegTsSniffer.MIME_TYPE.asMimeType()
        } else {
            guessed
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OWN_START, isOwnStart)
        outState.putString(STATE_ARCHIVE_SOURCE, pendingArchive?.toUri()?.toString())
        outState.putString(STATE_ARCHIVE_OPEN, openingArchive?.toUri()?.toString())
    }

    companion object {
        private const val ACTION_OPEN_FILE = "me.zhanghai.android.files.intent.action.OPEN_FILE"
        private const val STATE_OWN_START = "ordo_open_file_own_start"
        private const val STATE_ARCHIVE_SOURCE = "ordo_open_archive_source"
        private const val STATE_ARCHIVE_OPEN = "ordo_open_archive_open"

        fun createIntent(path: Path, mimeType: MimeType): Intent =
            Intent(application, OpenFileActivity::class.java)
                .setAction(ACTION_OPEN_FILE)
                .setType(mimeType.value)
                .apply { extraPath = path }

        fun createShortcutIntent(path: Path, mimeType: MimeType): Intent = createIntent(path, mimeType).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setClass(application, OpenFileLaunchActivity::class.java)
        }

        /** For Ordo's own screens: stamped, so that an APK may be installed from it, see [FileListOrigin]. */
        fun createOwnIntent(path: Path, mimeType: MimeType): Intent =
            FileListOrigin.stamp(createIntent(path, mimeType))
    }
}

/** Register only when actually starting the player. A resumed window keeps its existing queue. */
internal fun Intent.putPlayerQueue(paths: List<Path>, position: Int, playlist: Boolean = false) {
    val player = component ?: return
    if (player.packageName != application.packageName) return
    when (player.className) {
        AudioPlayerActivity::class.java.name -> AudioPlayerActivity.putExtras(this, paths, position, playlist = playlist)
        VideoPlayerActivity::class.java.name -> VideoPlayerActivity.putExtras(this, paths, position, playlist = playlist)
    }
}

/** The resolved name of [path] when [isSharedStorage] accepts it; null otherwise or when it cannot be resolved. */
internal fun sharedFileCanonical(path: String, isSharedStorage: (String) -> Boolean): String? {
    val canonical = try {
        File(path).canonicalPath
    } catch (e: IOException) {
        return null
    }
    return canonical.takeIf(isSharedStorage)
}
