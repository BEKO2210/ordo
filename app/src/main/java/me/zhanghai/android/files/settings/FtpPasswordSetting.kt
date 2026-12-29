/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.lifecycle.LiveData
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.security.KeyStore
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

    private var migrationPending = false

    init {
        val encrypted = preferences.getString(encryptedKey, null)
        if (encrypted == null) {
            val legacy = preferences.getString(key, null)
            password = legacy.orEmpty()
            value = legacy.orEmpty()
            if (legacy != null) worker.execute { migrationPending = !store(legacy, migration = true) }
        } else {
            worker.execute {
                password = decrypt(encrypted)
                publish(0, password.orEmpty())
            }
        }
    }

    private fun decrypt(encrypted: String): String? = try {
        AndroidKeystore.getAead(ALIAS).decrypt(encrypted.asBase64().toByteArray(), data).decodeToString()
    } catch (e: Exception) {
        // The service reports a failed retry when the person starts FTP.
        Log.w("ServerSettings", e.stackTraceWithoutMessages())
        null
    }

    // The password preference is observed while the FTP screen is open.
    override fun onActive() {
        super.onActive()
        val expected = revision
        worker.execute { retryDecryption(expected, notify = true) }
    }

    private fun retryDecryption(expected: Long, notify: Boolean = false) {
        if (password != null) return
        password = preferences.getString(encryptedKey, null)?.let(::decrypt)
        password?.let { publish(expected, it) }
        if (password == null && notify) main.post {
            if (revision == expected && hasActiveObservers()) application.showToast(R.string.ftp_password_unavailable)
        }
    }

    private fun publish(expected: Long, text: String) {
        main.post { if (revision == expected) value = text }
    }

    fun putValue(text: String) {
        ++revision
        worker.execute {
            migrationPending = false
            password = text
            store(text)
        }
        value = text
    }

    @WorkerThread
    fun getOrCreate(generate: () -> String): String? {
        val expected = revision
        return worker.submit(Callable {
            retryDecryption(expected)
            if (migrationPending && !password.isNullOrEmpty()) {
                migrationPending = !store(password!!, migration = true, notify = true)
            }
            if (password == "") {
                migrationPending = false
                val generated = generate()
                password = generated
                store(generated)
                publish(expected, generated)
            }
            password
        }).get()
    }

    private fun encrypt(text: String): String {
        if (!AndroidKeystore.hasKey(ALIAS)) AndroidKeystore.generateNewAes256GcmKey(ALIAS)
        val aead = AndroidKeystore.getAead(ALIAS)
        val bytes = text.toByteArray()
        val cipher = aead.encrypt(bytes, data)
        check(aead.decrypt(cipher, data).contentEquals(bytes))
        return cipher.toBase64().value
    }

    private fun store(text: String, migration: Boolean = false, notify: Boolean = !migration): Boolean {
        return try {
            val encrypted = if (text.isEmpty()) null else try {
                encrypt(text)
            } catch (e: Exception) {
                if (migration) throw e
                Log.w("ServerSettings", e.stackTraceWithoutMessages())
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
                encrypt(text)
            }
            // One transaction, only after verifying that the encrypted replacement can be read.
            check(preferences.edit().putString(encryptedKey, encrypted).remove(key).commit())
            true
        } catch (e: Exception) {
            reportCredentialError(e, R.string.server_credentials_not_saved, notify)
            false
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

internal fun reportCredentialError(error: Exception, message: Int, notify: Boolean = true) {
    Log.w("ServerSettings", error.stackTraceWithoutMessages())
    if (notify) Handler(Looper.getMainLooper()).post { application.showToast(message) }
}
