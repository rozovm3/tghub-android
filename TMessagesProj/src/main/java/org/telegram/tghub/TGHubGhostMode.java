package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

/**
 * TGHub Ghost Mode: the settings of one account and the checks the hooks ask.
 *
 * <p>Stored per account in the app's private storage, next to Telegram's own per-account settings,
 * and keyed by the account's user id, so an account that later logs into the same slot does not
 * inherit them. With nothing switched on the client behaves exactly as upstream ("Read on
 * interaction" is on by default, as in AyuGram, but acts only while reads are held back).
 * The settings screen mirrors AyuGram's: one "Ghost Mode N/5" switch over the options below it.
 * Behaviour and tests: docs/spec/ghost-mode.md in the TGHub repository.
 */
public final class TGHubGhostMode {

    /** The options the "Ghost Mode N/N" switch turns on and off together (unless locked). */
    public enum Option {
        READ_MESSAGES("read"),
        READ_STORIES("stories"),
        ONLINE("online"),
        TYPING("typing"),
        OFFLINE("offline");

        final String key;

        Option(String key) {
            this.key = key;
        }
    }

    /** When messages go out without a notification sound. */
    public static final int SILENT_NEVER = 0;
    public static final int SILENT_IN_GHOST_MODE = 1;
    public static final int SILENT_ALWAYS = 2;

    private static final String PREFERENCES = "tghub_ghost";
    private static final String KEY_READ_AFTER_ACTION = "readAfterAction";
    private static final String KEY_SCHEDULED = "scheduled";
    private static final String KEY_SILENT = "silent";
    private static final String KEY_SUGGEST_STORIES = "suggestStories";
    private static final String KEY_SHOW_IN_TITLE = "showInTitle";
    private static final String KEY_LOCKED = "locked_";

    private static final TGHubGhostMode[] instances = new TGHubGhostMode[UserConfig.MAX_ACCOUNT_COUNT];

    public static TGHubGhostMode getInstance(int account) {
        TGHubGhostMode instance = instances[account];
        if (instance == null) {
            synchronized (TGHubGhostMode.class) {
                instance = instances[account];
                if (instance == null) {
                    instances[account] = instance = new TGHubGhostMode(account);
                }
            }
        }
        return instance;
    }

    private final int account;
    private long loadedUserId = -1;
    private final boolean[] values = new boolean[Option.values().length];
    private final boolean[] locked = new boolean[Option.values().length];
    private boolean readAfterAction = true;
    private boolean useScheduledMessages;
    private int sendWithoutSound = SILENT_NEVER;
    private boolean suggestForStories;
    private boolean showInTitle = true;
    /** Turned off by another device: until the user does something here nothing that was held back goes out. */
    private final boolean[] held = new boolean[Option.values().length];
    private static volatile boolean anyHeld;
    /** A press that brings Ghost Mode back must not be the action that lets things out. */
    private static final long RELEASE_AFTER = 1000;

    private TGHubGhostMode(int account) {
        this.account = account;
    }

    /** What is set is on the disk when this returns, also what was only on its way there. */
    static void flush() {
        preferences().edit().commit();
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static String key(long userId, String name) {
        return userId + "_" + name;
    }

    /** Reads the settings of the account's current user, the first time and after a login. */
    private synchronized long load() {
        long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId != loadedUserId) {
            SharedPreferences preferences = preferences();
            boolean user = userId != 0;
            for (Option option : Option.values()) {
                values[option.ordinal()] = user && preferences.getBoolean(key(userId, option.key), false);
                locked[option.ordinal()] = user && preferences.getBoolean(key(userId, KEY_LOCKED + option.key), false);
            }
            readAfterAction = !user || preferences.getBoolean(key(userId, KEY_READ_AFTER_ACTION), true);
            useScheduledMessages = user && preferences.getBoolean(key(userId, KEY_SCHEDULED), false);
            sendWithoutSound = user ? preferences.getInt(key(userId, KEY_SILENT), SILENT_NEVER) : SILENT_NEVER;
            suggestForStories = user && preferences.getBoolean(key(userId, KEY_SUGGEST_STORIES), false);
            showInTitle = !user || preferences.getBoolean(key(userId, KEY_SHOW_IN_TITLE), true);
            java.util.Arrays.fill(held, false);
            loadedUserId = userId;
        }
        return userId;
    }

