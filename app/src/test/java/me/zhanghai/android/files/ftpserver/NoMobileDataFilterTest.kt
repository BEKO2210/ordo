/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ftpserver

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import org.apache.mina.core.session.DummySession
import org.junit.Assert.assertEquals
import org.junit.Test

class NoMobileDataFilterTest {
    private val filter = NoMobileDataFilter {
        setOf(InetAddress.getByName("10.44.3.2"), InetAddress.getByName("2a01:598:1::7"))
    }

    private fun accepts(local: String?) = filter.accept(object : DummySession() {
        override fun getLocalAddress(): SocketAddress? = local?.let { InetSocketAddress(InetAddress.getByName(it), 2121) }
    })

    @Test
    fun onlyTheAddressesInTheMobileNetworkAreClosed() {
        assertEquals(false, accepts("10.44.3.2")) // private, and still the carrier's
        assertEquals(false, accepts("2a01:598:1::7"))
        assertEquals(false, accepts(null))
        assertEquals(true, accepts("192.168.2.40"))
        assertEquals(true, accepts("10.0.0.5")) // a home network of the same private range
        assertEquals(true, accepts("100.127.43.60")) // a VPN
        assertEquals(true, accepts("2003:e8:1::9")) // the home network's public IPv6
        assertEquals(true, accepts("127.0.0.1"))
    }
}
