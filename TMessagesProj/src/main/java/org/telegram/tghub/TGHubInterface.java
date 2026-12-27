package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

import java.util.concurrent.CopyOnWriteArraySet;

/**
 * "Внешний вид" and "Поведение" (Settings ▸ TGHub, spec docs/spec/interface.md): one value for the whole app, apart
 * from the official settings. The formatting functions ask often and from many threads, so the values are read from
 * memory; the preferences file is read once.
 */
public final class TGHubInterface {

    public enum Option {
        // Appearance
        NO_TAILS("removeMessageTail", true),
        HIDE_SHARE_BUTTON("hideShareButton", true),
        FORWARD_COUNT("showForwardCount", true),
        ONLINE_DOT("showOnlineIndicator", true),
        EARLY_POLL_RESULTS("pollResultsBeforeVoting", true),
        ZALGO_FILTER("filterZalgo", true),
        SECONDS("timeWithSeconds", true),
        EXACT_NUMBERS("exactNumbers", true),
        RELATIVE_LAST_SEEN("relativeLastSeen", false),
        HIDE_PHONE("hidePhoneNumber", false),
        // Behavior: the message menu's items, in the order of the settings
        MENU_COPY_PHOTO("menuCopyPhoto", true),
        MENU_SAVE("menuSave", true),
        MENU_REPEAT("menuRepeat", false),
        MENU_CLEAR("menuClear", false),
        MENU_EDIT_HISTORY("menuEditHistory", true),
        MENU_REPORT("menuReport", true),
        MENU_DETAILS("menuDetails", true),
        GROUP_MENU("groupMessageMenu", true),
        HIDE_ARCHIVE("hideArchive", false),
        ARCHIVE_ON_PULL("openArchiveOnPull", false),
        NO_UNARCHIVE_SWIPE("disableUnarchiveSwipe", true),
        INSTANT_NOTIFICATIONS("notificationsWithoutDelay", true),
        VIBRATION("inAppVibration", true),
        // "Онлайн и прочтение" (docs/spec/read-date-last-seen.md): the records themselves are each account's own
        SAVE_LAST_SEEN("saveLastSeen", false),
        SAVE_READ_DATES("saveReadDates", false);

        private final String key;
        private final boolean def;

        Option(String key, boolean def) {
            this.key = key;
            this.def = def;
        }
    }

    public static final Option[] MENU_ITEMS = {
        Option.MENU_COPY_PHOTO, Option.MENU_SAVE, Option.MENU_REPEAT, Option.MENU_CLEAR,
        Option.MENU_EDIT_HISTORY, Option.MENU_REPORT, Option.MENU_DETAILS
    };

    /** "Показывать ID и DC". */
    public static final int ID_HIDDEN = 0;
    public static final int ID_TELEGRAM_API = 1;
    public static final int ID_BOT_API = 2;

    private static final String PREFERENCES = "tghub_interface";
    private static final String KEY_ID_MODE = "showIdAndDc";

    private static final class Values {
        final boolean[] options = new boolean[Option.values().length];
        int idMode = ID_TELEGRAM_API;
    }

    private static volatile Values loaded;
    private static volatile int layoutVersion;

    private TGHubInterface() {
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static Values values() {
        final Values current = loaded;
        if (current != null) {
            return current;
        }
        synchronized (TGHubInterface.class) {
            if (loaded != null) {
                return loaded;
            }
            final Values values = new Values();
            final SharedPreferences preferences = ApplicationLoader.applicationContext != null ? preferences() : null;
            for (Option option : Option.values()) {
                values.options[option.ordinal()] = preferences != null ? preferences.getBoolean(option.key, option.def) : option.def;
            }
            if (preferences != null) {
                takeOver(preferences, values, Option.SAVE_LAST_SEEN, "last_seen");
                takeOver(preferences, values, Option.SAVE_READ_DATES, "read_dates");
                values.idMode = preferences.getInt(KEY_ID_MODE, ID_TELEGRAM_API);
                loaded = values;
            }
            return values;
        }
    }

    /** What each account used to have for itself: on if it was on in any. Once, so an account that comes later changes nothing. */
    private static void takeOver(SharedPreferences preferences, Values values, Option option, String name) {
        if (!preferences.contains(option.key)) {
            values.options[option.ordinal()] = TGHubHistorySettings.wasOnInAny(name);
            preferences.edit().putBoolean(option.key, values.options[option.ordinal()]).apply();
        }
    }

    public static boolean is(Option option) {
        return values().options[option.ordinal()];
    }

    public static void set(Option option, boolean value) {
        values().options[option.ordinal()] = value;
        preferences().edit().putBoolean(option.key, value).apply();
        if (option.ordinal() <= Option.HIDE_PHONE.ordinal()) {
            redraw();
        } else if (option == Option.HIDE_ARCHIVE) {
            reloadDialogs();
        } else if (option == Option.SAVE_LAST_SEEN || option == Option.SAVE_READ_DATES) {
            TGHubTimes.refresh();
        }
        changed(option.key);
    }

    public static int idMode() {
        return values().idMode;
    }

    public static void setIdMode(int mode) {
        values().idMode = mode;
        preferences().edit().putInt(KEY_ID_MODE, mode).apply();
        redraw();
        changed(KEY_ID_MODE);
    }

    /** Hears of every change, with the value's key (docs/spec/interface.md, "Ключи"); on the thread of the change. */
    public interface Listener {
        void onChanged(String key);
    }

    private static final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    public static void addListener(Listener listener) {
        listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private static void changed(String key) {
        for (Listener listener : listeners) {
            listener.onChanged(key);
        }
    }

    public static int enabledMenuItems() {
        int count = 0;
        for (Option option : MENU_ITEMS) {
            if (is(option)) {
                count++;
            }
        }
        return count;
    }

    /** Grows when an appearance setting changes: a message laid out under another value is laid out again. */
    public static int layoutVersion() {
        return layoutVersion;
    }

    /** Draws the open lists and chats again; the screen on top stays as it is. */
    private static void redraw() {
        layoutVersion++;
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface));
    }

    /** The archive's row came or went. */
    private static void reloadDialogs() {
        AndroidUtilities.runOnUIThread(() -> {
            for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                if (UserConfig.getInstance(account).isClientActivated()) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
            }
        });
    }
}
