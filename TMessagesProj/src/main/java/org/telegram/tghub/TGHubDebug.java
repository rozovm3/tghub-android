package org.telegram.tghub;

/**
 * TGHub: Telegram's developer switches that TGHub builds never offer, debug builds included. Compile-time constants.
 */
public final class TGHubDebug {

    /**
     * Telegram's test servers ("Test backend" on the phone number screen, "Switch backend" in the debug part of the
     * profile): for Telegram's developers, with test accounts of their own. TGHub always uses the production servers.
     */
    public static final boolean TEST_BACKEND = false;

    private TGHubDebug() {
    }
}
