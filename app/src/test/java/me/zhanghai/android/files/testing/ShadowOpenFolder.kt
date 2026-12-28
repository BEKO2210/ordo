/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import java.io.FileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLinux

/**
 * Opening a folder works on every phone. Robolectric opens it like a file and answers EIO, which means a dead drive to
 * Ordo: a move then keeps its source. For all tests, see robolectric.properties.
 */
@Implements(className = "libcore.io.Linux", isInAndroidSdk = false)
class ShadowOpenFolder : ShadowLinux() {
    @Implementation
    public override fun open(path: String, flags: Int, mode: Int): FileDescriptor =
        when {
            File(path).isDirectory -> FileDescriptor()
            // Robolectric says EIO here as well.
            flags and OsConstants.O_CREAT == 0 && !File(path).exists() -> throw ErrnoException("open", OsConstants.ENOENT)
            else -> super.open(path, flags, mode)
        }
}
