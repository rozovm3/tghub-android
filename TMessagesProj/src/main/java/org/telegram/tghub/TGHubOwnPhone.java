package org.telegram.tghub;

import android.text.TextUtils;

import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

/**
 * "Скрыть номер телефона": the user's own number on this device's screens. Signing in, changing the number and
 * sending one's own contact show it still; other people's numbers are never touched.
 */
public final class TGHubOwnPhone {

    private TGHubOwnPhone() {
    }

    public static boolean isHidden() {
        return TGHubInterface.is(TGHubInterface.Option.HIDE_PHONE);
    }

    /** In place of the number: the username, or "Number hidden". */
    public static String substitute(TLRPC.User self) {
        final String username = UserObject.getPublicUsername(self);
        return TextUtils.isEmpty(username) ? TGHubStrings.phoneHidden() : "@" + username;
    }

    /** The profile's phone row next to the username's row: not twice the same. */
    public static boolean hidesProfileRow(TLRPC.User user) {
        return isHidden() && UserObject.isUserSelf(user) && !TextUtils.isEmpty(UserObject.getPublicUsername(user));
    }

    /** "Is this your number?": the country code and the last two digits are enough to recognize it. */
    public static String forCheck(String phone) {
        final String formatted = PhoneFormat.getInstance().format("+" + phone);
        if (!isHidden() || formatted == null) {
            return formatted;
        }
        int codeEnd = formatted.indexOf(' ');
        if (codeEnd < 0) {
            codeEnd = Math.min(2, formatted.length());
        }
        final StringBuilder masked = new StringBuilder(formatted);
        int shown = 2;
        for (int i = masked.length() - 1; i >= codeEnd; i--) {
            if (Character.isDigit(masked.charAt(i))) {
                if (shown > 0) {
                    shown--;
                } else {
                    masked.setCharAt(i, '•');
                }
            }
        }
        return masked.toString();
    }
}
