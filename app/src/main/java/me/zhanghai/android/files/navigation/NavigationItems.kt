/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Environment
import android.os.storage.StorageVolume
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.Size
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.apps.AppsActivity
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.getIconRes
import me.zhanghai.android.files.compat.isPrimaryCompat
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.file.JavaFile
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.storageVolume
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.home.QuickAccessItem
import me.zhanghai.android.files.home.QuickAccessKind
import me.zhanghai.android.files.home.showFolderMenu
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.storage.AddStorageDialogActivity
import me.zhanghai.android.files.storage.DocumentTree
import me.zhanghai.android.files.storage.FileSystemRoot
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.VaultActivity
import me.zhanghai.android.files.gallery.ImagesLauncherActivity
import me.zhanghai.android.files.viewer.audio.MusicLauncherActivity
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity
import me.zhanghai.android.files.viewer.video.VideoLauncherActivity

val navigationItems: List<NavigationItem?>
    get() =
        mutableListOf<NavigationItem?>().apply {
            add(HomeItem())
            // In the new design every group has its heading, the first one too.
            if (Settings.isNewDesign) add(null)
            // No divider on top when every built-in app is turned off for the menu.
            builtInAppItems.takeIf { it.isNotEmpty() }?.let { addAll(it); add(null) }
            addAll(storageItems)
            // Before R, the direct path is read-only and VolumeAccess asks once before the first change.
            addAll(storageVolumeItems)
            add(AddStorageItem())
            val standardDirectoryItems = standardDirectoryItems
            if (standardDirectoryItems.isNotEmpty()) {
                add(null)
                addAll(standardDirectoryItems)
            }
            val bookmarkDirectoryItems = bookmarkDirectoryItems
            if (bookmarkDirectoryItems.isNotEmpty()) {
                add(null)
                addAll(bookmarkDirectoryItems)
            }
            add(null)
            addAll(menuItems)
        }

class HomeItem : NavigationItem() {
    override val id: Long = R.string.navigation_home.toLong()
    override val iconRes: Int = R.drawable.settings_home_icon_white_24dp
    override fun getTitle(context: Context): String = context.getString(R.string.navigation_home)
    override fun isChecked(listener: Listener): Boolean = listener.isHome
    override fun onClick(listener: Listener) {
        listener.closeNavigationDrawer()
        listener.navigateHome()
    }
}

// Ordo's own apps come first, whether or not their launcher icon is switched on; Settings > Built-in apps >
// "In the side menu" chooses which of them are listed.
private val builtInAppItems: List<NavigationItem>
    get() {
        val shown = Settings.NAVIGATION_APPS.valueCompat
        return BuiltInApp.available.filter { it.name in shown }.map(::BuiltInAppItem)
    }

internal fun BuiltInApp.homeIntent(): Intent = when (this) {
    BuiltInApp.MUSIC -> MusicLauncherActivity::class.createIntent()
    BuiltInApp.VIDEO -> VideoLauncherActivity::class.createIntent()
    BuiltInApp.IMAGES -> ImagesLauncherActivity::class.createIntent()
    BuiltInApp.TEXT -> TextLauncherActivity::class.createIntent()
    BuiltInApp.PDF -> PdfLauncherActivity::class.createIntent()
}

internal fun BuiltInApp.homeIcon(context: Context): Drawable? = aliasPrefix?.let {
    LauncherIcons.icon(context, it, LauncherIcons.chosenColor(context, it), LauncherIcons.chosenStyle(context))
}

private class BuiltInAppItem(val app: BuiltInApp) : NavigationItem() {
    override val groupTitleRes: Int
        get() = R.string.navigation_apps

    override val id: Long
        get() = app.labelRes.toLong()

    override val iconRes: Int
        @DrawableRes
        get() = app.iconRes

