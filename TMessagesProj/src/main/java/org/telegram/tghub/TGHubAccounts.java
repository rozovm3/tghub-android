package org.telegram.tghub;

import org.telegram.messenger.ApplicationLoader;

/**
 * TGHub: the system account (contacts sync) and the contact data types are the app's own, named after its
 * application id, not Telegram's "org.telegram.messenger": with the same account type Android gives the account to
 * whichever app was installed first, and contact actions would open either app. The XML side of it (res/xml auth,
 * sync_contacts, contacts, auth_menu) takes the same names from strings tghub.gradle generates per build type.
 */
public final class TGHubAccounts {

    private TGHubAccounts() {
    }

    /** The system account type: the application id. */
    public static String accountType() {
        return ApplicationLoader.applicationContext.getPackageName();
    }

    /** The contact data type of {@code kind}: "profile", "call" or "call.video". */
    public static String mimeType(String kind) {
        return "vnd.android.cursor.item/vnd." + accountType() + ".android." + kind;
    }
}
