/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:Suppress("DEPRECATION") // Provider(String, Double, String): the String version is not in Android

package me.zhanghai.android.files.testing

import android.os.Looper
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import android.security.keystore.KeyGenParameterSpec
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import org.junit.Assert.fail
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * What the app's AppProvider does at start and Robolectric does not: the global application, the default file system
 * (path handling only; file operations through it need native code) and, for the vault, an Android Keystore stand-in.
 * Call it in @Before of every Robolectric test that reaches app code.
 */
fun useRobolectricApplication() {
    Class.forName("me.zhanghai.android.files.app.AppProviderKt").getDeclaredField("application").apply {
        isAccessible = true
        set(null, RuntimeEnvironment.getApplication())
    }
    runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
    // Loaded on the main thread as AppInitializers does: first touched by a job on a worker thread (BackupJob ->
    // LinuxPath.isRootRequired), its init fails and the object stays broken for every later test of the sandbox.
    StorageVolumeListLiveData.value
    if (Security.getProvider(FakeAndroidKeyStore.NAME) == null) {
        Security.addProvider(FakeAndroidKeyStore())
    }
}

/** Runs the main looper until [condition] holds; work on Dispatchers.IO finishes on real threads meanwhile. */
fun idleMainUntil(condition: () -> Boolean) {
    repeat(500) {
        shadowOf(Looper.getMainLooper()).idle()
        if (condition()) {
            return
        }
        Thread.sleep(10)
    }
    fail("Condition not reached on the main looper")
}

/**
 * An in-memory "AndroidKeyStore": AES keys generated through it are kept by alias, like the device keystore keeps
 * them, so Tink's AndroidKeystore can wrap the vault keyset on the JVM.
 */
class FakeAndroidKeyStore : Provider(NAME, 1.0, "In-memory Android Keystore for tests") {
    init {
        put("KeyStore.$NAME", Store::class.java.name)
        put("KeyGenerator.AES", Generator::class.java.name)
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCreationDate(alias: String): Date? = if (alias in keys) Date(0) else null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) {
            keys[alias] = key as SecretKey
        }
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) =
            throw UnsupportedOperationException()
        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = throw UnsupportedOperationException()
        override fun engineDeleteEntry(alias: String) {
            keys.remove(alias)
        }
        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys.toList())
        override fun engineContainsAlias(alias: String): Boolean = alias in keys
        override fun engineSize(): Int = keys.size
        override fun engineIsKeyEntry(alias: String): Boolean = alias in keys
        override fun engineIsCertificateEntry(alias: String): Boolean = false
        override fun engineGetCertificateAlias(cert: Certificate): String? = null
        override fun engineStore(stream: java.io.OutputStream?, password: CharArray?) = Unit
        override fun engineLoad(stream: java.io.InputStream?, password: CharArray?) = Unit
    }

    class Generator : KeyGeneratorSpi() {
        private var alias: String? = null
        private var size = 256

        override fun engineInit(random: SecureRandom?) = Unit
        override fun engineInit(params: AlgorithmParameterSpec, random: SecureRandom?) {
            params as KeyGenParameterSpec
            alias = params.keystoreAlias
            size = params.keySize.takeIf { it > 0 } ?: 256
        }
        override fun engineInit(keysize: Int, random: SecureRandom?) {
            size = keysize
        }
        override fun engineGenerateKey(): SecretKey {
            val generator = KeyGenerator.getInstance("AES", "SunJCE")
            generator.init(size)
            return generator.generateKey().also { key -> alias?.let { keys[it] = key } }
        }
    }

    companion object {
        const val NAME = "AndroidKeyStore"
        val keys: MutableMap<String, SecretKey> = Collections.synchronizedMap(HashMap())
    }
}
