/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.webdav

import me.zhanghai.android.files.provider.webdav.client.Authority
import me.zhanghai.android.files.provider.webdav.client.Protocol
import org.junit.Assert.assertEquals
import org.junit.Test

class WebDavPathTest {
    private val fileSystem = WebDavFileSystem(
        WebDavFileSystemProvider, Authority(Protocol.DAVS, "nas", Protocol.DAVS.defaultPort, "user")
    )

    private fun url(path: String) = fileSystem.getPath(path).url.toString()

    @Test
    fun namesAreEncodedOneByOne() {
        assertEquals("https://nas/", url("/"))
        assertEquals("https://nas/a%20b/%C3%BC%3F%23%25.txt", url("/a b/ü?#%.txt"))
    }

    /** It is one file on a Linux server, and deleting it must not reach the file "b.txt" in the folder "a". */
    @Test
    fun aBackslashStaysPartOfTheName() {
        assertEquals("https://nas/a%5Cb.txt", url("/a\\b.txt"))
    }
}
