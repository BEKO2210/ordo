/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import java.io.File
import java.time.Duration
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.testing.FakeAndroidKeyStore
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

/** consumeOpenedFile must not mark a viewer as started; only a real start keeps the vault unlocked. */
@RunWith(RobolectricTestRunner::class)
class VaultOpenUnlockTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        FakeAndroidKeyStore.install()
        File(application.noBackupFilesDir, "vault").deleteRecursively()
    }

    @After
    fun tearDown() {
        File(application.noBackupFilesDir, "vault").deleteRecursively()
    }

    @Test
    fun consumeOpenedFileAloneDoesNotKeepTheVaultUnlockedOnStop() {
        val entry = Vault.store.add("/storage/emulated/0/odd.xyz", "x".byteInputStream())
        val viewModel = VaultViewModel()
        viewModel.unlock()
        viewModel.open(entry)
        assertNotNull(viewModel.consumeOpenedFile())
        // No onViewerStarted: leaving the screen must lock.
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)
    }

    @Test
    fun onViewerStartedKeepsTheVaultUnlockedWithinTheTimeout() {
        val entry = Vault.store.add("/storage/emulated/0/note.txt", "x".byteInputStream())
        val viewModel = VaultViewModel()
        viewModel.unlock()
        viewModel.open(entry)
        assertNotNull(viewModel.consumeOpenedFile())
        viewModel.onViewerStarted()
        viewModel.onStop()
        assertEquals(true, viewModel.isUnlocked.value)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(119))
        viewModel.onStart()
        assertEquals(true, viewModel.isUnlocked.value)
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)
        assertNull(viewModel.openedFile.value)
    }
}
