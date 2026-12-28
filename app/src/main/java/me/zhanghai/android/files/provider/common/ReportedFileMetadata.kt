/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

internal interface ReportedFileMetadata {
    val reportedSize: Long?
    val hasLastModifiedTime: Boolean
}