    // The launcher icon in the colour the user chose for it, so the menu entry looks like the app on the home screen.
    override fun getIcon(context: Context): Drawable? =
        app.homeIcon(context) ?: super.getIcon(context)

    override val tintsIcon: Boolean
        get() = false

    override fun getTitle(context: Context): String = context.getString(app.labelRes)

    // Tells the app apart from the Music and Movies folders further down.
    override fun getSubtitle(context: Context): String = context.getString(
        when (app) {
            BuiltInApp.IMAGES -> R.string.navigation_images_subtitle
            BuiltInApp.PDF -> R.string.pdf_all
            BuiltInApp.TEXT -> R.string.navigation_text_subtitle
            else -> R.string.navigation_app_subtitle
        }
    )

    override fun onClick(listener: Listener) {
        listener.launchIntent(app.homeIntent())
        listener.closeNavigationDrawer()
    }
}

private val storageItems: List<NavigationItem>
    @Size(min = 0)
    get() =
        Settings.STORAGES.valueCompat.filter { it.isVisible }.map {
            if (it.path != null) PathStorageItem(it) else IntentStorageItem(it)
        }

private abstract class PathItem(val path: Path) : NavigationItem() {
    override fun isChecked(listener: Listener): Boolean = listener.currentPath == path

    override fun onClick(listener: Listener) {
        if (this is NavigationRoot) {
            listener.navigateToRoot(path)
        } else {
            listener.navigateTo(path)
        }
        listener.closeNavigationDrawer()
    }
}

private class PathStorageItem(
    private val storage: Storage
) : PathItem(storage.path!!), NavigationRoot {
    override val groupTitleRes: Int
        get() = R.string.storage_list_title

    init {
        require(storage.isVisible)
    }

    override val id: Long
        get() = storage.id

    override val iconRes: Int
        @DrawableRes
        get() = storage.iconRes

    override fun getTitle(context: Context): String = storage.getName(context)

    override fun getSubtitle(context: Context): String? = storage.linuxPath?.let { storageSubtitles[it] }

    override fun loadSubtitle(context: Context): String? =
        storage.linuxPath?.let { loadStorageSubtitle(it, context) }

    override val longClickLabelRes: Int
        get() = R.string.video_more_button

    override fun onLongClick(anchor: View, listener: Listener): Boolean {
        listener.showStorageMenu(anchor, storage)
        return true
    }

    override fun getName(context: Context): String = getTitle(context)
}

private class IntentStorageItem(
    private val storage: Storage
) : NavigationItem() {
    override val groupTitleRes: Int
        get() = R.string.storage_list_title

    init {
        require(storage.isVisible)
    }

    override val id: Long
        get() = storage.id

    override val iconRes: Int
        @DrawableRes
        get() = storage.iconRes

    override fun getTitle(context: Context): String = storage.getName(context)

    override fun onClick(listener: Listener) {
        listener.launchIntent(storage.createIntent()!!)
        listener.closeNavigationDrawer()
    }

    override val longClickLabelRes: Int
        get() = R.string.video_more_button

    override fun onLongClick(anchor: View, listener: Listener): Boolean {
        listener.showStorageMenu(anchor, storage)
        return true
    }
}

private val storageVolumeItems: List<NavigationItem>
    @Size(min = 0)
    get() =
        StorageVolumeListLiveData.valueCompat.filter { !it.isPrimaryCompat && it.isMounted }
            // Added by hand as "External storage", the only way there was before R: not a second time.
            .filterNot { volume ->
                Settings.STORAGES.valueCompat.any { it is DocumentTree && it.uri.storageVolume == volume }
            }
            .map { StorageVolumeItem(it) }

