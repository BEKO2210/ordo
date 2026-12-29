/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.lifecycle.LiveData
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.util.asBase64
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import me.zhanghai.android.files.util.toBase64
import me.zhanghai.android.files.util.toByteArray

/** Migration, changes and first start are ordered. Only the worker calls the Keystore. */
class FtpPasswordSetting(private val preferences: SharedPreferences) : LiveData<String>() {
    private val key = application.getString(R.string.pref_key_ftp_server_password)
    private val encryptedKey = "${key}_encrypted"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var revision = 0L
    // Worker only. Null means unreadable: never automatically replace that password.
    private var password: String? = null

    init {
        val encrypted = preferences.getString(encryptedKey, null)
        if (encrypted == null) {
            val legacy = preferences.getString(key, null)
            password = legacy.orEmpty()
            value = legacy.orEmpty()
            if (legacy != null) worker.execute { store(legacy) }
        } else {
            worker.execute {
                password = try {
                    AndroidKeystore.getAead(ALIAS).decrypt(encrypted.asBase64().toByteArray(), data).decodeToString()
                } catch (e: Exception) {
                    reportCredentialError(e, R.string.ftp_password_unavailable)
                    null
                }
                publish(0, password.orEmpty())
            }
        }
    }

    private fun publish(expected: Long, text: String) {
        main.post { if (revision == expected) value = text }
    }

    fun putValue(text: String) {
        ++revision
        worker.execute {
            password = text
            store(text)
        }
        value = text
    }

    @WorkerThread
    fun getOrCreate(generate: () -> String): String? {
        val expected = revision
        return worker.submit(Callable {
            if (password == "") {
                val generated = generate()
                password = generated
                store(generated)
                publish(expected, generated)
            }
            password
        }).get()
    }

    private fun store(text: String) {
        try {
            val encrypted = if (text.isEmpty()) null else {
                if (!AndroidKeystore.hasKey(ALIAS)) AndroidKeystore.generateNewAes256GcmKey(ALIAS)
                val aead = AndroidKeystore.getAead(ALIAS)
                val bytes = text.toByteArray()
                val cipher = aead.encrypt(bytes, data)
                check(aead.decrypt(cipher, data).contentEquals(bytes))
                cipher.toBase64().value
            }
            // One transaction, only after verifying that the encrypted replacement can be read.
            check(preferences.edit().putString(encryptedKey, encrypted).remove(key).commit())
        } catch (e: Exception) {
            reportCredentialError(e, R.string.server_credentials_not_saved)
        }
    }

    internal fun awaitStored() {
        worker.submit {}.get()
    }

    private companion object {
        const val ALIAS = "ordo_ftp_password"
        val data = ALIAS.toByteArray()
        val worker = Executors.newSingleThreadExecutor()
    }
}

internal fun reportCredentialError(error: Exception, message: Int) {
    Log.w("ServerSettings", error.stackTraceWithoutMessages())
    Handler(Looper.getMainLooper()).post { application.showToast(message) }
}
