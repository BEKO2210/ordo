/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ftpserver

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetAddress
import java.net.InetSocketAddress
import org.apache.ftpserver.ipfilter.SessionFilter
import org.apache.mina.core.session.IoSession

/**
 * The server listens on every address of the phone, the one in the mobile network included. A connection that came in
 * there is refused. Judged by the phone's own address, not the client's: carriers hand out private addresses too, and
 * a client over a VPN or with a public IPv6 address in the home network must keep working.
 */
internal class NoMobileDataFilter(private val mobileAddresses: () -> Set<InetAddress>) : SessionFilter {
    override fun accept(session: IoSession): Boolean {
        val local = (session.localAddress as? InetSocketAddress)?.address ?: return false
        return local !in mobileAddresses()
    }
}

/** The phone's own addresses in the mobile network. A VPN on top of it is a network of its own and not one of them. */
@Suppress("DEPRECATION")
internal fun ConnectivityManager.mobileAddresses(): Set<InetAddress> =
    allNetworks.filter { network ->
        getNetworkCapabilities(network)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } == true
    }.flatMapTo(mutableSetOf()) { network ->
        getLinkProperties(network)?.linkAddresses.orEmpty().map { it.address }
    }
