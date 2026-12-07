/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.StrictMode
import me.zhanghai.android.files.app.powerManager
import me.zhanghai.android.files.app.wifiManager

class WakeWifiLock(tag: String) {
    private val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
        .apply { setReferenceCounted(false) }
    private val wifiLock =
        wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, tag)
            .apply { setReferenceCounted(false) }

    var isAcquired: Boolean = false
        set(value) {
            if (field == value) {
                return
            }
            // Samsung's PowerManager reads from disk on the calling thread (up to ~160 ms, Galaxy A15): the
            // platform's read, so only these calls pass StrictMode.
            val oldPolicy = StrictMode.allowThreadDiskReads()
            try {
                if (value) {
                    wakeLock.acquire()
                    wifiLock.acquire()
                } else {
                    wifiLock.release()
                    wakeLock.release()
                }
            } finally {
                StrictMode.setThreadPolicy(oldPolicy)
            }
            field = value
        }
}
