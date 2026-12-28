/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Robolectric's Linux shadow uses RandomAccessFile for open(), which rejects directories with EIO.
 * Its older Posix shadow does not implement open() and returns null instead.
 * Use real host directory channels for open/fsync/close; leave all other Os operations to Robolectric.
 * The syscall tests can still select their logging/fault-injection ShadowFolderSync explicitly.
 */
@Implements(Os.class)
public class ShadowDirectoryOs {
    private static final Map<FileDescriptor, FileChannel> directories = new ConcurrentHashMap<>();

    @Implementation
    protected static FileDescriptor open(String path, int flags, int mode) throws ErrnoException {
        Path directory = Paths.get(path);
        if ((flags & OsConstants.O_ACCMODE) != OsConstants.O_RDONLY || !Files.isDirectory(directory)) {
            try {
                return Shadow.directlyOn(Os.class, "open", ClassParameter.from(String.class, path),
                        ClassParameter.from(int.class, flags), ClassParameter.from(int.class, mode));
            } catch (RuntimeException e) {
                // directlyOn invokes reflectively and wraps checked exceptions. Preserve the Os API.
                if (e.getCause() instanceof ErrnoException) throw (ErrnoException) e.getCause();
                throw e;
            }
        }
        try {
            FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ);
            FileDescriptor fd = new FileDescriptor();
            directories.put(fd, channel);
            return fd;
        } catch (IOException e) {
            throw new ErrnoException("open", OsConstants.EIO, e);
        }
    }

    @Implementation
    protected static void fsync(FileDescriptor fd) throws ErrnoException {
        FileChannel channel = directories.get(fd);
        if (channel == null) {
            Shadow.directlyOn(Os.class, "fsync", ClassParameter.from(FileDescriptor.class, fd));
            return;
        }
        try {
            channel.force(true);
        } catch (IOException e) {
            throw new ErrnoException("fsync", OsConstants.EIO, e);
        }
    }

    @Implementation
    protected static void close(FileDescriptor fd) throws ErrnoException {
        FileChannel channel = directories.remove(fd);
        if (channel == null) {
            Shadow.directlyOn(Os.class, "close", ClassParameter.from(FileDescriptor.class, fd));
            return;
        }
        try {
            channel.close();
        } catch (IOException e) {
            throw new ErrnoException("close", OsConstants.EIO, e);
        }
    }

    @Resetter
    public static void reset() throws IOException {
        try {
            for (FileChannel channel : directories.values()) {
                channel.close();
            }
        } finally {
            directories.clear();
        }
    }
}
