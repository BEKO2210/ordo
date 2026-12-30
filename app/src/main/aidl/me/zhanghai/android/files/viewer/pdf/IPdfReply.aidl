/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf;

// The only thing that comes back into the app from the process that reads a stranger's file: numbers, nothing to unpack.
oneway interface IPdfReply {
    void done(int result, int height);
}
