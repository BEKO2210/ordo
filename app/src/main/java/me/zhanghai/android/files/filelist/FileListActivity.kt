/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.result.contract.ActivityResultContract
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.Instant
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filejob.WriteVersion
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs

class FileListActivity : AppActivity() {
    private lateinit var fragment: FileListFragment
    private var routingShortcut = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null || savedInstanceState.getBoolean(STATE_ROUTING_SHORTCUT)) {
            val (admitted, isOwnStart) = FileListOrigin.admit(intent)
            val path = admitted.extraPath
            if (!isOwnStart && path != null && admitted.action == Intent.ACTION_VIEW &&
                admitted.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT == 0 &&
                admitted.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 && !admitted.hasExtra(ShortcutTasks.EXTRA_KEY)) {
                routingShortcut = true
                // A pinned folder brings its window back. Another app names the folder it wants to be seen: left as the
                // root of its task, the same request would only bring that task forward, with whatever is on top of it.
                val isPinned = ShortcutTasks.isLegacyPin(admitted, path)
                lifecycleScope.launch {
                    ShortcutTasks.open(this@FileListActivity, "folder:${path.toUri()}", fresh = !isPinned) {
                        // Another app's intent is never started again as it came: only the folder goes on, and the
                        // right to read it, which ends with this activity.
                        FileListActivity::class.createIntent().setAction(Intent.ACTION_VIEW)
                            .setDataAndType(admitted.data, admitted.type)
                            .addFlags(admitted.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            .apply { extraPath = path }
                    }
                    finish()
                }
                return
            }
            fragment = FileListFragment().putArgs(FileListFragment.Args(admitted, isOwnStart))
            supportFragmentManager.commit { add(android.R.id.content, fragment) }
        } else {
            fragment = supportFragmentManager.findFragmentById(android.R.id.content)
                as FileListFragment
        }
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (::fragment.isInitialized && fragment.onKeyShortcut(keyCode, event)) {
            return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ROUTING_SHORTCUT, routingShortcut)
    }

    companion object {
        private const val STATE_ROUTING_SHORTCUT = "routing_shortcut"
        fun createViewIntent(path: Path): Intent =
            own(FileListActivity::class.createIntent())
                .setAction(Intent.ACTION_VIEW)
                .apply { extraPath = path }

        fun createNewTaskIntent(path: Path): Intent = createViewIntent(path)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        // A PendingIntent starts as Ordo on every supported version. The one-time stamp is made at launch.
        internal fun createPrivateLaunchIntent(path: Path): Intent =
            FileListLaunchActivity::class.createIntent().setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .apply { extraPath = path }

        // Before API 26 the launcher itself must be able to start the exported activity.
        fun createLaunchIntent(path: Path): Intent =
            createPrivateLaunchIntent(path).apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    setClass(application, FileListActivity::class.java)
                    ShortcutTasks.markLegacyPin(this, path)
                }
            }

        /** Opens the containing folder and asks its file list to scroll to and highlight [path]. */
        fun createShowInFolderIntent(path: Path): Intent =
            createViewIntent(path.parent ?: path)
                .putExtra(EXTRA_FOCUS_PATH, path.toUri().toString())

        /** Opens the link file [link] from outside of a list, as a tap in its folder does. */
        fun createOpenLinkIntent(link: Path): Intent = createShowInFolderIntent(link).putExtra(EXTRA_OPEN_LINK, true)

        fun createCategoryIntent(category: HomeCategory): Intent =
            own(FileListActivity::class.createIntent())
                .putExtra(EXTRA_HOME_CATEGORY, category.name)

        /** The result list of an AI "show" command: read-only, opened from the command sheet only. */
        fun createShowIntent(request: ShowFileListLiveData.Request): Intent =
            FileListActivity::class.createIntent()
                .putExtra(EXTRA_SHOW_TOKEN, ShowFileListLiveData.Request.register(request))

        fun createSearchIntent(): Intent =
            own(FileListActivity::class.createIntent()).putExtra(EXTRA_SEARCH, true)

        /** Marks an intent as Ordo's own start; see [FileListOrigin]. */
        fun own(intent: Intent): Intent = FileListOrigin.stamp(intent)

        // Only to Ordo itself.
        internal const val EXTRA_REPLACED_TIME = "me.zhanghai.android.files.extra.REPLACED_TIME"
        internal const val EXTRA_REPLACED_SIZE = "me.zhanghai.android.files.extra.REPLACED_SIZE"
        internal const val EXTRA_REPLACED_DIGEST = "me.zhanghai.android.files.extra.REPLACED_DIGEST"

        const val EXTRA_SEARCH = "me.zhanghai.android.files.extra.SEARCH"

        const val EXTRA_SHOW_TOKEN = "me.zhanghai.android.files.extra.SHOW_TOKEN"

        const val EXTRA_HOME_CATEGORY = "me.zhanghai.android.files.extra.HOME_CATEGORY"

        const val ACTION_PICK_LINK_TARGET = "me.zhanghai.android.files.intent.action.PICK_LINK_TARGET"

        const val EXTRA_OPEN_LINK = "me.zhanghai.android.files.extra.OPEN_LINK"

        const val EXTRA_FOCUS_PATH = "me.zhanghai.android.files.extra.FOCUS_PATH"
    }

    class OpenFileContract : ActivityResultContract<List<MimeType>, Path?>() {
        override fun createIntent(context: Context, input: List<MimeType>): Intent =
            own(FileListActivity::class.createIntent())
                .setAction(Intent.ACTION_OPEN_DOCUMENT)
                .setType(MimeType.ANY.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, input.map { it.value }.toTypedArray())

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class CreateFileContract : ActivityResultContract<Triple<MimeType, String?, Path?>, Path?>() {
        override fun createIntent(
            context: Context,
            input: Triple<MimeType, String?, Path?>
        ): Intent =
            own(FileListActivity::class.createIntent())
                .setAction(Intent.ACTION_CREATE_DOCUMENT)
                .setType(input.first.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .apply {
                    input.second?.let { putExtra(Intent.EXTRA_TITLE, it) }
                    input.third?.let { extraPath = it }
                }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    /** The name chosen for a file, and what the file there was when its replacement was agreed to: null if there was none in the list. */
    class NewFile(val path: Path, val replaced: WriteVersion?)

    class SaveAsContract : ActivityResultContract<Triple<MimeType, String?, Path?>, NewFile?>() {
        private val base = CreateFileContract()

        override fun createIntent(context: Context, input: Triple<MimeType, String?, Path?>): Intent = base.createIntent(context, input)

        override fun parseResult(resultCode: Int, intent: Intent?): NewFile? = base.parseResult(resultCode, intent)?.let { path ->
            NewFile(path, intent!!.getStringExtra(EXTRA_REPLACED_TIME)?.let {
                WriteVersion(
                    FileTime.from(Instant.parse(it)) to intent.getLongExtra(EXTRA_REPLACED_SIZE, 0),
                    (intent.getByteArrayExtra(EXTRA_REPLACED_DIGEST) ?: byteArrayOf()).toByteString()
                )
            })
        }
    }

    class PickLinkTargetContract : ActivityResultContract<Path, Path?>() {
        override fun createIntent(context: Context, input: Path): Intent =
            own(FileListActivity::class.createIntent()).setAction(ACTION_PICK_LINK_TARGET).apply { extraPath = input }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class OpenDirectoryContract : ActivityResultContract<Path?, Path?>() {
        override fun createIntent(context: Context, input: Path?): Intent =
            own(FileListActivity::class.createIntent())
                .setAction(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .apply { input?.let { extraPath = it } }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }
}
