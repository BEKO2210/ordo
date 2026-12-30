/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;

// Positive result = page count, point width (height in the reply), success, or number of characters + 1.
// The bundle for pixels or text (PDF_TEXT_BYTES) holds one SharedMemory or, before API 27, one ashmem descriptor.
oneway interface IPdfService {
    void open(in ParcelFileDescriptor file, boolean preview, in ResultReceiver reply);
    void pageSize(int index, boolean preview, in ResultReceiver reply);
    void draw(in Bundle pixels, int width, int height, int color, boolean preview, in ResultReceiver reply);
    void text(int index, in Bundle memory, in ResultReceiver reply);
    void release(in ResultReceiver reply);
    void abort();
}
