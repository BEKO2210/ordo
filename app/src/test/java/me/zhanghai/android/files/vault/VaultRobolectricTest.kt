/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.database.Cursor
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.io.FileNotFoundException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.testing.FakeAndroidKeyStore
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock

/** Clears what earlier tests left in the vault, so every test starts with an empty one. */
internal fun clearVault() {
    awaitVaultSession()
    Vault.store.entries().forEach { Vault.store.delete(it) }
}

/**
 * Locking takes its screen-off receiver back on the session's own thread. Robolectric must not take the app away before
 * that: the thread died and every later vault test with it (CI, 31.12.2026).
 */
internal fun awaitVaultSession() {
    val done = CountDownLatch(1)
    VaultSession.closeLater { done.countDown() }
    check(done.await(10, TimeUnit.SECONDS)) { "The vault session is still busy" }
}

/** Where the store keeps its files: it is made once, so not in the data folder of the test that runs now. */
internal fun vaultDirectory(): File =
    VaultStore::class.java.getDeclaredField("directory").apply { isAccessible = true }.get(Vault.store) as File

/**
 * The vault with its real key handling (Tink's keyset, wrapped by an in-memory stand-in for the Android Keystore):
 * the view model's lock rules, the grants a viewer reads through, and the clean-up at start.
 */
@RunWith(RobolectricTestRunner::class)
class VaultRobolectricTest {
    private val content = Random(7).nextBytes(20_000)

    @Before
    fun setUp() {
        useRobolectricApplication()
        clearVault()
        VaultProvider.revokeAll()
        VaultSession.unlock {}
    }

    @After
    fun tearDown() {
        VaultSession.lock()
        VaultProvider.revokeAll()
        clearVault()
    }

    private fun add(name: String, addedAt: Long, bytes: ByteArray = content): VaultEntry =
        Vault.store.add("/storage/emulated/0/Download/$name", bytes.inputStream(), addedAt)

    private fun unlockedViewModel(expectedCount: Int): VaultViewModel =
        VaultViewModel().apply {
            unlock()
            idleMainUntil { isLoading.value == false && items.value?.size == expectedCount }
        }

    private fun provider(): VaultProvider = Robolectric.setupContentProvider(VaultProvider::class.java)

    private fun Cursor.rows(): Int = use { it.count }

    @Test
    fun storeEncryptsWithTheWrappedKeysetAndReadsBack() {
        val entry = add("a.bin", 5)
        assertArrayEquals(content, Vault.store.open(entry).use { it.readBytes() })
        // The keyset is wrapped by a key that lives only in the (here: stand-in) Android Keystore.
        assertTrue("ordo_vault" in FakeAndroidKeyStore.keys)
    }

    @Test
    fun lockedViewModelShowsAndLoadsNothing() {
        add("a.bin", 1)
        val viewModel = VaultViewModel()
        viewModel.reload()
        assertEquals(false, viewModel.isUnlocked.value)
        assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
        assertEquals(false, viewModel.isLoading.value)
        // Opening needs an unlocked vault.
        viewModel.open(Vault.store.entries().single())
        assertNull(viewModel.openedFile.value)
        // Locking a locked vault changes nothing.
        viewModel.lock()
        assertEquals(false, viewModel.isUnlocked.value)
    }

    @Test
    fun unlockListsTheFilesNewestFirst() {
        add("old.bin", 1)
        add("new.bin", 3)
        add("mid.bin", 2)
        val viewModel = unlockedViewModel(3)
        assertEquals(listOf("new.bin", "mid.bin", "old.bin"), viewModel.items.value!!.map { it.name })
        assertEquals(false, viewModel.hasError.value)
    }

