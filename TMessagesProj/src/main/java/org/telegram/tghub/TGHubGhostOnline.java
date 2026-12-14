package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

/**
 * TGHub Ghost Mode, online. While "don't send online" is on, {@code MessagesController.updateTimerProc}
 * sends no {@code account.updateStatus} at all: opening the app sends neither online nor its
 * repeats, nor offline when the app is closed. MTProto pings and the connection itself are not
 * touched (the native network layer sends no status of its own).
 *
 * <p>The user's own status: Telegram shows itself as "online" whenever the app is open (it would be sending online).
 * Meanwhile TGHub shows what others see instead: the status the server last gave for the user (users and
 * {@code updateUserStatus}, kept in the user object as for anyone), and after an offline TGHub itself sends, that
 * offline. No extra requests.
 */
public final class TGHubGhostOnline {

    private TGHubGhostOnline() {
    }

    public static boolean holdsPresence(int account) {
        return TGHubGhostMode.getInstance(account).dontSendOnline();
    }

    /** Whether the user's own status shows as the server has it (not Telegram's local "online"). */
    public static boolean showsServerSelfStatus(int account) {
        return holdsPresence(account);
    }

    /** One "offline": "Don't send online" turned on while the app is open, "Go offline automatically". */
    static void sendOffline(int account) {
        final TL_account.updateStatus req = new TL_account.updateStatus();
        req.offline = true;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLRPC.TL_boolTrue) {
                AndroidUtilities.runOnUIThread(() -> showOwnOffline(account));
            }
        });
    }

    /** What others now see: offline, last seen now (in memory only, as a server update would set it; it need not
     * echo our own status to this session). */
    private static void showOwnOffline(int account) {
        final TLRPC.User self = MessagesController.getInstance(account).getUser(UserConfig.getInstance(account).getClientUserId());
        if (self == null) {
            return;
        }
        final TLRPC.TL_userStatusOffline status = new TLRPC.TL_userStatusOffline();
        status.expires = ConnectionsManager.getInstance(account).getCurrentTime();
        self.status = status;
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_STATUS);
    }
}
