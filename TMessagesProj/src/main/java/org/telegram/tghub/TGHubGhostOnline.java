package org.telegram.tghub;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.tl.TL_account;

/**
 * TGHub Ghost Mode, online. While "don't send online" is on, {@code MessagesController.updateTimerProc}
 * sends no {@code account.updateStatus} at all: opening the app sends neither online nor its
 * repeats, nor offline when the app is closed. MTProto pings and the connection itself are not
 * touched (the native network layer sends no status of its own).
 */
public final class TGHubGhostOnline {

    private TGHubGhostOnline() {
    }

    public static boolean holdsPresence(int account) {
        return TGHubGhostMode.getInstance(account).dontSendOnline();
    }

    /** One "offline": "Don't send online" turned on while the app is open, "Go offline automatically". */
    static void sendOffline(int account) {
        final TL_account.updateStatus req = new TL_account.updateStatus();
        req.offline = true;
        ConnectionsManager.getInstance(account).sendRequest(req, null);
    }
}
