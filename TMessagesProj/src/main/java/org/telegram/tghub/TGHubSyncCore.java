package org.telegram.tghub;

import org.telegram.tghub.sync.Host;

/**
 * TGHub: the TGHub Sync client core (Rust, https://github.com/rozovm3/tghub-sync-core) linked into libtmessages
 * through the tgrust bundle. Its engine has no network, clock or storage: {@link Host} gives it those.
 */
public final class TGHubSyncCore {

    /** The C ABI this client was written against (TGSYNC_ABI_VERSION in tghub_sync.h). */
    public static final int ABI_VERSION = 3;

    private static Boolean usable;

    private TGHubSyncCore() {
    }

    /** Whether it is the core this client knows and its cryptography gives the known answers here. Found out once. */
    public static synchronized boolean usable() {
        if (usable == null) {
            usable = nativeAbiVersion() == ABI_VERSION && nativeSelfTest() == 0;
        }
        return usable;
    }

    public static String version() {
        return nativeVersion();
    }

    /** A new engine, or null. One thread at a time. */
    static Host.Engine open(long user, byte[] server) {
        final long engine = usable() ? nativeOpen(user, server) : 0;
        return engine == 0 ? null : new Host.Engine() {
            private long handle = engine;

            @Override
            public synchronized int load(byte[] key, byte[] value) {
                return handle == 0 ? Host.BROKEN : nativeLoad(handle, key, value);
            }

            @Override
            public synchronized int call(long now, byte[] random, byte[] command, byte[][] output) {
                return handle == 0 ? Host.BROKEN : nativeCall(handle, now, random, command, output);
            }

            @Override
            public synchronized void close() {
                nativeClose(handle);
                handle = 0;
            }
        };
    }

    private static native int nativeAbiVersion();

    private static native String nativeVersion();

    private static native int nativeSelfTest();

    private static native long nativeOpen(long user, byte[] server);

    private static native int nativeLoad(long engine, byte[] key, byte[] value);

    private static native int nativeCall(long engine, long now, byte[] random, byte[] command, byte[][] output);

    private static native void nativeClose(long engine);
}
