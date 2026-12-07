/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.util.concurrent.Executors
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.filelist.sharedFileCanonical
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.supportsExternalStorageManager
import me.zhanghai.android.files.util.valueCompat

/**
 * The folder widget: name, colour and contents of one folder and its newest files. Which folder belongs to which widget
 * lives only in Ordo's own preferences, written by [FolderWidgetConfigActivity] from Ordo's folder picker; a folder
 * is only shown when it is on shared storage (not Ordo's data, not Android/data), checked again at every update.
 */
internal object FolderWidgets {
    private val worker = Executors.newSingleThreadExecutor()
    private const val PREFERENCES_NAME = "widget_folders"
    private const val MAX_FILES = 20

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun folder(context: Context, id: Int): String? = preferences(context).getString(id.toString(), null)

    fun setFolder(context: Context, id: Int, folder: String?) {
        preferences(context).edit { if (folder == null) remove(id.toString()) else putString(id.toString(), folder) }
    }

    /**
     * The resolved [path] when it lies on shared storage; null for anything else. The storage root itself is allowed:
     * [Trash.rootOf] needs a name below the root, so one is added for the check.
     */
    fun allowedFolder(path: String): String? = sharedFileCanonical(path) { Trash.rootOf("$it/x") != null }

    fun hasStorageAccess(context: Context): Boolean =
        if (Environment::class.supportsExternalStorageManager()) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    fun update(context: Context, ids: IntArray, done: () -> Unit = {}) {
        val appContext = context.applicationContext
        worker.execute {
            try {
                val manager = AppWidgetManager.getInstance(appContext)
                ids.forEach { update(appContext, manager, it) }
            } finally {
                done()
            }
        }
    }

    fun entries(folder: String): List<FolderEntry> =
        File(folder).listFiles()?.map { FolderEntry(it.name, it.isDirectory, it.lastModified(), it.length()) }
            ?: emptyList()

