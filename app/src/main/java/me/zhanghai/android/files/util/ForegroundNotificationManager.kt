/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import androidx.core.app.ServiceCompat
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.compat.stopForegroundCompat

class ForegroundNotificationManager(private val service: Service) {
    private val notifications = mutableMapOf<Int, Notification>()

    private var foregroundId = 0

    // An update still in flight on a worker when its job ended or the service was destroyed would
    // post a notification that nobody removes. Checked under the lock that removes it.
    // shortcut: one Int per ended job for the life of the service; prune if ids are ever reused.
    private val endedIds = mutableSetOf<Int>()

    private var isDestroyed = false

    @SuppressLint("MissingPermission")
    fun notify(id: Int, notification: Notification) {
        synchronized(notifications) {
            if (isDestroyed || id in endedIds) {
                return
            }
            if (notifications.isEmpty()) {
                startForeground(id, notification)
                notifications[id] = notification
            } else {
                if (id == foregroundId) {
                    service.startForeground(id, notification)
                } else {
                    notificationManager.notify(id, notification)
                }
                notifications[id] = notification
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startForeground(id: Int, notification: Notification) {
        try {
            service.startForeground(id, notification)
            foregroundId = id
        } catch (e: IllegalStateException) {
            // Android 12+ refuses it once the app is in the background. The job goes on as long as it can.
            e.printStackTrace()
            notificationManager.notify(id, notification)
        }
    }

    fun notifyIfAbsent(id: Int, createNotification: () -> Notification) {
        synchronized(notifications) {
            if (id !in notifications) {
                notify(id, createNotification())
            }
        }
    }

    fun cancel(id: Int) {
        synchronized(notifications) {
            endedIds += id
            if (id !in notifications) {
                return
            }
            if (id == foregroundId) {
                if (notifications.size == 1) {
                    service.stopForegroundCompat(ServiceCompat.STOP_FOREGROUND_REMOVE)
                    notifications -= id
                    foregroundId = 0
                } else {
                    notifications.entries.find { it.key != id }!!.let {
                        foregroundId = 0
                        startForeground(it.key, it.value)
                    }
                    notificationManager.cancel(id)
                    notifications -= id
                }
            } else {
                notificationManager.cancel(id)
                notifications -= id
            }
        }
    }

    /** For the service's onDestroy: the system removes only the foreground notification by itself. */
    fun destroy() {
        synchronized(notifications) {
            isDestroyed = true
            service.stopForegroundCompat(ServiceCompat.STOP_FOREGROUND_REMOVE)
            notifications.keys.forEach { notificationManager.cancel(it) }
            notifications.clear()
            foregroundId = 0
        }
    }
}