private class StorageVolumeItem(
    private val storageVolume: StorageVolume
) : PathItem(Paths.get(storageVolume.pathCompat)), NavigationRoot {
    override val groupTitleRes: Int
        get() = R.string.storage_list_title

    override val id: Long
        get() = storageVolume.hashCode().toLong()

    override val iconRes: Int
        @DrawableRes
        get() = storageVolume.getIconRes(application)

    override fun getTitle(context: Context): String = storageVolume.getDescriptionCompat(context)

    override fun getSubtitle(context: Context): String? = storageSubtitles[storageVolume.pathCompat]

    override fun loadSubtitle(context: Context): String? = loadStorageSubtitle(storageVolume.pathCompat, context)

    override fun getName(context: Context): String = getTitle(context)
}

// The last free-space text per path, so a row is bound at once and the file system is asked in the background.
private val storageSubtitles = java.util.concurrent.ConcurrentHashMap<String, String>()

private fun loadStorageSubtitle(linuxPath: String, context: Context): String? {
    val subtitle = getStorageSubtitle(linuxPath, context)
    if (subtitle != null) storageSubtitles[linuxPath] = subtitle else storageSubtitles.remove(linuxPath)
    return subtitle
}

private fun getStorageSubtitle(linuxPath: String, context: Context): String? {
    var totalSpace = JavaFile.getTotalSpace(linuxPath)
    val freeSpace: Long
    when {
        totalSpace != 0L -> freeSpace = JavaFile.getUsableSpace(linuxPath)
        linuxPath == FileSystemRoot.LINUX_PATH -> {
            // Root directory may not be an actual partition on legacy Android versions (can be
            // a ramdisk instead). On modern Android the system partition will be mounted as
            // root instead so let's try with the system partition again.
            // @see https://source.android.com/devices/bootloader/system-as-root
            val systemPath = Environment.getRootDirectory().path
            totalSpace = JavaFile.getTotalSpace(systemPath)
            freeSpace = JavaFile.getUsableSpace(systemPath)
        }
        else -> freeSpace = 0
    }
    if (totalSpace == 0L) {
        return null
    }
    val freeSpaceString = freeSpace.asFileSize().formatHumanReadable(context)
    val totalSpaceString = totalSpace.asFileSize().formatHumanReadable(context)
    return context.getString(
        R.string.navigation_storage_subtitle_format, freeSpaceString, totalSpaceString
    )
}

private class AddStorageItem : NavigationItem() {
    override val groupTitleRes: Int
        get() = R.string.storage_list_title

    override val id: Long = R.string.navigation_add_storage.toLong()

    @DrawableRes
    override val iconRes: Int = R.drawable.add_icon_white_24dp

    override fun getTitle(context: Context): String =
        context.getString(R.string.navigation_add_storage)

    override fun onClick(listener: Listener) {
        listener.launchIntent(AddStorageDialogActivity::class.createIntent())
    }
}

private val standardDirectoryItems: List<NavigationItem>
    @Size(min = 0)
    get() =
        StandardDirectoriesLiveData.valueCompat
            .filter { it.isEnabled }
            .map { StandardDirectoryItem(it) }

private class StandardDirectoryItem(
    private val standardDirectory: StandardDirectory
) : PathItem(Paths.get(getExternalStorageDirectory(standardDirectory.relativePath))) {
    override val groupTitleRes: Int
        get() = R.string.video_library_folders

    init {
        require(standardDirectory.isEnabled)
    }

    override val id: Long
        get() = standardDirectory.id

    override val iconRes: Int
        @DrawableRes
        get() = standardDirectory.iconRes

    override fun getTitle(context: Context): String = standardDirectory.getTitle(context)

    override val longClickLabelRes: Int get() = R.string.video_more_button

    override fun onLongClick(anchor: View, listener: Listener): Boolean {
        QuickAccessItem(getTitle(anchor.context), path, iconRes, QuickAccessKind.Standard(standardDirectory.relativePath))
            .showFolderMenu(anchor, listener::launchIntent)
        return true
    }
}

val standardDirectories: List<StandardDirectory>
    get() {
        val settingsMap = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.associateBy { it.id }
        return defaultStandardDirectories.map {
            val settings = settingsMap[it.key]
            if (settings != null) it.withSettings(settings) else it
        }
    }

