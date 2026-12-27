package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

/**
 * The account's TGHub data goes with the account: on logout ({@code MessagesController.performLogout}, where Telegram
 * wipes the account's own data) the TGHub settings, the "Message saving" settings and the v1.1 marks of its user are
 * erased; the message history and the chat exceptions go with {@code tghub.db} ({@link TGHubHistory#wipe}).
 */
public final class TGHubAccount {

    /** The preferences kept per user, keyed "{@code <userId>_<name>}". */
    private static final String[] PREFERENCES = {"tghub_ghost", "tghub_history", "tghub_seen", "tghub_sync"};

    private TGHubAccount() {
    }

    /** Hook in {@code performLogout}, before the account's user id is cleared. */
    public static void onLogout(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) {
            return;
        }
        TGHubAccountOrder.forget(userId);
        TGHubReadDates.forgetContact(userId);
        final String prefix = userId + "_";
        for (String name : PREFERENCES) {
            final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE);
            final SharedPreferences.Editor editor = preferences.edit();
            for (String key : preferences.getAll().keySet()) {
                if (key.startsWith(prefix)) {
                    editor.remove(key);
                }
            }
            editor.commit();
        }
    }
}
