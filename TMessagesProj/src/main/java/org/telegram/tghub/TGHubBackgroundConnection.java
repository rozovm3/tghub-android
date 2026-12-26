package org.telegram.tghub;

import org.telegram.tgnet.ConnectionsManager;

/**
 * "Работать в фоне" ({@link TGHubBackground}): the connection to Telegram stays while nobody looks at TGHub, so that
 * what is deleted or edited in chats without notifications arrives as well. tgnet keeps it
 * ({@code ConnectionsManager::keepsConnection}).
 *
 * <p>For Telegram the user stays offline: the application remains "paused" ({@code getPauseTime}), no status is sent
 * and none is changed here. With the switch off nothing of this class acts.
 *
 * <p>Each account that is logged in has a connection of its own; those that are not on the screen are paused for
 * Telegram even while TGHub is open, and are kept in the same way.
 */
public final class TGHubBackgroundConnection {

    private TGHubBackgroundConnection() {
    }

    /** Hook in {@code ConnectionsManager.init}; and whenever the switch moves. */
    public static void apply(int account) {
        ConnectionsManager.native_setKeepConnected(account, TGHubBackground.isOn());
    }
}
