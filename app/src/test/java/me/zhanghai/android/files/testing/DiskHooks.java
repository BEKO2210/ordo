/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing;

import static net.bytebuddy.matcher.ElementMatchers.isAbstract;
import static net.bytebuddy.matcher.ElementMatchers.isNative;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.none;
import static net.bytebuddy.matcher.ElementMatchers.not;

import java.util.function.Consumer;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;

/**
 * Tells about every change the JVM makes on the disk and every read of a file, right before it is made: java.io and
 * java.nio alike, whoever calls them. Without a listener (always, but in {@link DiskSteps}) it does nothing.
 */
final class DiskHooks {
    /** The system property that holds the listener: the one place both the JDK's classes and a test's sandbox see. */
    static final String LISTENER = "ordo.disk.listener";
    private static final String INSTALLED = "ordo.disk.installed";

    private DiskHooks() {}

    static synchronized void install() {
        // Once per JVM, not per Robolectric sandbox: the JDK's classes are the same for all of them.
        if (System.getProperties().putIfAbsent(INSTALLED, "true") != null) return;
        try {
            // Reflection: its return type is in no Android class library, so javac could not compile the call.
            Class.forName("net.bytebuddy.agent.ByteBuddyAgent").getMethod("install").invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        new AgentBuilder.Default()
            .disableClassFormatChanges()
            .ignore(none())
            .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter() {
                @Override
                public void onError(String name, ClassLoader loader, net.bytebuddy.utility.JavaModule module,
                    boolean loaded, Throwable error) {
                    throw new IllegalStateException("Cannot hook " + name, error);
                }
            })
            .type(namedOneOf("java.io.File", "java.io.FileInputStream", "java.io.FileOutputStream", "java.io.RandomAccessFile",
                "java.io.FileDescriptor", "sun.nio.ch.FileChannelImpl", "sun.nio.fs.UnixNativeDispatcher"))
            .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(
                type.getSimpleName().equals("FileDescriptor") ? Sync.class : Step.class).on(
                not(isNative()).and(not(isAbstract())).and(namedOneOf(methods(type.getSimpleName()))))))
            .installOnByteBuddyAgent();
    }

    private static String[] methods(String type) {
        switch (type) {
            case "File": return new String[] {"createNewFile", "delete", "mkdir", "renameTo", "setLastModified"};
            case "FileDescriptor": return new String[] {"sync"};
            case "FileInputStream": return new String[] {"read"};
            case "FileChannelImpl": return new String[] {"read", "write", "truncate", "force"};
            case "UnixNativeDispatcher":
                return new String[] {"open", "rename", "unlink", "rmdir", "mkdir", "link", "symlink"};
            default: return new String[] {"open", "write", "setLength"};
        }
    }

    /** Copied into the JDK's methods: it may only use what the JDK's own class loader knows. */
    static final class Step {
        /** The listener throws to let the call fail; where the JDK answers "false" instead, it fills the third place. */
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings("unchecked")
        static boolean enter(@Advice.Origin("#t.#m") String method, @Advice.AllArguments Object[] arguments) {
            Object listener = System.getProperties().get("ordo.disk.listener");
            if (!(listener instanceof Consumer)) return false;
            Object[] call = new Object[] {method, arguments, null};
            ((Consumer<Object[]>) listener).accept(call);
            return call[2] != null;
        }
    }

    /** As {@link Step}, with the number of the descriptor: only so it can be told which file is synced. */
    static final class Sync {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings("unchecked")
        static boolean enter(@Advice.Origin("#t.#m") String method, @Advice.FieldValue("fd") int descriptor) {
            Object listener = System.getProperties().get("ordo.disk.listener");
            if (!(listener instanceof Consumer)) return false;
            Object[] call = new Object[] {method, new Object[] {descriptor}, null};
            ((Consumer<Object[]>) listener).accept(call);
            return call[2] != null;
        }
    }
}
