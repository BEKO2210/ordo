/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:Suppress("DEPRECATION") // Provider(String, Double, String): the String version is not in Android

package me.zhanghai.android.files.testing

import android.os.Environment
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.storage.StorageManager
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
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import org.junit.Assert.fail
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.StorageVolumeBuilder

/**
 * What the app's AppProvider does at start and Robolectric does not: the global application, the default file system
 * (path handling only; file operations through it need native code) and, for the vault, an Android Keystore stand-in.
 * Call it in @Before of every Robolectric test that reaches app code.
 */
fun useRobolectricApplication() {
    noteWorkerErrors()
    // One snackbar shows at a time, for the whole process: that of an earlier test would let every later one wait, and a
    // waiting one is lost with the next garbage collection.
    Class.forName("com.google.android.material.snackbar.SnackbarManager").getDeclaredField("snackbarManager")
        .apply { isAccessible = true }.set(null, null)
    Class.forName("me.zhanghai.android.files.app.AppProviderKt").getDeclaredField("application").apply {
        isAccessible = true
        set(null, RuntimeEnvironment.getApplication())
    }
    runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
    // Also loads the volume list on the main thread as AppInitializers does: first touched by a job on a worker thread
    // (BackupJob -> LinuxPath.isRootRequired), its init fails and the object stays broken for every later test of the
    // sandbox. Below Android 13 androidx wants a permission of the app's own for it, which the installer grants on a phone:
    // without it the first test of such a sandbox broke the volume list for all that followed.
    shadowOf(RuntimeEnvironment.getApplication())
        .grantPermissions("${RuntimeEnvironment.getApplication().packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    runCatching { addPrimaryStorageVolume() }
    // The same for the settings, which the app also touches on the main thread first.
    runCatching { me.zhanghai.android.files.settings.Settings.FILE_LIST_SHOW_HIDDEN_FILES }
    // Security is JVM-wide: a stand-in another Robolectric sandbox registered is a foreign class here, so replace it.
    if (Security.getProvider(FakeAndroidKeyStore.NAME) !is FakeAndroidKeyStore) {
        Security.removeProvider(FakeAndroidKeyStore.NAME)
        Security.addProvider(FakeAndroidKeyStore())
    }
    resetFileJobService()
}

/**
 * Robolectric has no primary storage volume; the navigation list, the drawer and the breadcrumbs need one. The
 * navigation list stays observed across tests of a sandbox (LiveDatas observed forever) and recomputes on every
 * bookmark or storage change, so every test gets one internal volume, as on a phone. The volume list is loaded once
 * per sandbox, hence the reload.
 */
private fun addPrimaryStorageVolume() {
    @Suppress("DEPRECATION")
    val volume = StorageVolumeBuilder(
        "primary", Environment.getExternalStorageDirectory(), "Internal storage", Process.myUserHandle(),
        Environment.MEDIA_MOUNTED
    ).setIsPrimary(true).setIsEmulated(true).build()
    val storageManager = RuntimeEnvironment.getApplication().getSystemService(StorageManager::class.java)
    // Some tests set the application up twice.
    if (storageManager.storageVolumes.none { it.isPrimary }) {
        shadowOf(storageManager).addStorageVolume(volume)
    }
    StorageVolumeListLiveData::class.java.getDeclaredMethod("loadValue")
        .apply { isAccessible = true }
        .invoke(StorageVolumeListLiveData)
}

/** Runs the main looper until [condition] holds; work on Dispatchers.IO finishes on real threads meanwhile. */
fun idleMainUntil(condition: () -> Boolean) {
    // A deadline, not a count: the GitHub runner's two cores need well over the 5 s a fast machine does.
    val deadline = System.nanoTime() + 20_000_000_000L
    while (System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        if (condition()) {
            return
        }
        Thread.sleep(10)
    }
    fail("Condition not reached on the main looper\n${busyWorkers()}")
}

/**
 * What holds the worker threads, for the message of a wait that timed out. Some waits only fail in CI, with the full suite in
 * one JVM: the work never came to a thread, and only the threads tell why.
 */
fun busyWorkers(): String =
    (Thread.getAllStackTraces().filterKeys { it.name.startsWith("DefaultDispatcher") || it.name.startsWith("pool-") }
        .map { (thread, stack) -> "${thread.name} ${thread.state}: ${stack.take(12).joinToString(" < ")}" } + workerErrors)
        .joinToString("\n") + "\n" + waitingMessages()

/** What still waits on the main looper, by its clock: with nothing there the result was lost, not late. */
private fun waitingMessages(): String = buildString {
    appendLine("main looper at ${SystemClock.uptimeMillis()}:")
    Looper.getMainLooper().dump({ appendLine(it) }, "")
}

/** What ended a worker since the test began. On a phone Ordo would crash; here the test only waits for a result in vain. */
private val workerErrors = Collections.synchronizedList(mutableListOf<String>())

private fun noteWorkerErrors() {
    workerErrors.clear()
    Thread.setDefaultUncaughtExceptionHandler { thread, e ->
        workerErrors += "UNCAUGHT in ${thread.name}: ${e.stackTraceToString().take(2_000)}"
        e.printStackTrace()
    }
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
        // The provider list is JVM-wide, so the first sandbox's provider serves all sandboxes; each sandbox loads its
        // own KeyGenParameterSpec, hence reflection, not a cast. (Registering one provider per sandbox instead keeps
        // every sandbox alive through the JCA's provider cache: OutOfMemoryError.)
        override fun engineInit(params: AlgorithmParameterSpec, random: SecureRandom?) {
            check(params.javaClass.name == "android.security.keystore.KeyGenParameterSpec") { params.javaClass.name }
            alias = params.javaClass.getMethod("getKeystoreAlias").invoke(params) as String
            size = (params.javaClass.getMethod("getKeySize").invoke(params) as Int).takeIf { it > 0 } ?: 256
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
