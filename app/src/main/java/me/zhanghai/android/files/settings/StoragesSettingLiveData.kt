/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.annotation.AnyRes
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.security.GeneralSecurityException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import me.zhanghai.android.files.R
import me.zhanghai.android.files.storage.FtpServer
import me.zhanghai.android.files.storage.SftpServer
import me.zhanghai.android.files.storage.SmbServer
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.WebDavServer
import me.zhanghai.android.files.storage.withoutSecret
import me.zhanghai.android.files.util.asBase64
import me.zhanghai.android.files.util.toBase64
import me.zhanghai.android.files.util.toByteArray

/**
 * The storages. The list itself is stored readable but without passwords, keys and tokens; the servers that have one
 * are stored once more as a whole, encrypted with a key from the Android Keystore. When that key is lost, as some
 * phones do after a system update, only the passwords are gone and every server is still in the list.
 *
 * The Keystore is another process that can take long or hang, so it is only asked on a worker thread: at first the
 * value may lack the passwords, [loaded] waits for them. What is in memory is the truth; nobody else writes the keys.
 *
 * A failed decrypt must never erase [SECRETS_SUFFIX]: the next edit would otherwise store null and wipe every saved
 * password. While that failure stands, authenticators must not treat empty secrets as the real ones.
 */
class StoragesSettingLiveData(
    private val default: List<Storage>
) : SettingLiveData<List<Storage>>(null, R.string.pref_key_storages, null, 0) {
    // One thread, so the last list written is the last one put.
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    // The servers with their secrets while they are being decrypted, null once the value has them.
    @Volatile
    private var loading: Future<Map<Long, Storage>>? = null

    /**
     * True after decrypt threw. The encrypted blob must stay on disk, and empty passwords in memory are not the
     * real ones until a decrypt succeeds or the user types secrets again for every network server.
     */
    @Volatile
    var secretsUnavailable: Boolean = false
        private set

    init {
        init()
    }

    override fun getDefaultValue(@AnyRes defaultValueRes: Int): List<Storage> = default

    override fun getValue(
        sharedPreferences: SharedPreferences,
        key: String,
        defaultValue: List<Storage>
    ): List<Storage> {
        val encrypted = sharedPreferences.getString(key + SECRETS_SUFFIX, null)
        if (encrypted != null) {
            val decryption = worker.submit(Callable { decrypt(encrypted) })
            loading = decryption
            worker.execute {
                val servers = decryption.get()
                mainHandler.post {
                    // A list put meanwhile has them already.
                    if (loading === decryption) {
                        value = value!!.map { servers[it.id] ?: it }
                        loading = null
                    }
                }
            }
        }
        return readStored() ?: defaultValue
    }

    /** The storages with their passwords. May wait for the Keystore the first time. */
    fun loaded(): List<Storage> {
        // Retry a failed decrypt so a busy Keystore after boot can recover without a restart.
        if (secretsUnavailable) {
            retryDecrypt()
        }
        val servers = loading?.get()
        val storages = value!!
        return if (servers != null) storages.map { servers[it.id] ?: it } else storages
    }

    /** [value] must come from [loaded], or passwords that are still being decrypted would be lost. */
    override fun putValue(sharedPreferences: SharedPreferences, key: String, value: List<Storage>) {
        loading = null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            this.value = value
        } else {
            postValue(value)
        }
        worker.execute { store(value) }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        // Only this object writes the value, and it has it already.
    }

    /** Encrypts what a version before 1.2.3 stored readable. */
    fun encryptOldPasswords() {
        worker.execute {
            if (readStored().orEmpty().any { it.withoutSecret() != null }) {
                store(loaded())
            }
        }
    }

    @VisibleForTesting
    internal fun awaitStored() {
        worker.submit {}.get()
    }

    @VisibleForTesting
    internal fun forceDecryptFailureForTest() {
        secretsUnavailable = true
        loading = null
    }

    private fun readStored(): List<Storage>? =
        try {
            sharedPreferences.getString(key, null)?.asBase64()?.toByteArray()?.toParcelValue()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    private fun store(storages: List<Storage>) {
        val encrypted = encrypt(storages)
        val hasNetworkServers = storages.any(::isNetworkStorage)
        sharedPreferences.edit {
            // Without a working Keystore the servers must still work: then they are stored as before 1.2.3.
            putString(
                key, (if (encrypted != null) storages.map { it.withoutSecret() ?: it } else storages)
                    .toParcelBytes().toBase64().value
            )
            when {
                // A transient Keystore failure left no secrets in memory: never delete the blob.
                secretsUnavailable && encrypted == null && hasNetworkServers -> Unit
                else -> {
                    putString(key + SECRETS_SUFFIX, encrypted)
                    if (encrypted != null) {
                        secretsUnavailable = false
                    }
                }
            }
        }
    }

    private fun retryDecrypt() {
        val encrypted = sharedPreferences.getString(key + SECRETS_SUFFIX, null) ?: return
        val servers = decrypt(encrypted)
        if (!secretsUnavailable && servers.isNotEmpty()) {
            val merged = value!!.map { servers[it.id] ?: it }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                value = merged
            } else {
                mainHandler.post { value = merged }
            }
        }
    }

    private fun decrypt(encrypted: String): Map<Long, Storage> =
        try {
            aead(create = false).decrypt(encrypted.asBase64().toByteArray(), ASSOCIATED_DATA)
                .toParcelValue<List<Storage>>().associateBy { it.id }
                .also { secretsUnavailable = false }
        } catch (e: Exception) {
            e.printStackTrace()
            secretsUnavailable = true
            emptyMap()
        }

    // Null without anything to encrypt, when it does not work, or when what comes back is not what went in: the
    // readable copy is given up right after.
    private fun encrypt(storages: List<Storage>): String? {
        val servers = storages.filter { it.withoutSecret() != null }
        if (servers.isEmpty()) return null
        return try {
            val bytes = servers.toParcelBytes()
            val aead = aead(create = true)
            val encrypted = aead.encrypt(bytes, ASSOCIATED_DATA)
            encrypted.takeIf { aead.decrypt(it, ASSOCIATED_DATA).contentEquals(bytes) }?.toBase64()?.value
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    @Throws(GeneralSecurityException::class)
    private fun aead(create: Boolean): Aead {
        if (create && !AndroidKeystore.hasKey(KEYSTORE_ALIAS)) {
            AndroidKeystore.generateNewAes256GcmKey(KEYSTORE_ALIAS)
        }
        return AndroidKeystore.getAead(KEYSTORE_ALIAS)
    }

    companion object {
        private const val SECRETS_SUFFIX = "_secrets"
        private const val KEYSTORE_ALIAS = "ordo_storages"
        private val ASSOCIATED_DATA = "ordo_storages".toByteArray()

        private fun isNetworkStorage(storage: Storage): Boolean =
            storage is FtpServer || storage is SmbServer || storage is SftpServer ||
                storage is WebDavServer
    }
}
