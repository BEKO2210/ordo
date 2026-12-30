/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import java.time.Duration
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.EditFtpServerFragment
import me.zhanghai.android.files.storage.EditSftpServerFragment
import me.zhanghai.android.files.storage.EditSmbServerFragment
import me.zhanghai.android.files.storage.EditWebDavServerFragment
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.VolumeAccessDialogFragment
import me.zhanghai.android.files.util.ParcelableArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Every screen of the manifest opens in both designs. A new one is covered without a line here. */
class EveryScreenOpensTest : NewDesignScreens() {
    // Asked for in the test: the volumes are only there after the set-up.
    private val arguments by lazy { mapOf<String, ParcelableArgs>(
        "EditFtpServerActivity" to EditFtpServerFragment.Args(),
        "EditSftpServerActivity" to EditSftpServerFragment.Args(),
        "EditSmbServerActivity" to EditSmbServerFragment.Args(),
        "EditWebDavServerActivity" to EditWebDavServerFragment.Args(),
        "VolumeAccessDialogActivity" to VolumeAccessDialogFragment.Args(StorageVolumeListLiveData.value!!.first()) {}
    ) }

    /** Dialogs about one file, server or question, never started from outside, and players that need a session. */
    private val notByThemselves = setOf(
        "EditFileActivity", "OpenFileAsDialogActivity", "EditDeviceStorageDialogActivity", "AddExternalStorageShortcutActivity",
        "EditExternalStorageShortcutDialogActivity", "EditDocumentTreeDialogActivity", "EditBookmarkDirectoryDialogActivity",
        "ArchivePasswordDialogActivity", "FileJobErrorDialogActivity", "FileJobConflictDialogActivity",
        "AudioPlayerActivity", "VideoPlayerActivity", "MusicLauncherActivity"
    )

    private fun failures(design: String): List<String> {
        Settings.DESIGN.putValue(design)
        val application = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val screens = application.packageManager.getPackageInfo(
            application.packageName, PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS
        ).activities!!.filter { it.targetActivity == null && it.name.startsWith("me.zhanghai.") }.map { it.name }
        assertTrue("screens: ${screens.size}", screens.size > 40)
        return screens.filter { it.substringAfterLast('.') !in notByThemselves }.mapNotNull { name ->
            try {
                val type = Class.forName(name).asSubclass(Activity::class.java)
                controllers += Robolectric.buildActivity(type, Intent(application, type).apply {
                    arguments[type.simpleName]?.let { putExtra(it.javaClass.name, it) }
                }).setup()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
                null
            } catch (e: Throwable) {
                val cause = generateSequence(e) { it.cause }.last()
                "$name: $cause at ${cause.stackTrace.firstOrNull { it.className.startsWith("me.zhanghai.") }}"
            } finally {
                closeAll()
            }
        }
    }

    @Test
    fun everyScreenOpensInTheNewDesign() = assertEquals("", failures("golden").joinToString("\n"))

    @Test
    fun everyScreenOpensInTheClassicDesign() = assertEquals("", failures("classic").joinToString("\n"))
}
