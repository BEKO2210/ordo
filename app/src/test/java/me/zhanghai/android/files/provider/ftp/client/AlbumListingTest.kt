/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.provider.ftp.client

import io.mockk.every
import io.mockk.mockk
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlbumListingTest {
    @Test
    fun withoutMlstOneListServesAllSelectedPicturesAndOneRefreshServesAllDeletes() {
        useRobolectricApplication()
        val authority = Authority(Protocol.FTP, "album", 21, "user", Mode.PASSIVE, "UTF-8")
        val server = mockk<FTPClient>(relaxed = true)
        every { server.isConnected } returns true
        every { server.noop() } returns 200
        every { server.hasFeature(FTPCmd.MLST) } returns false
        every { server.replyCode } returns 226
        every { server.replyString } returns "226 Complete"
        var listings = 0
        var rows = emptyArray<FTPFile>()
        every { server.listFiles("/album") } answers { ++listings; rows }
        @Suppress("UNCHECKED_CAST")
        val pool = Client::class.java.getDeclaredField("clientPool").apply { isAccessible = true }
            .get(Client) as MutableMap<Authority, MutableList<FTPClient>>
        pool[authority] = mutableListOf(server)
        // A connection goes back to the pool only while its server is saved.
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority) = "password"
        }
        try {
            val album = FtpFileSystemProvider.getOrNewFileSystem(authority).getPath("/album")
            fun row(name: String) = FTPFile().also { it.name = name; it.type = FTPFile.FILE_TYPE }
            for (count in listOf(12, 24)) {
                listings = 0
                rows = Array(count) { row("$it.jpg") }
                val photos = rows.map { album.resolve(it.name) }
                ImageFileUnits.reporting({ _, error -> throw error }) {
                    for (photo in photos) assertEquals(emptySet<String>(), ImageFileUnits.recipes(photo).keys)
                    assertEquals(1, listings)
                    rows += row("0.jpg.ordo-edit.json")
                    FreshFileAttributes.read {
                        for ((index, photo) in photos.withIndex()) {
                            assertEquals(if (index == 0) 1 else 0, ImageFileUnits.recipes(photo, true).size)
                        }
                    }
                    assertEquals(2, listings)
                }
            }
        } finally { Client.disconnect(authority) }
    }
}