    @Test
    fun lockForgetsTheListAndSelectionAndRevokesWhatAViewerHolds() {
        val entry = add("photo.jpg", 1)
        val viewModel = unlockedViewModel(1)
        viewModel.selectedIds += entry.id
        viewModel.open(viewModel.items.value!!.single())
        val (uri, opened) = viewModel.openedFile.value!!
        assertEquals(entry.id, opened.id)
        val provider = provider()
        assertEquals(1, provider.query(uri, null, null, null, null).rows())

        viewModel.lock()
        assertEquals(false, viewModel.isUnlocked.value)
        assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
        assertTrue(viewModel.selectedIds.isEmpty())
        assertEquals(0, provider.query(uri, null, null, null, null).rows())
        assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
    }

    @Test
    fun lockingEndsTheViewerSoLeavingAfterUnlockLocksAgain() {
        val entry = add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        val provider = provider()
        for (foreign in listOf(false, true)) {
            viewModel.unlock()
            viewModel.open(entry)
            val uri = viewModel.openedFile.value!!.first
            viewModel.onViewerStarted(isForeign = foreign)

            viewModel.lock()

            assertNull(viewModel.openedFile.value)
            assertNull(provider.getType(uri))
            viewModel.unlock()
            viewModel.onStop()
            assertEquals(false, viewModel.isUnlocked.value)
        }
        idleMainUntil { viewModel.isLoading.value == false }
    }

    @Test
    fun lockingCancelsTheForeignExpiryAndForgetsTheForeignView() {
        val entry = add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        viewModel.open(entry)
        viewModel.onViewerStarted(isForeign = true)
        viewModel.lock()
        viewModel.unlock()
        idleMainUntil { viewModel.isLoading.value == false }
        val fresh = VaultProvider.grant(entry)

        viewModel.endForeignView()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(VIEWER_TIMEOUT_MILLIS))

