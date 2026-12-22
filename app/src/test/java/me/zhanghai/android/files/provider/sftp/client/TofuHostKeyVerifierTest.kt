/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import java.io.File
import java.security.KeyPairGenerator
import java.security.PublicKey
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TofuHostKeyVerifierTest {
    private val record get() = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "sftp_known_hosts.properties")

    @Before
    fun setUp() = useRobolectricApplication()

    @After
    fun tearDown() {
        record.deleteRecursively()
    }

    private fun key(): PublicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.genKeyPair().public

    @Test
    fun theFirstKeyIsRememberedAndAnotherOneRefused() {
        val key = key()
        assertTrue(TofuHostKeyVerifier.verify("nas", 22, key))
        assertTrue(TofuHostKeyVerifier.verify("nas", 22, key))
        assertFalse(TofuHostKeyVerifier.verify("nas", 22, key()))
        assertTrue("another port is another server", TofuHostKeyVerifier.verify("nas", 2222, key()))
    }

    @Test
    fun aDamagedRecordTrustsNobodyAndIsNotReplaced() {
        // Not a readable record: Properties refuses the escape.
        record.writeText("nas\\:22=\\u12")
        assertFalse(TofuHostKeyVerifier.verify("nas", 22, key()))
        assertEquals("nas\\:22=\\u12", record.readText())
    }

    @Test
    fun aRecordThatCannotBeOpenedTrustsNobody() {
        record.mkdirs()
        assertFalse(TofuHostKeyVerifier.verify("nas", 22, key()))
    }
}
