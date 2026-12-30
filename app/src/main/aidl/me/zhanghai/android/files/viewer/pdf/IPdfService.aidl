/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;

// Positive result = page count, point width (height in the reply), success, or a number of entries + 1.
// A bundle for pixels, text or lists holds one SharedMemory or, before API 27, one ashmem descriptor.
oneway interface IPdfService {
    void open(in ParcelFileDescriptor file, in byte[] password, boolean preview, in ResultReceiver reply);
    void pageSize(int index, boolean preview, in ResultReceiver reply);
    // The page measured last: its links, then the part at x, y of it at its full size, which closes it.
    void links(in Bundle memory, in ResultReceiver reply);
    void draw(in Bundle pixels, int width, int height, int x, int y, int fullWidth, int fullHeight, int color, boolean preview, in ResultReceiver reply);
    void text(int index, in Bundle memory, in ResultReceiver reply);
    void sizes(in Bundle memory, in ResultReceiver reply);
    void outline(in Bundle memory, in ResultReceiver reply);
    void release(in ResultReceiver reply);
    void abort();
}
