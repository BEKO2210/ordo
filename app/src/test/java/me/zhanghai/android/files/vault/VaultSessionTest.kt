/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.system.ErrnoException
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import java.io.File
import java.io.FileNotFoundException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.compat.ProxyFileDescriptorCallbackCompat
import me.zhanghai.android.files.compat.openProxyFileDescriptorCompat
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 28])
class VaultSessionTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val callback = slot<ProxyFileDescriptorCallbackCompat>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        clearVault()
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(false)
        mockkStatic("me.zhanghai.android.files.compat.StorageManagerCompatKt")
        every {
            any<StorageManager>().openProxyFileDescriptorCompat(any(), capture(callback), any())
        } answers {
            val file = File(context.cacheDir, "proxy-test").apply { writeText("") }
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }

    @After
    fun tearDown() {
        VaultSession.lock()
        VaultProvider.revokeAll()
        unmockkStatic("me.zhanghai.android.files.compat.StorageManagerCompatKt")
        clearVault()
    }

    private fun assertRevokedWithoutReturningToTheVault(
        foreign: Boolean = false, revoke: (VaultViewModel) -> Unit
    ) {
        val entry = Vault.store.add("/storage/emulated/0/secret.txt", "secret".byteInputStream())
        val viewModel = VaultViewModel()
        viewModel.unlock()
        val provider = Robolectric.setupContentProvider(VaultProvider::class.java)
        viewModel.open(entry)
        val uri = viewModel.consumeOpenedFile()!!.first
        provider.openFile(uri, "r").use {
            val opened = callback.captured
            val bytes = ByteArray(6)
            assertEquals(6, opened.onRead(0, bytes.size, bytes))
            assertArrayEquals("secret".toByteArray(), bytes)
            viewModel.onViewerStarted(isForeign = foreign)
            viewModel.onStop()

            revoke(viewModel)

            assertThrows(ErrnoException::class.java) { opened.onRead(0, bytes.size, bytes) }
            assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
            assertEquals(0, provider.query(uri, null, null, null, null).use { it.count })
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(false)
            viewModel.unlock()
            viewModel.open(entry)
            assertThrows(ErrnoException::class.java) { opened.onRead(0, bytes.size, bytes) }
            opened.onRelease()
        }
        viewModel.lock()
    }

    @Test
    fun replacingASessionLocksTheOldWindowWithoutClosingTheNewOne() {
        val entry = Vault.store.add("/storage/emulated/0/secret.txt", "secret".byteInputStream())
        val first = VaultViewModel()
        first.unlock()
        idleMainUntil { first.items.value?.size == 1 }
        first.selectedIds.add(entry.id)
        val second = VaultViewModel()
        second.unlock()
        // The first window still has its old selection until the main thread handles the lock.
        first.delete(listOf(entry))
        assertTrue(first.selectedIds.contains(entry.id))
        idleMainUntil { first.isUnlocked.value == false && second.items.value?.size == 1 }
        assertTrue(first.items.value!!.isEmpty())
        assertTrue(first.selectedIds.isEmpty())
        assertTrue(VaultSession.isValid())
        second.lock()
        assertFalse(VaultSession.isValid())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
    }

    @Test
    fun aLockedViewerClosesEvenIfAnotherWindowImmediatelyUnlocks() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        VaultSession.unlock {}
        activity.closeOnVaultLock()
        VaultSession.lock()
        VaultSession.unlock {}
        idleMainUntil { activity.isFinishing }
        assertEquals(android.view.View.INVISIBLE, activity.window.decorView.visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun aForeignViewerLosesReadAccessAtTheDeadlineWithoutAnOnStart() {
        assertRevokedWithoutReturningToTheVault(foreign = true) {
            ShadowSystemClock.advanceBy(Duration.ofMinutes(2))
        }
    }

    @Test
    fun anInternalViewerCanStillReadAfterTwoMinutes() {
        val entry = Vault.store.add("/storage/emulated/0/secret.txt", "secret".byteInputStream())
        val viewModel = VaultViewModel()
        viewModel.unlock()
        val provider = Robolectric.setupContentProvider(VaultProvider::class.java)
        viewModel.open(entry)
        val uri = viewModel.consumeOpenedFile()!!.first
        provider.openFile(uri, "r").use {
            val opened = callback.captured
            viewModel.onViewerStarted()
            viewModel.onStop()
            ShadowSystemClock.advanceBy(Duration.ofMinutes(5))

            val bytes = ByteArray(6)
            assertEquals(6, opened.onRead(0, bytes.size, bytes))
            assertArrayEquals("secret".toByteArray(), bytes)
            assertTrue(VaultSession.isValid())
            opened.onRelease()
        }
        viewModel.lock()
    }

    @Test
    fun returningToTheVaultRevokesAnAlreadyOpenForeignDescriptor() {
        assertRevokedWithoutReturningToTheVault(foreign = true) { it.onStart() }
    }

    @Test
    fun anOpenViewerLosesReadAccessWhenTheDeviceLocksWithoutAnOnStart() {
        assertRevokedWithoutReturningToTheVault {
            shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(true)
        }
    }

    @Test(timeout = 30_000)
    fun screenOffRevokesTheSessionWithoutWaitingForAReadOrForTheFragment() {
        assertRevokedWithoutReturningToTheVault { viewModel ->
            val registered = CountDownLatch(1)
            VaultSession.closeLater { registered.countDown() }
            assertTrue(registered.await(10, TimeUnit.SECONDS))
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            idleMainUntil { viewModel.isUnlocked.value == false }
            assertFalse(VaultSession.isValid())
        }
    }

    @Test(timeout = 30_000)
    fun screenOffAlsoRevokesTheNextUnlockedSession() {
        repeat(2) {
            assertRevokedWithoutReturningToTheVault { viewModel ->
                val registered = CountDownLatch(1)
                VaultSession.closeLater { registered.countDown() }
                assertTrue(registered.await(10, TimeUnit.SECONDS))
                context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
                idleMainUntil { viewModel.isUnlocked.value == false }
                assertFalse(VaultSession.isValid())
            }
        }
    }
}
