/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.os.Parcel
import androidx.core.content.edit
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.client.PublicKeyAuthentication
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.webdav.client.AccessTokenAuthentication
import me.zhanghai.android.files.provider.webdav.client.Authority as WebDavAuthority
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol
import me.zhanghai.android.files.storage.FileSystemRoot
import me.zhanghai.android.files.storage.FtpServer
import me.zhanghai.android.files.storage.SftpServer
import me.zhanghai.android.files.storage.SmbServer
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.WebDavServer
import me.zhanghai.android.files.testing.FakeAndroidKeyStore
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.asBase64
import me.zhanghai.android.files.util.toBase64
import me.zhanghai.android.files.util.toByteArray
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import me.zhanghai.android.files.storage.withSecretOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Passwords, keys and tokens of saved servers are stored encrypted, and losing the key never loses a server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StoragesSettingTest {
    private val ftp = FtpServer(
        1, "FTP", FtpAuthority(FtpProtocol.FTP, "ftp.example", 21, "u", Mode.PASSIVE, "UTF-8"), "geheim-ftp", "a"
    )
    private val smb = SmbServer(2, "SMB", SmbAuthority("smb.example", 445, "u", null), "geheim-smb", "b")
    private val sftp = SftpServer(
        3, "SFTP", SftpAuthority("sftp.example", 22, "u"), PublicKeyAuthentication("geheim-key", "geheim-pass"), "c"
    )
    private val webDav = WebDavServer(
        4, "DAV", WebDavAuthority(WebDavProtocol.DAVS, "dav.example", 443, "u"), AccessTokenAuthentication("geheim-token"), "d"
    )
    private val all = listOf(FileSystemRoot(null, true), ftp, smb, sftp, webDav)

    @Before
    fun setUp() = useRobolectricApplication()

    @After
    fun tearDown() {
        Settings.STORAGES.putValue(emptyList())
        idleMainUntil { Settings.STORAGES.valueCompat.isEmpty() }
    }

    private fun secrets(storages: List<Storage>) = storages.map {
        when (it) {
            is FtpServer -> it.password
            is SmbServer -> it.password
            is SftpServer -> it.authentication.toString()
            is WebDavServer -> it.authentication.toString()
            else -> null
        }
    }

    // Everything the preferences hold, decoded; parcels store text as UTF-16.
    private fun stored(): String = Settings.STORAGES.awaitStored().let { defaultSharedPreferences }.all.filterKeys { it.startsWith("key_storages") }.values
        .joinToString("") {
            val bytes = (it as String).asBase64().toByteArray()
            bytes.toString(Charsets.UTF_16LE) + bytes.drop(1).toByteArray().toString(Charsets.UTF_16LE) +
                bytes.toString(Charsets.ISO_8859_1)
        }

    /** What a new process reads. */
    private fun reload(): List<Storage> = Settings.STORAGES.awaitStored().let { StoragesSettingLiveData(emptyList()) }.loaded()

    private fun parcel(value: Any): String = Parcel.obtain().let { parcel ->
        parcel.writeValue(value)
        parcel.marshall().toBase64().value.also { parcel.recycle() }
    }

    @Test
    fun encryptionFailureCannotReplaceSavedSecretsWithAReadableParcel() {
        Settings.STORAGES.putValue(all)
        Settings.STORAGES.awaitStored()
        val original = defaultSharedPreferences.getString("key_storages_secrets", null)
        assertNotNull(original)
        val old = FakeAndroidKeyStore.keys.put("ordo_storages", javax.crypto.spec.SecretKeySpec(ByteArray(7), "AES"))!!
        try {
            val renamed = FtpServer(1, "Renamed", ftp.authority, "new-secret", "changed")
            Settings.STORAGES.putValue(listOf(renamed, webDav))
            val disk = stored()
            assertFalse("geheim" in disk)
            assertFalse("new-secret" in disk)
            assertTrue("Renamed" in disk)
            assertEquals(original, defaultSharedPreferences.getString("key_storages_secrets", null))
        } finally {
            FakeAndroidKeyStore.keys["ordo_storages"] = old
        }
        val restored = reload()
        assertEquals(listOf(ftp.id, webDav.id), restored.map { it.id })
        assertEquals("changed", (restored.first() as FtpServer).relativePath)
        assertEquals(secrets(listOf(ftp, webDav)), secrets(restored))
    }

    @Test
    fun aFirstServerCanBeSavedWithoutExposingItsPasswordWhenEncryptionFails() {
        Settings.STORAGES.putValue(emptyList())
        Settings.STORAGES.awaitStored()
        val keys = FakeAndroidKeyStore.keys
        val old = keys.put("ordo_storages", javax.crypto.spec.SecretKeySpec(ByteArray(7), "AES"))
        try {
            Settings.STORAGES.putValue(listOf(ftp))
            assertFalse("geheim" in stored())
            val saved = reload().single() as FtpServer
            assertEquals(ftp.authority, saved.authority)
            assertEquals("", saved.password)
            idleMain()
            assertTrue(org.robolectric.shadows.ShadowToast.shownToastCount() > 0)
        } finally {
            if (old == null) keys.remove("ordo_storages") else keys["ordo_storages"] = old
        }
    }

    @Test
    fun failedBackgroundMigrationKeepsTheOnlyReadableCopyWithoutAToast() {
        Settings.STORAGES.awaitStored()
        defaultSharedPreferences.edit {
            remove("key_storages_secrets")
            remove("key_storages_secrets_unread")
            putString("key_storages", parcel(all))
        }
        val storages = StoragesSettingLiveData(emptyList())
        val keys = FakeAndroidKeyStore.keys
        val old = keys.put("ordo_storages", javax.crypto.spec.SecretKeySpec(ByteArray(7), "AES"))
        try {
            val before = org.robolectric.shadows.ShadowToast.shownToastCount()
            storages.encryptOldPasswords()
            storages.awaitStored()
            idleMain()
            assertEquals(before, org.robolectric.shadows.ShadowToast.shownToastCount())
            assertEquals(secrets(all), secrets(reload()))
            storages.putValue(listOf(FtpServer(1, "FTP", ftp.authority, "new-secret", "a")))
            storages.awaitStored()
            assertFalse("new-secret" in stored())
            assertEquals(secrets(all), secrets(reload()))
        } finally {
            if (old == null) keys.remove("ordo_storages") else keys["ordo_storages"] = old
        }
    }

    @Test
    fun everySecretComesBackAndNoneIsReadableOnDisk() {
        Settings.STORAGES.putValue(all)
        assertEquals(secrets(all), secrets(reload()))
        assertEquals(all.map { it.id }, reload().map { it.id })
        val stored = stored()
        assertTrue("ftp.example" in stored)
        assertFalse("geheim" in stored)
    }

    @Test
    fun aLostKeyLosesPasswordsButNoServer() {
        Settings.STORAGES.putValue(all)
        Settings.STORAGES.awaitStored()
        FakeAndroidKeyStore.keys.remove("ordo_storages")
        val storages = reload()
        assertEquals(all.map { it.id }, storages.map { it.id })
        assertEquals("", (storages[1] as FtpServer).password)
        assertEquals("a", (storages[1] as FtpServer).relativePath)
        // Typed in again, everything works with a new key.
        Settings.STORAGES.putValue(all)
        assertEquals(secrets(all), secrets(reload()))
    }

    @Test
    fun passwordsOfAnOlderVersionAreReadAndThenEncrypted() {
        defaultSharedPreferences.edit {
            remove("key_storages_secrets")
            putString("key_storages", parcel(all))
        }
        assertTrue("geheim" in stored())
        val storages = StoragesSettingLiveData(emptyList())
        assertEquals(secrets(all), secrets(storages.loaded()))
        storages.encryptOldPasswords()
        storages.awaitStored()
        assertFalse("geheim" in stored())
        assertEquals(secrets(all), secrets(reload()))
    }

    /** The list is on screen at once, the passwords follow; a change made before they are there keeps them all. */
    @Test
    fun passwordsFollowWithoutHoldingUpTheList() {
        Settings.STORAGES.putValue(all)
        Settings.STORAGES.awaitStored()
        val storages = StoragesSettingLiveData(emptyList())
        assertEquals(all.map { it.id }, storages.valueCompat.map { it.id })
        idleMainUntil { secrets(storages.valueCompat) == secrets(all) }

        val changed = StoragesSettingLiveData(emptyList())
        changed.putValue(changed.loaded().filter { it.id != 1L })
        changed.awaitStored()
        assertEquals(secrets(all - ftp), secrets(reload()))
    }

    /** Only the encrypted part changes then; the list on screen must still learn of it. */
    @Test
    fun aChangedPasswordIsNoticed() {
        Settings.STORAGES.putValue(listOf(ftp))
        idleMainUntil { secrets(Settings.STORAGES.valueCompat) == listOf("geheim-ftp") }
        Settings.STORAGES.putValue(listOf(FtpServer(1, "FTP", ftp.authority, "neu", "a")))
        idleMainUntil { secrets(Settings.STORAGES.valueCompat) == listOf("neu") }
    }

    @Test
    fun withoutServersThereIsNoKeyMaterial() {
        Settings.STORAGES.putValue(listOf(FileSystemRoot(null, true)))
        Settings.STORAGES.awaitStored()
        assertNull(defaultSharedPreferences.getString("key_storages_secrets", null))
    }

    /** A Keystore that fails once, and an edit in between: the passwords are back at the next start. */
    @Test
    fun aKeystoreThatFailedOnceCostsNoPassword() {
        Settings.STORAGES.putValue(all)
        Settings.STORAGES.awaitStored()
        val storageKey = FakeAndroidKeyStore.keys.remove("ordo_storages")!!
        val edited = StoragesSettingLiveData(emptyList())
        val renamed = FtpServer(1, "Neuer Name", ftp.authority, "", "b")
        edited.putValue(edited.loaded().map { if (it.id == 1L) renamed else it })
        edited.awaitStored()
        FakeAndroidKeyStore.keys["ordo_storages"] = storageKey

        val storages = StoragesSettingLiveData(emptyList())
        assertEquals(secrets(all), secrets(storages.loaded()))
        assertEquals("b", (storages.loaded()[1] as FtpServer).relativePath)
        idleMainUntil { secrets(storages.valueCompat) == secrets(all) }
        storages.awaitStored()
        assertNull(defaultSharedPreferences.getString("key_storages_secrets_unread", null))
        assertEquals(secrets(all), secrets(reload()))
    }

    /** A password typed in meanwhile stays, and one for another server is never used. */
    @Test
    fun whatIsNewerOrAnotherServerKeepsItsOwn() {
        assertEquals("neu", (FtpServer(1, null, ftp.authority, "neu", "a").withSecretOf(ftp) as FtpServer).password)
        val other = FtpServer(1, null, ftp.authority.copy(host = "other.example"), "", "a")
        assertEquals("", (other.withSecretOf(ftp) as FtpServer).password)
    }
}
