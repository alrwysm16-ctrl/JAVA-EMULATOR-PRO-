package com.example.j2me.cldc;

import com.example.j2me.runtime.J2meRuntimeHost;

import java.io.InputStream;

/**
 * Target of ASM bytecode rewrites for J2ME CLDC methods:
 * - Class.getResourceAsStream
 * - Class.forName
 * - System.getProperty / System.exit / System.gc
 * - Runtime.exit / Runtime.gc / Runtime.freeMemory / Runtime.totalMemory
 */
public final class CldcBridge {

    private CldcBridge() {}

    public static InputStream getResourceAsStream(Class<?> caller, String rawPath) {
        if (rawPath == null) return null;
        String callerName = caller != null ? caller.getName() : null;
        J2meRuntimeHost.INSTANCE.setLastActiveTrace("getResourceAsStream(" + rawPath + ")");
        InputStream stream = J2meRuntimeHost.INSTANCE.openResourceStream(rawPath, callerName);
        if (stream != null) {
            return stream;
        }
        if (caller != null) {
            try {
                return caller.getResourceAsStream(rawPath);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static Class<?> forName(String className) throws ClassNotFoundException {
        if (className == null) throw new ClassNotFoundException("null");
        J2meRuntimeHost.INSTANCE.setLastActiveTrace("Class.forName(" + className + ")");
        ClassLoader cl = J2meRuntimeHost.INSTANCE.getActiveClassLoader();
        if (cl != null) {
            try {
                return Class.forName(className, true, cl);
            } catch (ClassNotFoundException ignored) {
            }
        }
        return Class.forName(className);
    }

    public static String getProperty(String key) {
        if (key == null) return null;
        return J2meRuntimeHost.INSTANCE.getSystemProperty(key);
    }

    public static void exit(int code) {
        J2meRuntimeHost.INSTANCE.notifyMidletExited("System.exit(" + code + ")");
    }

    public static void gc() {
        System.gc();
    }

    public static void runtimeExit(Runtime ignored, int code) {
        exit(code);
    }

    public static void runtimeGc(Runtime ignored) {
        System.gc();
    }

    public static long freeMemory(Runtime runtime) {
        long virtualBytes = Math.max(4L, J2meRuntimeHost.INSTANCE.getActiveConfig().getVirtualMemoryMb()) * 1024L * 1024L;
        if (runtime != null) {
            long realFree = runtime.freeMemory();
            return Math.min(virtualBytes, Math.max(realFree, virtualBytes / 2L));
        }
        return virtualBytes / 2L;
    }

    public static long totalMemory(Runtime runtime) {
        long virtualBytes = Math.max(4L, J2meRuntimeHost.INSTANCE.getActiveConfig().getVirtualMemoryMb()) * 1024L * 1024L;
        if (runtime != null) {
            return Math.max(virtualBytes, runtime.totalMemory());
        }
        return virtualBytes;
    }
}
