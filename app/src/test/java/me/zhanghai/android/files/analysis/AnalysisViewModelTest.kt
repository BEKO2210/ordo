/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.analysis

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.lifecycle.SavedStateHandle
import java.io.File
import java.io.RandomAccessFile
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

/** Scan lifecycle of [AnalysisViewModel]: progress, results, cancel, failure, and removing deleted paths. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class AnalysisViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.MOTION.putValue("off")
    }

    private fun viewModel(root: File): AnalysisViewModel =
        AnalysisViewModel(SavedStateHandle(mapOf(AnalysisActivity.EXTRA_ROOT to root.absolutePath)))

    private fun awaitDone(vm: AnalysisViewModel): AnalysisResult {
        idleMainUntil {
            vm.state.value is AnalysisState.Done || vm.state.value is AnalysisState.Failed
        }
        assertTrue("expected Done, was ${vm.state.value}", vm.state.value is AnalysisState.Done)
        return (vm.state.value as AnalysisState.Done).result
    }

    private fun seed(root: File) {
        val day = 24L * 60 * 60 * 1000
        val dup = ByteArray(4096) { 9 }
        File(root, "Download").mkdirs()
        File(root, "Download/copy-a.bin").writeBytes(dup)
        File(root, "Download/copy-b.bin").writeBytes(dup)
        File(root, "Download/setup.apk").writeBytes(ByteArray(200))
        File(root, "Download/ancient.txt").also {
            it.writeText("old")
            assertTrue(it.setLastModified(System.currentTimeMillis() - 200 * day))
        }
        RandomAccessFile(File(root, "Download/huge.bin"), "rw").use {
            it.setLength(StorageAnalysis.LARGE_FILE_SIZE)
        }
        File(root, "DCIM").mkdirs()
        File(root, "DCIM/shot.jpg").writeBytes(ByteArray(80))
        File(root, "LeftoverEmpty").mkdirs()
        File(root, "very-long-${"n".repeat(180)}.txt").writeText("long")
    }

    @Test
    fun selectionReplacesAndPrunesToVisiblePaths() {
        val vm = viewModel(folder.newFolder("selection"))
        vm.selectedPaths += setOf("/gone/a", "/gone/b")
        vm.replaceSelection(listOf("/page/one", "/page/two"))
        assertEquals(setOf("/page/one", "/page/two"), vm.selectedPaths)
        vm.pruneSelectionTo(setOf("/page/two"))
        assertEquals(setOf("/page/two"), vm.selectedPaths)
    }

    @Test
    fun emptyStorageFinishesWithEmptyLists() {
        val root = folder.newFolder("empty")
        val result = awaitDone(viewModel(root))
        assertEquals(root.absolutePath, result.root)
        assertTrue(result.files.isEmpty())
        assertTrue(result.large.isEmpty())
        assertTrue(result.duplicates.isEmpty())
        assertTrue(result.old.isEmpty())
        assertTrue(result.apks.isEmpty())
        assertTrue(result.folders.isEmpty())
        assertNotNull(result.insights)
    }

    @Test
    fun progressQueuedBehindAnInlineDoneDoesNotTurnItBackIntoScanning() {
        // A tiny scan can end before withContext(IO) suspends; Done is then set inline while the scan's last progress
        // still waits on the main looper. Rarely hit on a fast machine, often on two cores: repeat it.
        val root = folder.newFolder("tiny")
        repeat(200) { awaitDone(viewModel(root)) }
    }

    @Test
    fun scanFillsLargeDuplicatesOldApksAndEmptyFolders() {
        val root = folder.newFolder("full")
        seed(root)
        val result = awaitDone(viewModel(root))
        assertEquals(1, result.duplicates.size)
        assertEquals(setOf("copy-a.bin", "copy-b.bin"), result.duplicates[0].files.map { it.name }.toSet())
        assertTrue(result.large.any { it.name == "huge.bin" })
        assertTrue(result.apks.any { it.name == "setup.apk" })
        assertTrue(result.old.any { it.name == "ancient.txt" })
        assertTrue(result.emptyFolders.any { it.path.endsWith("/LeftoverEmpty") })
        assertTrue(result.files.any { it.name.startsWith("very-long-") })
        assertTrue(result.folders.any { it.path.endsWith("/Download") })
        val cleanup = result.insights!!.cleanup.toMap()
        assertTrue(cleanup.getValue("duplicates") > 0)
        assertTrue(cleanup.getValue("apks") > 0)
        assertTrue(cleanup.getValue("large") > 0)
        assertTrue(cleanup.getValue("old") > 0)
    }

    @Test
    @Suppress("DEPRECATION")
    fun onlySupersededInstallersOutsideTheBackupFolderCountAsSafe() {
        val root = folder.newFolder("installers")
        val pm = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        fun info(id: String, code: Int) = PackageInfo().apply {
            packageName = id
            versionCode = code
            applicationInfo = ApplicationInfo().apply { packageName = id }
        }
        pm.installPackage(info("org.example.installed", 10))
        fun apk(name: String, code: Int, id: String = "org.example.installed"): String {
            val file = File(root, name)
            file.parentFile!!.mkdirs()
            file.writeText(name)
            pm.setPackageArchiveInfo(file.path, info(id, code))
            return file.path
        }
        val same = apk("Download/same.apk", 10)
        val older = apk("Documents/older.APK", 9)
        apk("Download/update.apk", 11)
        apk("Download/missing.apk", 8, "org.example.missing")
        apk("Download/Ordo APKs/app/base.apk", 9)
        apk("download/ordo apks/saved.apk", 10)
        File(root, "broken.apk").writeText("broken")
        val result = awaitDone(viewModel(root))
        assertEquals(7, result.apks.size)
        assertEquals(setOf(same, older), result.installedApks)
        assertEquals(File(same).length() + File(older).length(), result.insights!!.cleanupTotal)
        assertEquals(result.apks.filterNot { it.path in result.installedApks }.sumOf { it.size },
            result.insights!!.cleanup.toMap()["apks"])
    }

    @Test
    fun progressIsPostedWhileScanning() {
        val root = folder.newFolder("progress")
        seed(root)
        val vm = viewModel(root)
        idleMainUntil { vm.state.value is AnalysisState.Scanning || vm.state.value is AnalysisState.Done }
        // Either still walking or already done on a fast disk; if scanning, progress exists.
        val early = vm.state.value
        if (early is AnalysisState.Scanning) {
            assertNotNull(early.progress)
        }
        val result = awaitDone(vm)
        assertTrue(result.files.isNotEmpty())
    }

    @Test
    fun rescanningAnotherRootCancelsThePreviousScan() {
        val first = folder.newFolder("first")
        seed(first)
        val second = folder.newFolder("second")
        File(second, "only.txt").writeText("x")
        val vm = viewModel(first)
        vm.scan(second)
        val result = awaitDone(vm)
        assertEquals(second.absolutePath, result.root)
        assertEquals(listOf("only.txt"), result.files.map { it.name })
        // scan() also writes EXTRA_ROOT into the SavedStateHandle for process death.
        assertEquals(second.absolutePath, vm.root.path)
        val restored = AnalysisViewModel(
            SavedStateHandle(mapOf(AnalysisActivity.EXTRA_ROOT to second.absolutePath))
        )
        assertEquals(second.absolutePath, awaitDone(restored).root)
    }

    @Test
    fun unreadableRootEndsAsFailed() {
        val missing = File(folder.root, "missing-volume")
        assertFalse(missing.exists())
        val vm = AnalysisViewModel(
            SavedStateHandle(mapOf(AnalysisActivity.EXTRA_ROOT to missing.absolutePath))
        )
        idleMainUntil { vm.state.value is AnalysisState.Failed || vm.state.value is AnalysisState.Done }
        assertTrue(vm.state.value is AnalysisState.Failed)
    }

    @Test
    fun removedDuplicateLeavesTheOtherRowUntilRescanWithoutCountingSavings() {
        val root = folder.newFolder("copies")
        seed(root)
        val vm = viewModel(root)
        val group = awaitDone(vm).duplicates.single()
        val keep = group.files.first()
        val remove = group.files.last()
        assertTrue(File(remove.path).delete())
        vm.removeDeleted(setOf(remove.path))
        idleMainUntil { (vm.state.value as AnalysisState.Done).result.files.none { it.path == remove.path } }
        val result = (vm.state.value as AnalysisState.Done).result
        assertEquals(listOf(keep), result.duplicates.single().files)
        assertEquals(0L, result.insights!!.cleanup.toMap().getValue("duplicates"))
        assertTrue(File(keep.path).exists())
        vm.selectedPaths += keep.path
        vm.scan(root)
        assertTrue(vm.selectedPaths.isEmpty())
        assertTrue(awaitDone(vm).duplicates.isEmpty())
    }

    @Test
    fun removeDeletedDropsPathsFromEveryList() {
        val root = folder.newFolder("remove")
        seed(root)
        val vm = viewModel(root)
        val result = awaitDone(vm)
        val apk = result.apks.single().path
        vm.selectedPaths += apk
        vm.pages += AnalysisPage.Cleanup("apks")
        vm.removeDeleted(setOf(apk))
        idleMainUntil {
            val done = vm.state.value as? AnalysisState.Done ?: return@idleMainUntil false
            done.result.apks.none { it.path == apk } && done.result.files.none { it.path == apk }
        }
        val updated = (vm.state.value as AnalysisState.Done).result
        assertTrue(apk !in vm.selectedPaths)
        assertTrue(updated.apks.isEmpty())
        assertTrue(updated.files.none { it.path == apk })
        // Pages are not cleared by removeDeleted.
        assertEquals(listOf(AnalysisPage.Cleanup("apks")), vm.pages)
    }

    @Test
    fun chartStateClearAndIsSet() {
        val chart = ChartState(kind = "video", drilled = true, tile = "/a")
        assertTrue(chart.isSet)
        chart.clear()
        assertFalse(chart.isSet)
        assertEquals(null, chart.kind)
        assertFalse(chart.drilled)
        assertEquals(null, chart.tile)
    }

    @Test
    fun createIntentCarriesRootAndOptionalPage() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val withPage = AnalysisActivity.createIntent(context, "/data/root", "duplicates")
        assertEquals("/data/root", withPage.getStringExtra(AnalysisActivity.EXTRA_ROOT))
        assertEquals("duplicates", withPage.getStringExtra(AnalysisActivity.EXTRA_PAGE))
        val overview = AnalysisActivity.createIntent(context, "/data/root")
        assertEquals(null, overview.getStringExtra(AnalysisActivity.EXTRA_PAGE))
    }
}
