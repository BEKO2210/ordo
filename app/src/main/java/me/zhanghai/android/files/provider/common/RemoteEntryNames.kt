/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

/**
 * A directory entry name from a remote server that is safe to resolve under the listed folder.
 * Rejects empty names, `.` / `..`, and anything with `/` or NUL that would climb or jump paths.
 */
fun isSafeRemoteEntryName(name: String): Boolean =
    name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name
