/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TofuTrustManagerTest {
    private val record
        get() = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "ftps_known_certificates.properties")

    @Before
    fun setUp() = useRobolectricApplication()

    @After
    fun tearDown() {
        record.deleteRecursively()
    }

    private fun certificate(content: String) = mockk<X509Certificate>(relaxed = true) {
        every { encoded } returns content.toByteArray()
    }

    private fun connect(certificate: X509Certificate) = TofuTrustManager.checkServerTrusted(
        arrayOf(certificate), "RSA", mockk<SSLEngine>(relaxed = true) { every { peerHost } returns "nas" }
    )

    private fun session(certificate: X509Certificate) =
        mockk<SSLSession>(relaxed = true) { every { peerCertificates } returns arrayOf(certificate) }

    @Test
    fun theFirstCertificateIsRememberedAndAnotherOneRefused() {
        connect(certificate("a"))
        connect(certificate("a"))
        assertTrue(TofuTrustManager.verify("nas", session(certificate("a"))))
        assertThrows(CertificateException::class.java) { connect(certificate("b")) }
        assertFalse(TofuTrustManager.verify("nas", session(certificate("b"))))
    }

    @Test
    fun aDamagedRecordTrustsNobodyAndIsNotReplaced() {
        record.writeText("nas=\\u12")
        assertThrows(CertificateException::class.java) { connect(certificate("a")) }
        assertFalse(TofuTrustManager.verify("nas", session(certificate("a"))))
        assertEquals("nas=\\u12", record.readText())
    }

    @Test
    fun aRecordThatCannotBeOpenedTrustsNobody() {
        record.mkdirs()
        assertThrows(CertificateException::class.java) { connect(certificate("a")) }
        assertFalse(TofuTrustManager.verify("nas", session(certificate("a"))))
    }
}