private const val relativePathSeparator = ":"

private const val MESSENGER_FOLDERS_KEY = "messenger_folders"

// What the last look found, also one of an earlier start: the menu and the home screen begin with it, so nothing moves
// on them later unless a messenger came or went.
private val messengerFolders: Set<String>
    get() = defaultSharedPreferences.getStringSet(MESSENGER_FOLDERS_KEY, null).orEmpty()

/** Looks on disk which folders of messengers are there (Android 7 to 10), and tells the menu when that changed. */
@WorkerThread
fun findMessengerFolders() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return
    val found = DEFAULT_STANDARD_DIRECTORIES.map { it.relativePath }.filter { relativePathSeparator in it }
        .flatMap { it.split(relativePathSeparator) }
        .filterTo(mutableSetOf()) { JavaFile.isDirectory(getExternalStorageDirectory(it)) }
    if (found == messengerFolders) return
    defaultSharedPreferences.edit { putStringSet(MESSENGER_FOLDERS_KEY, found) }
    StandardDirectoriesLiveData.reload()
}

private val defaultStandardDirectories: List<StandardDirectory>
    // HACK: Show QQ, TIM and WeChat standard directories based on whether the directory exists.
    get() =
        DEFAULT_STANDARD_DIRECTORIES.mapNotNull {
            when (it.iconRes) {
                R.drawable.qq_icon_white_24dp, R.drawable.tim_icon_white_24dp,
                R.drawable.wechat_icon_white_24dp -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        // Direct access to Android/data is blocked since Android 11.
                        null
                    } else {
                        for (relativePath in it.relativePath.split(relativePathSeparator)) {
                            if (relativePath in messengerFolders) {
                                return@mapNotNull it.copy(relativePath = relativePath)
                            }
                        }
                        null
                    }
                }
                else -> it
            }
        }

// @see android.os.Environment#STANDARD_DIRECTORIES
private val DEFAULT_STANDARD_DIRECTORIES = listOf(
    StandardDirectory(
        R.drawable.alarm_icon_white_24dp, R.string.navigation_standard_directory_alarms,
        Environment.DIRECTORY_ALARMS, false
    ),
    StandardDirectory(
        R.drawable.camera_icon_white_24dp, R.string.navigation_standard_directory_dcim,
        Environment.DIRECTORY_DCIM, true
    ),
    StandardDirectory(
        R.drawable.document_icon_white_24dp, R.string.navigation_standard_directory_documents,
        Environment.DIRECTORY_DOCUMENTS, false),
    StandardDirectory(
        R.drawable.download_icon_white_24dp, R.string.navigation_standard_directory_downloads,
        Environment.DIRECTORY_DOWNLOADS, true
    ),
    StandardDirectory(
        R.drawable.video_icon_white_24dp, R.string.navigation_standard_directory_movies,
        Environment.DIRECTORY_MOVIES, true
    ),
    StandardDirectory(
        R.drawable.audio_icon_white_24dp, R.string.navigation_standard_directory_music,
        Environment.DIRECTORY_MUSIC, true
    ),
    StandardDirectory(
        R.drawable.notification_icon_white_24dp,
        R.string.navigation_standard_directory_notifications, Environment.DIRECTORY_NOTIFICATIONS,
        false
    ),
    StandardDirectory(
        R.drawable.image_icon_white_24dp, R.string.navigation_standard_directory_pictures,
        Environment.DIRECTORY_PICTURES, true
    ),
    StandardDirectory(
        R.drawable.podcast_icon_white_24dp, R.string.navigation_standard_directory_podcasts,
        Environment.DIRECTORY_PODCASTS, false
    ),
    StandardDirectory(
        R.drawable.ringtone_icon_white_24dp, R.string.navigation_standard_directory_ringtones,
        Environment.DIRECTORY_RINGTONES, false
    ),
    StandardDirectory(
        R.drawable.qq_icon_white_24dp, R.string.navigation_standard_directory_qq,
        listOf("Android/data/com.tencent.mobileqq/Tencent/QQfile_recv", "Tencent/QQfile_recv")
            .joinToString(relativePathSeparator), true
    ),
    StandardDirectory(
        R.drawable.tim_icon_white_24dp, R.string.navigation_standard_directory_tim,
        listOf("Android/data/com.tencent.tim/Tencent/TIMfile_recv", "Tencent/TIMfile_recv")
            .joinToString(relativePathSeparator), true
    ),
    StandardDirectory(
        R.drawable.wechat_icon_white_24dp, R.string.navigation_standard_directory_wechat,
        listOf("Android/data/com.tencent.mm/MicroMsg/Download", "Tencent/MicroMsg/Download")
            .joinToString(relativePathSeparator), true
    )
)

