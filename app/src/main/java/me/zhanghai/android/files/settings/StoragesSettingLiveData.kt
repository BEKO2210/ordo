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
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.withSecretOf
import me.zhanghai.android.files.storage.withoutSecret
import me.zhanghai.android.files.util.asBase64
import me.zhanghai.android.files.util.toBase64
import me.zhanghai.android.files.util.toByteArray

/**
 * The storages. The list itself is stored readable but without passwords, keys and tokens; the servers that have one
 * are stored once more as a whole, encrypted with a key from the Android Keystore. When that key is lost, as some
 * phones do after a system update, only the passwords are gone and every server is still in the list.
 *
 * Passwords that cannot be decrypted are kept aside: a Keystore that failed once must not cost them with the next edit.
 * They come back at the first start at which they can be read, for servers that have no newer one.
 *
 * The Keystore is another process that can take long or hang, so it is only asked on a worker thread: at first the
 * value may lack the passwords, [loaded] waits for them. What is in memory is the truth; nobody else writes the keys.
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

    // What was kept aside is readable again: it goes once a list that has it is stored.
    @Volatile
    private var isUnreadRead = false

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
        val unread = sharedPreferences.getString(key + UNREAD_SUFFIX, null)
        if (encrypted != null || unread != null) {
            val decryption = worker.submit(Callable {
                val servers = encrypted?.let(::decrypt)
                val older = unread?.let(::decrypt)
                // Not over older ones that can be read: then the Keystore works, and these are damaged.
                if (encrypted != null && servers == null && older == null) {
                    sharedPreferences.edit { putString(key + UNREAD_SUFFIX, encrypted) }
                }
                isUnreadRead = older != null && (encrypted == null || servers != null)
                older.orEmpty() + servers.orEmpty()
            })
            loading = decryption
            worker.execute {
                val servers = decryption.get()
                mainHandler.post {
                    // A list put meanwhile has them already.
                    if (loading === decryption) {
                        value = value!!.map { it.withSecretOf(servers[it.id]) }
                        loading = null
                        if (isUnreadRead) {
                            val storages = value!!
                            worker.execute { store(storages, background = true) }
                        }
                    }
                }
            }
        }
        return readStored() ?: defaultValue
    }

    /** The storages with their passwords. May wait for the Keystore the first time. */
    fun loaded(): List<Storage> {
        val servers = loading?.get()
        val storages = value!!
        return if (servers != null) storages.map { it.withSecretOf(servers[it.id]) } else storages
    }

    /** [value] must come from [loaded], or passwords that are still being decrypted would be lost. */
    override fun putValue(sharedPreferences: SharedPreferences, key: String, value: List<Storage>) {
        loading = null
        this.value = value
        worker.execute { store(value) }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        // Only this object writes the value, and it has it already.
    }

    /** Encrypts what a version before 1.2.3 stored readable. */
    fun encryptOldPasswords() {
        worker.execute {
            if (readStored().orEmpty().any { it.withoutSecret() != null }) {
                store(loaded(), background = true)
            }
        }
    }

    @VisibleForTesting
    internal fun awaitStored() {
        worker.submit {}.get()
    }

    private fun readStored(): List<Storage>? =
        try {
            sharedPreferences.getString(key, null)?.asBase64()?.toByteArray()?.toParcelValue()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    private fun store(storages: List<Storage>, background: Boolean = false) {
        val publicList = storages.map { it.withoutSecret() ?: it }.toParcelBytes().toBase64().value
        val encrypted = try {
            encrypt(storages)
        } catch (e: Exception) {
            // Never replace a legacy list that still holds the only copy of a password.
            // Otherwise names, folders and ordering can change independently of both encrypted blobs.
            if (!background && readStored().orEmpty().none { it.withoutSecret() != null }) {
                sharedPreferences.edit { putString(key, publicList) }
            }
            reportCredentialError(e, R.string.server_credentials_not_saved, notify = !background)
            return
        }
        sharedPreferences.edit {
            putString(key, publicList)
            putString(key + SECRETS_SUFFIX, encrypted)
            if (isUnreadRead) remove(key + UNREAD_SUFFIX)
        }
    }

    /** Null when it cannot be read now. */
    private fun decrypt(encrypted: String): Map<Long, Storage>? =
        try {
            aead(create = false).decrypt(encrypted.asBase64().toByteArray(), ASSOCIATED_DATA)
                .toParcelValue<List<Storage>>().associateBy { it.id }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    // Null only for a list without secrets. Verify the replacement before giving up the previous copy.
    private fun encrypt(storages: List<Storage>): String? {
        val servers = storages.filter { it.withoutSecret() != null }
        if (servers.isEmpty()) return null
        val bytes = servers.toParcelBytes()
        val aead = aead(create = true)
        val encrypted = aead.encrypt(bytes, ASSOCIATED_DATA)
        check(aead.decrypt(encrypted, ASSOCIATED_DATA).contentEquals(bytes))
        return encrypted.toBase64().value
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
        private const val UNREAD_SUFFIX = "_secrets_unread"
        private const val KEYSTORE_ALIAS = "ordo_storages"
        private val ASSOCIATED_DATA = "ordo_storages".toByteArray()
    }
}
