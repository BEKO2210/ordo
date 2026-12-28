/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.coil

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import coil.ImageLoader
import coil.fetch.DrawableResult
import coil.request.Options
import coil.size.Size
import java.io.File
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The picture of a folder that stands for an app saved in several parts: the sign of its main part. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class SavedAppIconTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun setUp() {
        useRobolectricApplication()
        SyscallLog.reset()
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
    }

    @Test
    fun theFolderOfASavedAppGetsTheSignOfItsMainPart() {
        val context = RuntimeEnvironment.getApplication()
        val folder = temp.newFolder("Maps 1.2 (com.maps)")
        val base = File(folder, "base.apk").apply { writeText("apk") }
        shadowOf(context.packageManager).setPackageArchiveInfo(base.path, PackageInfo().apply {
            packageName = "com.maps"
            applicationInfo = ApplicationInfo().apply { packageName = "com.maps" }
        })
        val path = Paths.get(folder.path)
        val data = path to path.readAttributes(BasicFileAttributes::class.java)
        val fetcher = PathAttributesFetcher.Factory(context)
            .create(data, Options(context, size = Size(40, 40)), ImageLoader(context))
        val result = runBlocking { fetcher.fetch() }
        assertTrue("$result", result is DrawableResult)
    }

    @Test
    fun aFolderWithOnlySplitPartsDoesNotLoadBaseApk() {
        val context = RuntimeEnvironment.getApplication()
        val folder = temp.newFolder("Broken 1.0 (com.broken)")
        File(folder, "split_config.de.apk").writeText("split")
        val path = Paths.get(folder.path)
        val data = path to path.readAttributes(BasicFileAttributes::class.java)
        val fetcher = PathAttributesFetcher.Factory(context)
            .create(data, Options(context, size = Size(40, 40)), ImageLoader(context))
        assertNull(runBlocking { fetcher.fetch() })
    }
}
