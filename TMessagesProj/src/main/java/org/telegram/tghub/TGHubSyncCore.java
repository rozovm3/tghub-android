package org.telegram.tghub;

/**
 * TGHub: the TGHub Sync client core (Rust, https://github.com/rozovm3/tghub-sync-core) linked into libtmessages
 * through the tgrust bundle. Stage 0.5 only proves the integration: version, ABI and a known-answer self-test.
 */
public final class TGHubSyncCore {

    /** The C ABI this client was written against (TGSYNC_ABI_VERSION in tghub_sync.h). */
    public static final int ABI_VERSION = 1;

    private static String status;

    private TGHubSyncCore() {
    }

    /** "0.1.0" with the self-test result, computed once: the line under Settings ▸ TGHub. */
    public static synchronized String status() {
        if (status == null) {
            final int abi = nativeAbiVersion();
            if (abi != ABI_VERSION) {
                status = "TGHub Sync core: ABI " + abi + " ≠ " + ABI_VERSION;
            } else {
                final int failure = nativeSelfTest();
                status = "TGHub Sync core " + nativeVersion() + (failure == 0 ? " · self-test OK" : " · self-test failed: " + failure);
            }
        }
        return status;
    }

    private static native int nativeAbiVersion();

    private static native String nativeVersion();

    private static native int nativeSelfTest();
}
