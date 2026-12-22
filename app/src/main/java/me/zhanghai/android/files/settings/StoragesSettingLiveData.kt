/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.security.GeneralSecurityException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.withoutSecret
import me.zhanghai.android.files.util.asBase64
import me.zhanghai.android.files.util.toBase64
import me.zhanghai.android.files.util.toByteArray

/**
 * The storages. The list itself is stored readable but without passwords, keys and tokens; the servers that have one
 * are stored once more as a whole, encrypted with a key from the Android Keystore. When that key is lost, as some
 * phones do after a system update, only the passwords are gone and every server is still in the list.
 */
class StoragesSettingLiveData(
    defaultValue: List<Storage>
) : ParcelValueSettingLiveData<List<Storage>>(R.string.pref_key_storages, defaultValue) {
    override fun isValueKey(changedKey: String, key: String): Boolean =
        changedKey == key || changedKey == key + SECRETS_SUFFIX

    override fun getValue(
        sharedPreferences: SharedPreferences,
        key: String,
        defaultValue: List<Storage>
    ): List<Storage> {
        val storages = super.getValue(sharedPreferences, key, defaultValue)
        val encrypted = sharedPreferences.getString(key + SECRETS_SUFFIX, null) ?: return storages
        val servers = try {
            aead(create = false).decrypt(encrypted.asBase64().toByteArray(), ASSOCIATED_DATA).toParcelValue()
                .associateBy { it.id }
        } catch (e: Exception) {
            e.printStackTrace()
            return storages
        }
        return storages.map { servers[it.id] ?: it }
    }

    override fun putValue(sharedPreferences: SharedPreferences, key: String, value: List<Storage>) =
        store(value, encrypt(value))

    private fun store(value: List<Storage>, encrypted: String?) {
        sharedPreferences.edit {
            // Without a working Keystore the servers must still work: then they are stored as before 1.2.3.
            val storages = if (encrypted != null) value.map { it.withoutSecret() ?: it } else value
            putString(key, storages.toParcelBytes().toBase64().value)
            putString(key + SECRETS_SUFFIX, encrypted)
        }
    }

    /** Encrypts what a version before 1.2.3 stored readable. May block on the Keystore. */
    fun encryptOldPasswords() {
        val stored = sharedPreferences.getString(key, null)
        val storages = super.getValue(sharedPreferences, key, emptyList())
        val encrypted = encrypt(storages) ?: return
        // Changed meanwhile: then the change was stored encrypted already.
        if (sharedPreferences.getString(key, null) == stored) {
            store(storages, encrypted)
        }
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
    }
}
