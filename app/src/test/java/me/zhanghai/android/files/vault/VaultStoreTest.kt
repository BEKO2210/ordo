/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.random.Random
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VaultStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun newAead(): StreamingAead {
        StreamingAeadConfig.register()
        return KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_4KB)
            .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
    }

    private fun newStore(aead: StreamingAead = newAead()) = VaultStore(folder.root, aead)

    // Larger than one segment, so segment boundaries are covered.
    private val content = Random(1).nextBytes(10_000)

    @Test
    fun add_roundTrip() {
        val store = newStore()
        val entry = store.add("/storage/emulated/0/DCIM/Urlaub ä.jpg", content.inputStream(), 42)
        assertEquals("Urlaub ä.jpg", entry.name)
        assertEquals(10_000, entry.size)
        val listed = store.entries().single()
        assertEquals(entry.id, listed.id)
        assertEquals("/storage/emulated/0/DCIM/Urlaub ä.jpg", listed.originalPath)
        assertEquals(10_000, listed.size)
        assertEquals(42, listed.addedAt)
        assertArrayEquals(content, store.open(listed).use { it.readBytes() })
    }

    @Test
    fun entries_newestFirst() {
        val store = newStore()
        listOf(2L, 3L, 1L).forEach { store.add("/a/$it.bin", content.inputStream(), it) }
        assertEquals(listOf(3L, 2L, 1L), store.entries().map { it.addedAt })
    }

    @Test
    fun kept_comesBackWithTheEntryAndIsGoneWithItsInfo() {
        val store = newStore()
        val kept = mapOf("note" to "Oma, 80. Geburtstag", "color" to "3")
        val entry = store.add("/a/b.bin", content.inputStream(), kept = kept)
        assertEquals(kept, store.kept(store.entries().single()))
        assertEquals("/a/b.bin", store.entries().single().originalPath)
        folder.root.resolve(entry.id + VaultStore.INFO_SUFFIX).writeText("damaged")
        assertEquals(emptyMap<String, String>(), store.kept(store.recover(entry.id, "/a", "Recovered")))
    }

    @Test
    fun add_makesItsFolderAndFailsWithoutOne() {
        val store = VaultStore(File(folder.root, "new/vault"), newAead())
        store.add("/a/b.bin", content.inputStream())
        assertEquals(1, store.entries().size)
        val blocked = VaultStore(folder.newFile("file"), newAead())
        assertThrows(IOException::class.java) { blocked.add("/a/b.bin", content.inputStream()) }
    }

    /** The original is deleted right after: by then the finished name must have been sent to the disk. */
    @Test
    fun add_syncsTheFolderOnceTheContentHasItsName() {
        mockkObject(LinuxCopyMove)
        try {
            var synced: File? = null
            every { LinuxCopyMove.syncDirectoryOf(any()) } answers {
                synced = File(firstArg<String>())
                assertTrue(synced!!.isFile)
            }
            val entry = newStore().add("/a/b.bin", content.inputStream())
            assertEquals(File(folder.root, entry.id), synced)
        } finally {
            unmockkObject(LinuxCopyMove)
        }
    }

    @Test
    fun add_storesNoPlaintext() {
        val store = newStore()
        val entry = store.add("/storage/emulated/0/geheim.txt", "streng geheim".repeat(50).byteInputStream())
        val stored = folder.root.listFiles()!!.joinToString("") { it.readBytes().toString(Charsets.ISO_8859_1) }
        assertFalse(stored.contains("geheim"))
        assertEquals(setOf(entry.id, entry.id + VaultStore.INFO_SUFFIX), folder.root.list()!!.toSet())
    }

    // What VaultProvider hands a viewer: random access decrypted in memory, nothing written next to the vault.
    @Test
    fun openSeekable_readsAnywhereWithoutWritingPlaintext() {
        val store = newStore()
        val entry = store.add("/storage/emulated/0/DCIM/a.jpg", content.inputStream())
        val before = folder.root.list()!!.toSet()
        store.openSeekable(entry.id).use { channel ->
            assertEquals(10_000, channel.size())
            val data = ByteArray(2_000)
            // Across a segment boundary, and cut short at the end of the file.
            assertEquals(1_000, VaultProvider.readAt(channel, 9_000, data, 2_000))
            assertArrayEquals(content.copyOfRange(9_000, 10_000), data.copyOf(1_000))
            assertEquals(100, VaultProvider.readAt(channel, 4_050, data, 100))
            assertArrayEquals(content.copyOfRange(4_050, 4_150), data.copyOf(100))
        }
        assertEquals(before, folder.root.list()!!.toSet())
    }

    @Test
    fun open_rejectsTamperedContent() {
        val store = newStore()
        val entry = store.add("/a/b.bin", content.inputStream())
        val file = File(folder.root, entry.id)
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        file.writeBytes(bytes)
        assertThrows(IOException::class.java) { store.open(entry).use { it.readBytes() } }
    }

    @Test
    fun open_rejectsTruncatedContent() {
        val store = newStore()
        val entry = store.add("/a/b.bin", content.inputStream())
        val file = File(folder.root, entry.id)
        file.writeBytes(file.readBytes().copyOf(5_000))
        assertThrows(IOException::class.java) { store.open(entry).use { it.readBytes() } }
    }

    @Test
    fun open_rejectsSwappedFiles() {
        val store = newStore()
        val first = store.add("/a/first.bin", content.inputStream())
        val second = store.add("/a/second.bin", ByteArray(100).inputStream())
        File(folder.root, second.id).copyTo(File(folder.root, first.id), true)
        assertThrows(IOException::class.java) { store.open(first).use { it.readBytes() } }
    }

    @Test
    fun entries_skipsForeignKey() {
        newStore().add("/a/b.bin", content.inputStream())
        assertTrue(newStore().entries().isEmpty())
    }

    @Test
    fun entries_namesDamagedOnesOnly() {
        val store = newStore()
        val good = store.add("/a/good.bin", content.inputStream())
        val damaged = store.add("/a/damaged.bin", content.inputStream())
        val unreadableIds = mutableListOf<String>()
        assertEquals(2, store.entries(unreadableIds).size)
        assertTrue(unreadableIds.isEmpty())
        folder.root.resolve(damaged.id + ".info").writeText("damaged")
        folder.root.resolve("running.tmp").writeText("an add that is still running")
        assertEquals(listOf(good.id), store.entries(unreadableIds).map { it.id })
        assertEquals(listOf(damaged.id), unreadableIds)
    }

    // #480: a damaged info file took the whole entry off the vault screen, though its content still opens.
    @Test
    fun recover_bringsBackAllButNameAndFolder() {
        val store = newStore()
        val photo = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + content
        val damaged = store.add("/storage/emulated/0/DCIM/Urlaub.jpg", photo.inputStream(), 42)
        folder.root.resolve(damaged.id + ".info").writeText("damaged")
        val recovered = store.recover(damaged.id, "/storage/emulated/0/Download", "Recovered file")
        assertEquals(VaultEntry.Damage.INFO, recovered.damage)
        assertEquals("/storage/emulated/0/Download/Recovered file.jpg", recovered.originalPath)
        assertEquals(photo.size.toLong(), recovered.size)
        assertEquals(42, recovered.addedAt)
        assertArrayEquals(photo, store.open(recovered).use { it.readBytes() })
        assertTrue(store.delete(recovered))
        assertEquals(0, folder.root.list()!!.size)
    }

    @Test
    fun recover_saysWhenTheContentIsGoneToo() {
        val store = newStore()
        val damaged = store.add("/a/damaged.bin", content.inputStream(), 42)
        folder.root.resolve(damaged.id + ".info").delete()
        folder.root.resolve(damaged.id).writeBytes(ByteArray(500))
        val recovered = store.recover(damaged.id, "/storage/emulated/0/Download", "Recovered file")
        assertEquals(VaultEntry.Damage.CONTENT, recovered.damage)
        assertEquals("Recovered file", recovered.name)
        assertEquals(500, recovered.size)
    }

    @Test
    fun sniffExtension_knowsCommonFilesByTheirFirstBytes() {
        fun head(text: String, at: Int = 0) = ByteArray(at) + text.toByteArray(Charsets.ISO_8859_1)
        assertEquals("jpg", sniffExtension(head("\u00FF\u00D8\u00FF\u00E0")))
        assertEquals("png", sniffExtension(head("\u0089PNG\r\n")))
        assertEquals("pdf", sniffExtension(head("%PDF-1.7")))
        assertEquals("mp4", sniffExtension(head("ftypisom", 4)))
        assertEquals("heic", sniffExtension(head("ftypheic", 4)))
        assertEquals("mov", sniffExtension(head("ftypqt  ", 4)))
        assertEquals("webp", sniffExtension(head("RIFF") + head("WEBP", 4)))
        assertEquals("zip", sniffExtension(head("PK\u0003\u0004")))
        assertEquals("mp3", sniffExtension(head("ID3\u0004")))
        assertEquals(null, sniffExtension(head("Dear diary")))
        assertEquals("wav", sniffExtension(head("RIFF") + head("WAVE", 4)))
        assertEquals(null, sniffExtension(head("RIFF") + head("AVI ", 4)))
        assertEquals("m4a", sniffExtension(head("ftypM4A ", 4)))
        assertEquals("avif", sniffExtension(head("ftypavif", 4)))
        // Too short to tell: no ending, and no read past the end.
        assertEquals(null, sniffExtension(head("RIFF")))
        assertEquals(null, sniffExtension(ByteArray(0)))
    }

    @Test
    fun add_cleansUpWhenInterrupted() {
        val store = newStore()
        Thread.currentThread().interrupt()
        assertThrows(InterruptedIOException::class.java) { store.add("/a/b.bin", content.inputStream()) }
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test
    fun delete_removesEntry() {
        val store = newStore()
        val entry = store.add("/a/b.bin", content.inputStream())
        assertTrue(store.delete(entry))
        assertTrue(store.entries().isEmpty())
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test
    fun delete_saysWhetherTheContentIsGone() {
        val store = newStore()
        val entry = store.add("/a/b.bin", content.inputStream())
        folder.root.setWritable(false)
        try {
            assumeFalse(folder.root.canWrite())
            assertFalse(store.delete(entry))
            assertEquals(listOf(entry.id), store.entries().map { it.id })
        } finally {
            folder.root.setWritable(true)
        }
        assertTrue(store.delete(entry))
        // Deleted by another job already: gone is gone.
        assertTrue(store.delete(entry))
    }

    @Test
    fun purgeLeftovers_keepsEntriesAndRunningAdds() {
        val store = newStore()
        val entry = store.add("/a/b.bin", content.inputStream())
        val oldTemp = File(folder.root, "1-old" + VaultStore.TEMP_SUFFIX).apply { writeText("x") }
        val oldInfo = File(folder.root, "1-old" + VaultStore.INFO_SUFFIX).apply { writeText("x") }
        val now = System.currentTimeMillis()
        store.purgeLeftovers(now)
        assertTrue(oldTemp.exists() && oldInfo.exists())
        store.purgeLeftovers(now + VaultStore.LEFTOVER_AGE_MILLIS + 60_000)
        assertFalse(oldTemp.exists() || oldInfo.exists())
        assertEquals(entry.id, store.entries().single().id)
    }
}
