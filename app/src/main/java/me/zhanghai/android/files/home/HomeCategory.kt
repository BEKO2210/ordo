/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import java.util.Locale

enum class HomeCategory(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    @ColorRes val colorRes: Int
) {
    IMAGES(R.string.home_category_images, R.drawable.image_icon_white_24dp, R.color.home_images),
    VIDEOS(R.string.home_category_videos, R.drawable.video_icon_white_24dp, R.color.home_videos),
    AUDIO(R.string.home_category_audio, R.drawable.audio_icon_white_24dp, R.color.home_audio),
    DOCUMENTS(R.string.home_category_documents, R.drawable.document_icon_white_24dp, R.color.home_documents),
    DOWNLOADS(R.string.home_category_downloads, R.drawable.download_icon_white_24dp, R.color.home_downloads),
    APKS(R.string.home_category_apks, R.drawable.android_icon_white_24dp, R.color.home_apks),
    ARCHIVES(R.string.home_category_archives, R.drawable.archive_icon_white_24dp, R.color.home_archives);

    companion object {
        private val documentExtensions = setOf(
            "doc", "docx", "epub", "htm", "html", "md", "odf", "odg", "odp", "ods",
            "odt", "pages", "pdf", "ppt", "pptx", "rtf", "tex", "txt", "xls", "xlsx"
        )
        private val archiveExtensions = setOf(
            "7z", "bz", "bz2", "cab", "cpio", "gz", "jar", "lz", "lzma", "rar", "tar",
            "tbz", "tbz2", "tgz", "txz", "xz", "zip", "zst"
        )

        // A file in Download/ counts for Downloads and for its type, like Samsung My Files.
        fun classify(mimeType: String?, fileName: String, relativePath: String?): Set<HomeCategory> {
            val normalizedPath = relativePath.orEmpty().replace('\\', '/').lowercase(Locale.ROOT)
            val isDownload = normalizedPath == "download" || normalizedPath.startsWith("download/")
            val type = classifyType(mimeType, fileName)
            return setOfNotNull(type, if (isDownload) DOWNLOADS else null)
        }

        private fun classifyType(mimeType: String?, fileName: String): HomeCategory? {
            val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (mimeType == "application/vnd.android.package-archive" || extension == "apk") {
                return APKS
            }
            if (extension in archiveExtensions || mimeType.orEmpty().let {
                    it == "application/zip" || it == "application/x-7z-compressed" ||
                        it == "application/vnd.rar" || it == "application/x-rar-compressed" ||
                        it == "application/x-tar" || it == "application/gzip"
                }) {
                return ARCHIVES
            }
            return when {
                mimeType?.startsWith("image/") == true -> IMAGES
                mimeType?.startsWith("video/") == true -> VIDEOS
                mimeType?.startsWith("audio/") == true -> AUDIO
                mimeType?.startsWith("text/") == true || extension in documentExtensions -> DOCUMENTS
                else -> null
            }
        }
    }
}

/** A tile as the tile choice lists it: its key with the sign and the name it has on the home screen. */
class HomeTileSign(
    val key: String,
    @DrawableRes val iconRes: Int,
    @StringRes val titleRes: Int,
    @ColorRes val colorRes: Int
)

/**
 * The home screen's tiles in its order: the categories by name, then the tools. A user can hide them (#315); the
 * ones in [EXTRA_KEYS] are the other way round: only there once chosen (#491).
 */
object HomeTiles {
    const val SCREENSHOTS = "SCREENSHOTS"
    const val APPS = "APPS"
    const val TRASH = "TRASH"
    const val FTP = "FTP"
    const val ANALYSIS = "ANALYSIS"
    const val VAULT = "VAULT"
    const val CLOUD = "CLOUD"
    const val TEXT = "TEXT"
    const val PDF = "PDF"
    val SIGNS: List<HomeTileSign> =
        HomeCategory.entries.map { HomeTileSign(it.name, it.iconRes, it.titleRes, it.colorRes) } + listOf(
            HomeTileSign(
                SCREENSHOTS, R.drawable.screenshot_icon_white_24dp, R.string.home_screenshots, R.color.home_screenshots
            ),
            HomeTileSign(APPS, R.drawable.apps_icon_white_24dp, R.string.navigation_apps, R.color.home_apps),
            HomeTileSign(TRASH, R.drawable.delete_icon_white_24dp, R.string.navigation_trash, R.color.home_trash),
            HomeTileSign(
                FTP, R.drawable.shared_directory_icon_white_24dp, R.string.navigation_ftp_server, R.color.home_backup
            ),
            HomeTileSign(
                ANALYSIS, R.drawable.storage_analysis_icon_white_24dp, R.string.home_tile_analysis,
                R.color.home_analysis
            ),
            HomeTileSign(VAULT, R.drawable.lock_icon_white_24dp, R.string.navigation_vault, R.color.home_vault),
            HomeTileSign(CLOUD, R.drawable.cloud_icon_white_24dp, R.string.home_cloud, R.color.home_backup),
            HomeTileSign(TEXT, R.drawable.text_file_icon_white_24dp, R.string.ordo_text_title, R.color.home_documents),
            HomeTileSign(PDF, R.drawable.pdf_app_icon_24dp, R.string.launcher_pdf_label, R.color.home_documents)
        )
    val KEYS: List<String> = SIGNS.map { it.key }
    val EXTRA_KEYS: List<String> = listOf(FTP, ANALYSIS, TEXT, PDF)

    fun sign(key: String): HomeTileSign = SIGNS.first { it.key == key }

    fun iconRes(context: Context, key: String): Int {
        val app = when (key) {
            TEXT -> BuiltInApp.TEXT
            PDF -> BuiltInApp.PDF
            else -> return sign(key).iconRes
        }
        val prefix = app.aliasPrefix!!
        return LauncherIcons.iconRes(prefix, LauncherIcons.chosenColor(context, prefix), LauncherIcons.chosenStyle(context))
            ?: sign(key).iconRes
    }

    fun isShown(key: String, hidden: Set<String>, extra: Set<String>): Boolean =
        if (key in EXTRA_KEYS) key in extra else key !in hidden

    /**
     * Hiding is fine while at least one tile stays on the home screen; unknown keys hide and add nothing. Screenshots
     * do not count: without a screenshot folder that tile is not there.
     */
    fun canHide(hidden: Set<String>, extra: Set<String> = emptySet()): Boolean =
        (KEYS - SCREENSHOTS).any { isShown(it, hidden, extra) }
}