        assertEquals(true, viewModel.isUnlocked.value)
        assertEquals("text/plain", provider().getType(fresh))
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)
    }

    @Test
    fun theProviderRefusesAnExpiredForeignTokenBeforeTheMainQueueWakes() {
        val entry = add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        val provider = provider()
        var elapsed = SystemClock.elapsedRealtime()
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { elapsed }
            viewModel.open(entry)
            val uri = viewModel.consumeOpenedFile()!!.first
            viewModel.onViewerStarted(isForeign = true)
            viewModel.onStop()
            elapsed += VIEWER_TIMEOUT_MILLIS - 1
            assertEquals("text/plain", provider.getType(uri))
            elapsed++

            assertNull(provider.getType(uri))
            assertEquals(0, provider.query(uri, null, null, null, null).rows())
            val failure = assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
            assertEquals("Not granted", failure.message)
            assertEquals(true, viewModel.isUnlocked.value)
            viewModel.onStart()
            assertEquals(false, viewModel.isUnlocked.value)
        } finally {
            viewModel.lock()
            unmockkStatic(SystemClock::class)
        }
    }

    @Test
    fun lockingWhileLoadingKeepsTheListEmpty() {
        add("a.bin", 1)
        val viewModel = VaultViewModel()
        viewModel.unlock()
        viewModel.lock()
        idleMainUntil { viewModel.isLoading.value == false }
        assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
    }

    @Test
    fun leavingTheScreenLocksUnlessAViewerIsOnTop() {
        val entry = add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)

        viewModel.unlock()
        viewModel.open(entry)
        assertNotNull(viewModel.consumeOpenedFile())
        assertNull(viewModel.openedFile.value)
        // The viewer covers the screen only after it actually started.
        viewModel.onViewerStarted()
        viewModel.onStop()
        assertEquals(true, viewModel.isUnlocked.value)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(119))
        viewModel.onStart()
        assertEquals(true, viewModel.isUnlocked.value)
        // Back on the vault screen, leaving it locks again.
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)
    }

    /** The phone may be put away with the other app still open: it must not read on for as long as Ordo lives. */
    @Test
    fun anotherAppsViewerLosesTheVaultAfterTheTimeoutEvenIfNobodyComesBack() {
        add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        viewModel.onViewerStarted(isForeign = true)
        viewModel.onStop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(119))
        assertEquals(true, viewModel.isUnlocked.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(false, viewModel.isUnlocked.value)

        // Back from it, it has lost the file at once, also when something of Ordo's own is opened next.
        viewModel.unlock()
        val granted = VaultProvider.grant(Vault.store.entries().single())
        fun type() = org.robolectric.RuntimeEnvironment.getApplication().contentResolver.getType(granted)
        assertEquals("text/plain", type())
        viewModel.onViewerStarted(isForeign = true)
        viewModel.onStop()
        viewModel.onStart()
        assertNull(type())

        // Side by side on a split screen neither stops.
        val beside = VaultProvider.grant(Vault.store.entries().single())
        viewModel.onViewerStarted(isForeign = true)
        viewModel.open(Vault.store.entries().single())
        assertNull(org.robolectric.RuntimeEnvironment.getApplication().contentResolver.getType(beside))
        viewModel.consumeOpenedFile()
        // No viewer came up for it: leaving locks.
        viewModel.onStop()
        assertEquals(false, viewModel.isUnlocked.value)
        viewModel.unlock()

        // Ordo's own player shows a film for hours.
        viewModel.onStart()
        viewModel.onViewerStarted()
        viewModel.onStop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        assertEquals(true, viewModel.isUnlocked.value)
    }

    @Test
    fun comingBackFromAViewerAfterTheTimeoutLocks() {
        add("a.txt", 1)
        val viewModel = unlockedViewModel(1)
        viewModel.onViewerStarted()
        viewModel.onStop()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2).plusSeconds(1))
        viewModel.onStart()
        assertEquals(false, viewModel.isUnlocked.value)
        // A start without a viewer before changes nothing.
        viewModel.unlock()
        viewModel.onStart()
        assertEquals(true, viewModel.isUnlocked.value)
    }

    @Test
    fun deleteRemovesTheFilesFromTheStoreAndTheList() {
        val gone = add("gone.bin", 1)
        add("kept.bin", 2)
        val viewModel = unlockedViewModel(2)
        viewModel.selectedIds += gone.id
        viewModel.delete(listOf(viewModel.items.value!!.single { it.id == gone.id }))
        // The list loses it at once, the disk a moment later.
        assertEquals(listOf("kept.bin"), viewModel.items.value!!.map { it.name })
        idleMainUntil { Vault.store.entries().size == 1 }
        assertEquals(listOf("kept.bin"), Vault.store.entries().map { it.name })
        assertTrue(viewModel.selectedIds.isEmpty())
    }

    @Test
    fun deleteClearsTheSelectionBeforeASlowDeleteFinishes() {
        val gone = add("gone.bin", 1)
        val kept = add("kept.bin", 2)
        val viewModel = unlockedViewModel(2)
        viewModel.isSelecting = true
        viewModel.selectedIds += gone.id
        val store = Vault.store
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        mockkObject(store)
        every { store.delete(any()) } answers {
            started.countDown()
            release.await()
            true
        }
        try {
            viewModel.delete(listOf(gone))
            assertTrue(started.await(10, TimeUnit.SECONDS))
            assertTrue(viewModel.selectedIds.isEmpty())
            assertTrue(viewModel.isSelecting)
            assertEquals(listOf(kept.id), viewModel.items.value!!.map { it.id })
        } finally {
            release.countDown()
            unmockkObject(store)
        }
        idleMainUntil { viewModel.isLoading.value == false && viewModel.items.value?.size == 2 }
    }

    @Test(timeout = 30_000)
    fun aSlowerEarlierLoadDoesNotPutBackFilesThatAreGone() {
        val entry = add("a.bin", 1)
        val store = Vault.store
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        mockkObject(store)
        try {
            // The first load is still decrypting while the file is restored and a second load ends first.
            every { store.entries() } answers {
                if (calls.getAndIncrement() == 0) {
                    started.countDown()
                    listOf(entry).also { release.await() }
                } else {
                    emptyList()
                }
            }
            val viewModel = VaultViewModel()
            viewModel.unlock()
            // Only once the first load is reading; cancelled before that, it would never read at all.
            assertTrue(started.await(10, TimeUnit.SECONDS))
            viewModel.reload()
            idleMainUntil { viewModel.isLoading.value == false }
            assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
            release.countDown()
            Thread.sleep(200)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
        } finally {
            release.countDown()
            unmockkObject(store)
        }
    }

    @Test
    fun clearedViewModelRevokesGrants() {
        val entry = add("a.pdf", 1)
        val store = ViewModelStore()
        val viewModel = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[VaultViewModel::class.java]
        viewModel.unlock()
        idleMainUntil { viewModel.items.value?.size == 1 }
        viewModel.open(entry)
        val uri = viewModel.openedFile.value!!.first
        val provider = provider()
        assertEquals(1, provider.query(uri, null, null, null, null).rows())
        store.clear()
        assertEquals(0, provider.query(uri, null, null, null, null).rows())
    }

    @Test
    fun providerDescribesOnlyGrantedEntries() {
        val entry = add("Urlaub.jpg", 1)
        val provider = provider()
        val uri = VaultProvider.grant(entry)
        assertEquals("content", uri.scheme)
        assertEquals("${application.packageName}.vault", uri.authority)
        // The token is neither the name nor the id.
        assertFalse(uri.toString().contains("Urlaub") || uri.toString().contains(entry.id))
        assertEquals("image/jpeg", provider.getType(uri))
        provider.query(uri, null, null, null, null).use {
            assertTrue(it.moveToFirst())
            assertEquals("Urlaub.jpg", it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
            assertEquals(content.size.toLong(), it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE)))
        }
        provider.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, "_data"), null, null, null).use {
            assertTrue(it.moveToFirst())
            assertTrue(it.isNull(1))
        }
        // Each grant gets its own token.
        assertFalse(VaultProvider.grant(entry) == uri)

        val forged = Uri.parse("content://${application.packageName}.vault/${entry.id}")
        assertNull(provider.getType(forged))
        assertEquals(0, provider.query(forged, null, null, null, null).rows())
        assertThrows(FileNotFoundException::class.java) { provider.openFile(forged, "r") }
    }

    @Test
    fun providerIsReadOnly() {
        val entry = add("a.txt", 1)
        val provider = provider()
        val uri = VaultProvider.grant(entry)
        for (mode in listOf("w", "rw", "wt")) {
            assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, mode) }
        }
        assertNull(provider.insert(uri, null))
        assertEquals(0, provider.delete(uri, null, null))
        assertEquals(0, provider.update(uri, null, null, null))
        // Nothing was changed by the attempts.
        assertArrayEquals(content, Vault.store.open(entry).use { it.readBytes() })
    }

    @Test
    fun openFileFailsCleanlyWhenNoDescriptorCanBeMade() {
        // Robolectric has no app FUSE bridge: the decrypting channel must be released, not leaked open.
        val entry = add("a.txt", 1)
        val provider = provider()
        assertThrows(FileNotFoundException::class.java) { provider.openFile(VaultProvider.grant(entry), "r") }
    }

    @Test
    fun readAtReturnsTheExactBytesAndFewerOnlyAtTheEnd() {
        val entry = add("a.bin", 1)
        Vault.store.openSeekable(entry.id).use { channel ->
            val data = ByteArray(4096)
            assertEquals(4096, VaultProvider.readAt(channel, 5000, data, 4096))
            assertArrayEquals(content.copyOfRange(5000, 9096), data)
            assertEquals(100, VaultProvider.readAt(channel, content.size - 100L, data, 4096))
            assertArrayEquals(content.copyOfRange(content.size - 100, content.size), data.copyOf(100))
            assertEquals(0, VaultProvider.readAt(channel, content.size.toLong(), data, 4096))
            assertEquals(content.size.toLong(), channel.size())
        }
    }

    @Test
    fun entriesIfCreatedDoesNotCreateAVault() {
        val directory = File(application.noBackupFilesDir, "vault")
        directory.deleteRecursively()
        assertEquals(emptyList<VaultEntry>(), Vault.entriesIfCreated())
        assertFalse(directory.exists())
        add("a.bin", 1)
        directory.mkdirs()
        assertEquals(listOf("a.bin"), Vault.entriesIfCreated().map { it.name })
    }

    @Test
    fun cleanUpRemovesOpenedCopiesAndOldLeftoversButNoEntry() {
        val opened = File(application.cacheDir, "vault-open/photo.jpg").apply { parentFile!!.mkdirs() }
        opened.writeText("plaintext from an old version")
        val entry = add("kept.bin", 1)
        val storeDirectory = VaultStore::class.java.getDeclaredField("directory")
            .apply { isAccessible = true }.get(Vault.store) as File
        val dayAgo = System.currentTimeMillis() - VaultStore.LEFTOVER_AGE_MILLIS - 60_000
        val oldTemp = File(storeDirectory, "1-abc.tmp").apply { writeText("x"); setLastModified(dayAgo) }
        val oldInfo = File(storeDirectory, "2-abc.info").apply { writeText("x"); setLastModified(dayAgo) }
        val freshTemp = File(storeDirectory, "3-abc.tmp").apply { writeText("x") }
        File(application.noBackupFilesDir, "vault").mkdirs()

        Vault.cleanUp()

        assertFalse(opened.exists())
        assertFalse(oldTemp.exists())
        assertFalse(oldInfo.exists())
        // An add may still be writing this one.
        assertTrue(freshTemp.exists())
        assertArrayEquals(content, Vault.store.open(entry).use { it.readBytes() })
        freshTemp.delete()
    }

    @Test
    fun cleanUpWithoutAVaultOnlyRemovesOpenedCopies() {
        File(application.noBackupFilesDir, "vault").deleteRecursively()
        val opened = File(application.cacheDir, "vault-open/a").apply { parentFile!!.mkdirs(); writeText("x") }
        Vault.cleanUp()
        assertFalse(opened.exists())
        assertFalse(File(application.noBackupFilesDir, "vault").exists())
    }

    // Android reports every failed open (too many open files, for one) as a missing file: a keyset that is there but
    // cannot be read now must never be replaced, or no file in the vault opens again.
    @Test
    fun aKeysetThatCannotBeReadNowIsNeverReplaced() {
        val load = Vault::class.java.getDeclaredMethod("loadOrCreateAead").apply { isAccessible = true }
        load.invoke(Vault)
        val keyset = File(application.noBackupFilesDir, "vault.keyset")
        val before = keyset.readBytes()
        keyset.setReadable(false)
        try {
            assumeFalse(keyset.canRead())
            val failure = assertThrows(java.lang.reflect.InvocationTargetException::class.java) { load.invoke(Vault) }
            assertTrue("${failure.cause}", failure.cause is FileNotFoundException)
        } finally {
            keyset.setReadable(true)
        }
        assertArrayEquals(before, keyset.readBytes())
    }

    // A keyset on disk whose Keystore key is gone (reinstall with restored files, keystore reset): a clear exception
    // the screen can explain, never a new key that would silently make every old file unreadable.
    @Test
    fun missingKeystoreKeyIsReportedAsLostKeyAndNeverReplaced() {
        val load = Vault::class.java.getDeclaredMethod("loadOrCreateAead").apply { isAccessible = true }
        // A keyset must be on disk first: without one the vault is new and may create its key.
        load.invoke(Vault)
        assertTrue(File(application.noBackupFilesDir, "vault.keyset").exists())
        val key = FakeAndroidKeyStore.keys.remove("ordo_vault")!!
        try {
            val failure = assertThrows(java.lang.reflect.InvocationTargetException::class.java) { load.invoke(Vault) }
            assertTrue(failure.cause is VaultKeyLostException)
            assertFalse("ordo_vault" in FakeAndroidKeyStore.keys)
        } finally {
            FakeAndroidKeyStore.keys["ordo_vault"] = key
        }
    }
}
