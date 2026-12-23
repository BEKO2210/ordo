/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java8.nio.file.FileSystemException

/** A file that changed while it was moved: it stays where it is, since what is still being written would be lost. */
class FileInUseException(file: String?) : FileSystemException(file, null, "The file changed while it was being moved")
