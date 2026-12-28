/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.ftp.client

import java.io.IOException
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient

enum class Protocol(val scheme: String, val defaultPort: Int, val createClient: () -> FTPClient) {
    FTP("ftp", FTPClient.DEFAULT_PORT, ::PlainClient),
    FTPS("ftps", FTPSClient.DEFAULT_FTPS_PORT, { secure(SecureClient(true)) }),
    FTPES("ftpes", FTPClient.DEFAULT_PORT, { secure(SecureClient(false)) });

    companion object {
        val SCHEMES = entries.map { it.scheme }

        // commons-net only checks certificate dates by default; see TofuTrustManager.
        private fun secure(client: FTPSClient): FTPSClient = client.apply {
            trustManager = TofuTrustManager
            hostnameVerifier = TofuTrustManager
        }

        fun fromScheme(scheme: String): Protocol =
            entries.firstOrNull { it.scheme == scheme } ?: throw IllegalArgumentException(scheme)
    }
}

private class PlainClient : FTPClient() {
    override fun sendCommand(command: String, args: String?): Int = super.sendCommand(command, requireOneLine(args))
}

private class SecureClient(isImplicit: Boolean) : FTPSClient(isImplicit) {
    override fun sendCommand(command: String, args: String?): Int = super.sendCommand(command, requireOneLine(args))
}

/** What comes after a line break is the server's next command: a link of another app must not get to send one. */
@Throws(IOException::class)
private fun requireOneLine(args: String?): String? {
    if (args != null && args.any { it == '\r' || it == '\n' || it == '\u0000' }) {
        throw IOException("Line break in an FTP command")
    }
    return args
}