internal fun getExternalStorageDirectory(relativePath: String): String =
    @Suppress("DEPRECATION")
    Environment.getExternalStoragePublicDirectory(relativePath).path

private val bookmarkDirectoryItems: List<NavigationItem>
    @Size(min = 0)
    get() = Settings.BOOKMARK_DIRECTORIES.valueCompat.map { BookmarkDirectoryItem(it) }

private class BookmarkDirectoryItem(
    private val bookmarkDirectory: BookmarkDirectory
) : PathItem(bookmarkDirectory.path) {
    override val groupTitleRes: Int
        get() = R.string.settings_bookmark_directories_title

    // We cannot simply use super.getId() because different bookmark directories may have
    // the same path.
    override val id: Long
        get() = bookmarkDirectory.id

    override val folderIconPath: Path
        get() = path

    @DrawableRes
    override val iconRes: Int = R.drawable.directory_icon_white_24dp

    override fun getTitle(context: Context): String = bookmarkDirectory.name

    override val longClickLabelRes: Int get() = R.string.video_more_button

    override fun onLongClick(anchor: View, listener: Listener): Boolean {
        QuickAccessItem(getTitle(anchor.context), path, iconRes, QuickAccessKind.Bookmark(bookmarkDirectory))
            .showFolderMenu(anchor, listener::launchIntent)
        return true
    }
}

private val menuItems: List<NavigationItem>
    @Size(9)
    get() = listOf(
        IntentMenuItem(
            R.drawable.apps_icon_white_24dp, R.string.navigation_apps,
            AppsActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.storage_analysis_icon_white_24dp, R.string.navigation_analysis,
            AnalysisActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.delete_icon_white_24dp, R.string.navigation_trash,
            TrashActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.lock_icon_white_24dp, R.string.navigation_vault,
            VaultActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.backup_icon_white_24dp, R.string.navigation_backup,
            BackupActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.shared_directory_icon_white_24dp, R.string.navigation_ftp_server,
            FtpServerActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.settings_icon_white_24dp, R.string.navigation_settings,
            SettingsActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.about_icon_white_24dp, R.string.navigation_about,
            AboutActivity::class.createIntent()
        ),
        IntentMenuItem(
            R.drawable.legal_icon_white_24dp, R.string.legal_title,
            LegalActivity::class.createIntent()
        )
    )

private abstract class MenuItem(
    @DrawableRes override val iconRes: Int,
    @StringRes val titleRes: Int
) : NavigationItem() {
    override val groupTitleRes: Int
        get() = R.string.settings_group_more

    override fun getTitle(context: Context): String = context.getString(titleRes)
}

private class IntentMenuItem(
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    private val intent: Intent
) : MenuItem(iconRes, titleRes) {
    override val id: Long
        get() = intent.component.hashCode().toLong()

    override fun onClick(listener: Listener) {
        listener.launchIntent(intent)
        listener.closeNavigationDrawer()
    }
}
