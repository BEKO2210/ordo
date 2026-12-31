/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.os.Environment
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import io.mockk.unmockkObject
import java.io.File
import java.io.RandomAccessFile
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.apps.AppsActivity
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.screenshotPhotos
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.trash.TrashStorageTest
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

/** Storage analysis, trash, vault, backup and apps in the new design, on every kind of screen. */
@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class StorageLookTest : NewDesignScreens() {
    @Suppress("DEPRECATION")
    private val root: File = Environment.getExternalStorageDirectory()

    @Before
    fun fill() {
        root.mkdirs()
        val names = listOf(
            "DCIM/Camera/VID_20261224_181503.mp4" to 1_840, "DCIM/Camera/VID_20261130_093011.mp4" to 912,
            "DCIM/Camera/IMG_20261225_120455.jpg" to 7, "DCIM/Camera/IMG_20261225_120501.jpg" to 6,
            "DCIM/Screenshots/Screenshot_20261220.png" to 3, "Movies/Tears of Steel.mkv" to 1_210,
            "Music/Okeanos - Harbour Lights.flac" to 48, "Music/Sandglass - Dune Walk.mp3" to 9,
            "Download/Handbuch Waschmaschine.pdf" to 24, "Download/Handbuch Waschmaschine (1).pdf" to 24,
            "Download/ordo-1.3.0.apk" to 84, "Download/Karte Schwarzwald offline.zip" to 640,
            "Documents/Steuererklärung 2025.pdf" to 4, "Documents/Mietvertrag.docx" to 1,
            "WhatsApp/Media/VID-20260304-WA0007.mp4" to 88, "Documents/Archiv/Fotobuch Entwurf.psd" to 410
        )
        for ((name, megabytes) in names) File(root, name).let { file ->
            file.parentFile!!.mkdirs()
            RandomAccessFile(file, "rw").use { it.setLength(megabytes * 1_000_000L) }
            file.setLastModified(System.currentTimeMillis() - (name.hashCode() and 255) * 86_400_000L)
        }
        File(root, "Leer").mkdirs()
        // 128 GB, 41 GB of them free, in blocks of 4 kB.
        ShadowStatFs.registerStats(root, 31_250_000, 10_000_000, 10_000_000)
        TrashStorageTest.mockStorageRoot(root.path)
    }

    @After
    fun clear() {
        unmockkObject(Trash)
        root.listFiles()?.forEach { it.deleteRecursively() }
    }

    @Test
    fun analysis() = onEach { look ->
        for (page in listOf(null, "duplicates", "large")) {
            val activity = launch<AnalysisActivity>(AnalysisActivity.createIntent(RuntimeEnvironment.getApplication(), root.path, page))
            idleMainUntil { !activity.findViewById<View>(R.id.scanView).isVisible }
            shoot(activity, "analysis-${page ?: "overview"}", look)
            if (page == "large") {
                val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                list.getChildAt(0).performLongClick()
                settle(activity)
                list.getChildAt(1).performClick()
                shoot(activity, "analysis-selected", look, floating = "Button")
            }
            if (page == null) {
                activity.findViewById<View>(R.id.overview).scrollBy(0, 2_000)
                shoot(activity, "analysis-overview-2", look, sound = false)
                activity.findViewById<View>(R.id.overview).scrollBy(0, 9_000)
                shoot(activity, "analysis-overview-3", look, sound = false)
            }
        }
    }

    @Test
    fun trash() {
        onEach(Look.DARK, Look.LIGHT) { look -> shoot(launch<TrashActivity>(), "trash-empty", look) }
        for ((index, name) in listOf("Download/Rechnung Stadtwerke.pdf", "DCIM/Camera/IMG_20261201_1.jpg", "Music/Alt.mp3", "Projekte").withIndex()) {
            val at = System.currentTimeMillis() - index * 200_000_000L
            val entry = TrashEntry("$at-$index", root.path, "${root.path}/$name", at)
            entry.file.parentFile!!.mkdirs()
            entry.infoFile.parentFile!!.mkdirs()
            screenshotPhotos.firstOrNull()?.takeIf { name.endsWith("jpg") }?.copyTo(entry.file, overwrite = true)
                ?: RandomAccessFile(entry.file, "rw").use { it.setLength(3_400_000L * (index + 1)) }
            entry.infoFile.outputStream().use { Trash.formatInfo(entry.originalPath, at).store(it, null) }
        }
        onEach { look ->
            val activity = launch<TrashActivity>()
            idleMainUntil { activity.findViewById<RecyclerView>(R.id.recyclerView).adapter!!.itemCount > 3 }
            shoot(activity, "trash", look)
            val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
            // A box is there only once something is to be selected: by "Select", or by a tap on a file.
            fun boxes() = list.children.mapNotNull { it.findViewById<View>(R.id.checkBox) }.filter { it.isVisible }.count()
            assertEquals(0, boxes())
            activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_select, 0)
            settle(activity)
            assertTrue(boxes() > 0)
            // Back leaves the selection, not the trash.
            activity.onBackPressedDispatcher.onBackPressed()
            settle(activity)
            assertFalse(activity.isFinishing)
            assertEquals(0, boxes())
            val rows = list.children.filter { it.findViewById<View>(R.id.checkBox) != null }.toList()
            rows[0].performClick()
            settle(activity)
            list.children.filter { it.findViewById<View>(R.id.checkBox) != null }.toList()[1].performClick()
            shoot(activity, "trash-selected", look, floating = "Button")
        }
    }

    @Test
    fun vault() {
        onEach { look -> shoot(launch<VaultActivity>(), "vault-locked", look) }
        for (name in listOf("Personalausweis.jpg", "Bankvollmacht.pdf", "Passwörter.txt")) {
            Vault.store.add("${root.path}/Documents/$name", ByteArray(3000).inputStream(), System.currentTimeMillis())
        }
        onEach { look ->
            val activity = launch<VaultActivity>()
            val fragment = activity.supportFragmentManager.fragments.single()
            androidx.lifecycle.ViewModelProvider(fragment)[me.zhanghai.android.files.vault.VaultViewModel::class.java].unlock()
            idleMainUntil { activity.findViewById<RecyclerView>(R.id.recyclerView).adapter!!.itemCount > 4 }
            shoot(activity, "vault", look)
            if (look != Look.DARK) return@onEach
            activity.findViewById<View>(R.id.headerButton).performClick()
            settle(activity)
            assertTrue(activity.findViewById<View>(R.id.checkBox).isVisible)
            shoot(activity, "vault-selecting", look, floating = "Button")
            activity.onBackPressedDispatcher.onBackPressed()
            settle(activity)
            assertFalse(activity.isFinishing)
            assertFalse(activity.findViewById<View>(R.id.checkBox).isVisible)
        }
    }

    @Test
    fun backup() = onEach { look ->
        val activity = launch<BackupActivity>()
        idleMainUntil { activity.findViewById<android.view.ViewGroup>(R.id.itemList).childCount > 0 }
        shoot(activity, "backup", look, floating = "startButton")
    }

    @Test
    fun backupAtWork() = onEach(Look.DARK, Look.LIGHT, Look.LARGE, Look.LANDSCAPE) { look ->
        for ((name, status) in listOf(
            "running" to BackupStatus.Running(7001, 42, "DCIM/Camera/VID_20261224_181503.mp4"),
            "done" to BackupStatus.Done(1_284, 5_310_000_000, emptyList()), "failed" to BackupStatus.Failed("Kein Platz mehr", true)
        )) {
            BackupStatusLiveData.value = status
            shoot(launch<BackupActivity>(), "backup-$name", look)
            BackupStatusLiveData.value = BackupStatus.Idle
        }
    }

    @Test
    fun apps() = onEach(Look.DARK, Look.LIGHT) { look -> shoot(launch<AppsActivity>(), "apps", look) }
}