    public synchronized boolean isEnabled(Option option) {
        load();
        return values[option.ordinal()];
    }

    public synchronized int enabledCount() {
        load();
        int count = 0;
        for (boolean value : values) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    /** The user turns it on, for all devices of TGHub Sync, or off, for this one. */
    public void setEnabled(Option option, boolean enabled) {
        setEnabled(option, enabled, false);
    }

    /** {@code everywhere}: off on the user's other devices too, if TGHub Sync is connected. On always goes to all. */
    public void setEnabled(Option option, boolean enabled, boolean everywhere) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return;
        }
        final boolean changed = put(option, enabled, false);
        // Also if it is on here already: it may be off on another device alone
        TGHubSync.onGhostHere(account, option.ordinal(), enabled, enabled || everywhere);
        if (changed && option == Option.ONLINE && enabled) {
            TGHubGhostOnline.sendOffline(account);
        }
    }

    /** Returns whether it was different. {@code quietly}: what is turned off holds until the user does something. */
    private boolean put(Option option, boolean enabled, boolean quietly) {
        long userId;
        synchronized (this) {
            userId = load();
            if (userId == 0 || values[option.ordinal()] == enabled) {
                return false;
            }
            values[option.ordinal()] = enabled;
            held[option.ordinal()] = quietly && !enabled;
            if (held[option.ordinal()]) {
                anyHeld = true;
            }
        }
        preferences().edit().putBoolean(key(userId, option.key), enabled).apply();
        notifyChanged();
        if (option == Option.READ_MESSAGES) {
            TGHubSeen.refresh(account); // v1.1: the counters show by the new state
        }
        return true;
    }

    // --- TGHub Sync: nothing of this sends anything to Telegram ---

    /** Another device has turned it on, or off. */
    void setFromSync(Option option, boolean enabled) {
        put(option, enabled, true);
    }

    /** The user keeps what another device has turned off: on this device only. */
    void keepOn(java.util.List<Integer> items) {
        for (int item : items) {
            final Option option = Option.values()[item];
            final boolean released;
            synchronized (this) {
                released = !held[item];
            }
            if (put(option, true, false)) {
                TGHubSync.onGhostHere(account, item, true, false);
                if (released && option == Option.ONLINE) {
                    TGHubGhostOnline.sendOffline(account); // the user has been shown online meanwhile
                }
            }
        }
    }

    /** Whether this is held back: it is on, or was turned off by another device and the user has done nothing since. */
    private synchronized boolean holds(Option option) {
        load();
        return values[option.ordinal()] || held[option.ordinal()];
    }

    /** Hook in {@code LaunchActivity}: the user touches the screen or presses a key. */
    public static void onUserInteraction() {
        if (!anyHeld) {
            return;
        }
        anyHeld = false;
        for (TGHubGhostMode instance : instances) {
            if (instance != null) {
                instance.release();
            }
        }
    }

    private void release() {
        final boolean[] now;
        synchronized (this) {
            boolean any = false;
            for (boolean value : held) {
                any |= value;
            }
            if (!any) {
                return;
            }
            now = held.clone();
        }
        AndroidUtilities.runOnUIThread(() -> {
            boolean read = false;
            synchronized (this) {
                for (int i = 0; i < now.length; i++) {
                    if (now[i] && held[i]) {
                        held[i] = false;
                        read |= i == Option.READ_MESSAGES.ordinal();
                    }
                }
            }
            if (read) {
                TGHubSeen.refresh(account);
            }
        }, RELEASE_AFTER);
    }

    /** A locked option keeps its value when the Ghost Mode switch or the quick switch is used. */
    public synchronized boolean isLocked(Option option) {
        load();
        return locked[option.ordinal()];
    }

    public void setLocked(Option option, boolean value) {
        long userId;
        synchronized (this) {
            userId = load();
            if (userId == 0) {
                return;
            }
            locked[option.ordinal()] = value;
        }
        preferences().edit().putBoolean(key(userId, KEY_LOCKED + option.key), value).apply();
        notifyChanged();
    }

    /** Whether Ghost Mode counts as on may have changed: the ghost in the chat list's title follows. */
    private void notifyChanged() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.tghubGhostModeChanged));
    }

    /** Ghost Mode is on when every option that is not locked is on (and at least one option is). */
    public synchronized boolean isGhostModeActive() {
        load();
        boolean any = false;
        for (Option option : Option.values()) {
            if (!values[option.ordinal()] && !locked[option.ordinal()]) {
                return false;
            }
            any |= values[option.ordinal()];
        }
        return any;
    }

    /** What the "Ghost Mode" switch does: every option that is not locked takes the value. */
    public void setGhostMode(boolean enabled, boolean everywhere) {
        for (Option option : Option.values()) {
            if (!isLocked(option) && (enabled || isEnabled(option))) {
                setEnabled(option, enabled, everywhere);
            }
        }
    }

    public synchronized boolean readAfterAction() {
        load();
        return readAfterAction;
    }

    public void setReadAfterAction(boolean value) {
        putBoolean(KEY_READ_AFTER_ACTION, value);
    }

    public synchronized boolean useScheduledMessages() {
        load();
        return useScheduledMessages;
    }

    public void setUseScheduledMessages(boolean value) {
        putBoolean(KEY_SCHEDULED, value);
    }

    public synchronized int sendWithoutSound() {
        load();
        return sendWithoutSound;
    }

    public void setSendWithoutSound(int value) {
        long userId;
        synchronized (this) {
            userId = load();
            if (userId == 0) {
                return;
            }
            sendWithoutSound = value;
        }
        preferences().edit().putInt(key(userId, KEY_SILENT), value).apply();
        TGHubSync.onGhost(account, TGHubSync.SILENT, value);
    }

    public synchronized boolean suggestForStories() {
        load();
        return suggestForStories;
    }

    public void setSuggestForStories(boolean value) {
        putBoolean(KEY_SUGGEST_STORIES, value);
    }

    /** Whether the ghost stands beside "TGHub" while Ghost Mode is on. Only the look of this device: not for TGHub Sync. */
    public synchronized boolean showInTitle() {
        load();
        return showInTitle;
    }

    public void setShowInTitle(boolean value) {
        long userId;
        synchronized (this) {
            userId = load();
            if (userId == 0) {
                return;
            }
            showInTitle = value;
        }
        preferences().edit().putBoolean(key(userId, KEY_SHOW_IN_TITLE), value).apply();
        notifyChanged();
    }

    private void putBoolean(String name, boolean value) {
        long userId;
        synchronized (this) {
            userId = load();
            if (userId == 0) {
                return;
            }
            switch (name) {
                case KEY_READ_AFTER_ACTION:
                    readAfterAction = value;
                    break;
                case KEY_SCHEDULED:
                    useScheduledMessages = value;
                    break;
                case KEY_SUGGEST_STORIES:
                    suggestForStories = value;
                    break;
            }
        }
        preferences().edit().putBoolean(key(userId, name), value).apply();
        TGHubSync.onGhost(account, name.equals(KEY_READ_AFTER_ACTION) ? TGHubSync.READ_AFTER_ACTION : name.equals(KEY_SCHEDULED) ? TGHubSync.SCHEDULED : TGHubSync.SUGGEST_STORIES, value ? 1 : 0);
    }

    public boolean dontReadMessages() {
        return holds(Option.READ_MESSAGES);
    }

    public boolean dontReadStories() {
        return holds(Option.READ_STORIES);
    }

    public boolean dontSendOnline() {
        return holds(Option.ONLINE);
    }

    public boolean dontSendTyping() {
        return holds(Option.TYPING);
    }

    /** "Go offline automatically": acts only together with "Don't send online". */
    public boolean sendOfflineAfterAction() {
        return isEnabled(Option.OFFLINE) && dontSendOnline();
    }

    public boolean shouldSendWithoutSound() {
        switch (sendWithoutSound()) {
            case SILENT_ALWAYS:
                return true;
            case SILENT_IN_GHOST_MODE:
                return isGhostModeActive();
            case SILENT_NEVER:
            default:
                return false;
        }
    }
}