    private fun update(context: Context, manager: AppWidgetManager, id: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_folder)
        val configure = PendingIntent.getActivity(
            context, id,
            Intent(context, FolderWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                // Its own PendingIntent per widget: extras alone do not tell two intents apart.
                .setData(Uri.fromParts("ordo-widget", id.toString(), null)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val folder = folder(context, id)?.let(::allowedFolder)
        val message = when {
            folder == null -> R.string.widget_folder_choose
            !hasStorageAccess(context) -> R.string.widget_folder_no_access
            !File(folder).isDirectory -> R.string.widget_folder_missing
            else -> null
        }
        views.setTextViewText(
            R.id.widget_title,
            folder?.let { File(it).name.ifEmpty { it } } ?: context.getString(R.string.widget_folder_label)
        )
        bindColor(context, views, folder)
        if (message != null) {
            // The body says what is missing, with one button that fixes it.
            views.setViewVisibility(R.id.widget_subtitle, View.GONE)
            views.setViewVisibility(R.id.widget_list, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            views.setTextViewText(R.id.widget_empty_text, context.getString(message))
            views.setViewVisibility(R.id.widget_empty_button, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_empty_button,
                context.getString(
                    when (message) {
                        R.string.widget_folder_no_access -> R.string.widget_folder_allow_button
                        R.string.widget_folder_missing -> R.string.widget_folder_change
                        else -> R.string.widget_folder_choose_button
                    }
                )
            )
            // Without access the file list asks for it; otherwise the picker chooses (another) folder.
            val click = if (folder != null && message == R.string.widget_folder_no_access) {
                OrdoWidgets.activity(context, id, FileListActivity.createLaunchIntent(Paths.get(folder)))
            } else {
                configure
            }
            views.setOnClickPendingIntent(android.R.id.background, click)
            views.setOnClickPendingIntent(R.id.widget_header, click)
            views.setOnClickPendingIntent(R.id.widget_empty_button, click)
            manager.updateAppWidget(id, views)
            return
        }
        folder!!
        val counts = folderCounts(entries(folder))
        views.setViewVisibility(R.id.widget_subtitle, View.VISIBLE)
        views.setTextViewText(R.id.widget_subtitle, countText(context, counts))
        // The list's empty view: no button, only the note.
        views.setTextViewText(R.id.widget_empty_text, context.getString(R.string.widget_folder_no_files))
        views.setViewVisibility(R.id.widget_empty_button, View.GONE)
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_list, View.VISIBLE)
        val open = OrdoWidgets.activity(context, id, FileListActivity.createLaunchIntent(Paths.get(folder)))
        views.setOnClickPendingIntent(R.id.widget_header, open)
        views.setOnClickPendingIntent(android.R.id.background, open)
        views.setOnClickPendingIntent(R.id.widget_settings, configure)
        views.setViewVisibility(R.id.widget_settings, View.VISIBLE)
        val service = Intent(context, FolderWidgetService::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        service.data = Uri.parse(service.toUri(Intent.URI_INTENT_SCHEME))
        @Suppress("DEPRECATION")
        views.setRemoteAdapter(R.id.widget_list, service)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        // Mutable only so each row can add its file; the target is fixed to OpenFileActivity, which checks the path
        // itself (shared storage only, type from the file) because it is exported for shortcuts anyway.
        views.setPendingIntentTemplate(
            R.id.widget_list,
            PendingIntent.getActivity(
                context, id, Intent(context, OpenFileActivity::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        manager.updateAppWidget(id, views)
        @Suppress("DEPRECATION")
        manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
    }

    /** "3 folders, 12 files" as the file list's subtitle says it; "Empty" for nothing. */
    private fun countText(context: Context, counts: FolderCounts): String {
        val resources = context.resources
        return listOfNotNull(
            counts.directories.takeIf { it > 0 }?.let {
                resources.getQuantityString(R.plurals.file_list_subtitle_directory_count_format, it, it)
            },
            counts.files.takeIf { it > 0 }?.let {
                resources.getQuantityString(R.plurals.file_list_subtitle_file_count_format, it, it)
            }
        ).joinToString(context.getString(R.string.file_list_subtitle_separator))
            .ifEmpty { context.getString(R.string.widget_folder_empty) }
    }

    /** The folder's own colour (or the default folder colour) on the icon, light and dark as in the file list. */
    private fun bindColor(context: Context, views: RemoteViews, folder: String?) {
        val color = FolderColor.resolve(
            folder?.let { FolderColors.getLoaded(Paths.get(it)) }, Settings.FOLDER_COLOR.valueCompat
        )
        val light = color.tint(false) ?: return
        val dark = color.tint(true) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorInt(R.id.widget_folder_icon, "setColorFilter", light, dark)
        } else {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            views.setInt(R.id.widget_folder_icon, "setColorFilter", if (night) dark else light)
        }
    }

    /** The rows: the newest files of the widget's folder, read when the launcher asks (a binder thread). */
    class Factory(private val context: Context, private val id: Int) : RemoteViewsService.RemoteViewsFactory {
        private var folder: String? = null
        private var files: List<FolderEntry> = emptyList()

        override fun onCreate() {}

        override fun onDataSetChanged() {
            val allowed = folder(context, id)?.let(::allowedFolder)
                ?.takeIf { hasStorageAccess(context) && File(it).isDirectory }
            folder = allowed
            files = allowed?.let { recentFiles(entries(it), MAX_FILES) } ?: emptyList()
        }

        override fun onDestroy() {}

        override fun getCount(): Int = files.size

        override fun getViewAt(position: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_folder_item)
            val file = files.getOrNull(position) ?: return views
            val folder = folder ?: return views
            views.setTextViewText(R.id.widget_file_name, file.name)
            views.setTextViewText(
                R.id.widget_file_details,
                context.getString(
                    R.string.widget_folder_file_details,
                    Formatter.formatShortFileSize(context, file.sizeBytes),
                    DateUtils.getRelativeTimeSpanString(
                        file.modifiedMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                        DateUtils.FORMAT_ABBREV_RELATIVE
                    )
                )
            )
            views.setImageViewResource(R.id.widget_file_icon, MimeType.guessFromPath(file.name).iconRes)
            views.setOnClickFillInIntent(
                R.id.widget_file, Intent().apply { extraPath = Paths.get(folder, file.name) }
            )
            return views
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long = files.getOrNull(position)?.name?.hashCode()?.toLong() ?: 0L

        override fun hasStableIds(): Boolean = true
    }
}

class FolderWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        FolderWidgets.update(context, ids) { result.finish() }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { FolderWidgets.setFolder(context, it, null) }
    }
}

class FolderWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        FolderWidgets.Factory(
            applicationContext,
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        )
}

/**
 * Chooses the folder of a folder widget with Ordo's own folder picker, when the widget is placed and from its settings
 * button. Exported because the launcher starts it; it only accepts ids of Ordo's own folder widgets.
 */
class FolderWidgetConfigActivity : AppActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private val pickFolder: ActivityResultLauncher<Path?> =
        registerForActivityResult(FileListActivity.OpenDirectoryContract(), ::onPicked)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        if (provider != ComponentName(this, FolderWidgetProvider::class.java)) {
            finish()
            return
        }
        if (savedInstanceState == null) {
            pickFolder.launch(FolderWidgets.folder(this, widgetId)?.let { Paths.get(it) })
        }
    }

    private fun onPicked(path: Path?) {
        if (path == null || !path.isLinuxPath) {
            if (path != null) showToast(R.string.widget_folder_not_allowed)
            finish()
            return
        }
        lifecycleScope.launch {
            val folder = withContext(Dispatchers.IO) {
                FolderWidgets.allowedFolder(path.toString())?.takeIf { File(it).isDirectory }
            }
            if (folder == null) {
                showToast(R.string.widget_folder_not_allowed)
                finish()
                return@launch
            }
            FolderWidgets.setFolder(applicationContext, widgetId, folder)
            FolderWidgets.update(applicationContext, intArrayOf(widgetId))
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
    }
}
