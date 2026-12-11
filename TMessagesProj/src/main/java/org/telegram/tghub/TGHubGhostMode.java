package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

/**
 * TGHub Ghost Mode: the settings of one account and the checks the hooks ask.
 *
 * <p>Stored per account in the app's private storage, next to Telegram's own per-account settings,
 * and keyed by the account's user id, so an account that later logs into the same slot does not
 * inherit them. All off by default: with nothing switched on the client behaves exactly as upstream.
 * The settings screen mirrors AyuGram's: one "Ghost Mode N/4" switch over the options below it.
 * Behaviour and tests: docs/spec/ghost-mode.md in the TGHub repository.
 */
public final class TGHubGhostMode {

    public enum Option {
        READ_MESSAGES("read"),
        READ_STORIES("stories"),
        ONLINE("online"),
        TYPING("typing");

        final String key;

        Option(String key) {
            this.key = key;
        }
    }

    private static final String PREFERENCES = "tghub_ghost";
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

    private TGHubGhostMode(int account) {
        this.account = account;
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static String key(long userId, Option option) {
        return userId + "_" + option.key;
    }

    /** Reads the settings of the account's current user, the first time and after a login. */
    private synchronized boolean[] current() {
        long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId != loadedUserId) {
            SharedPreferences preferences = preferences();
            for (Option option : Option.values()) {
                values[option.ordinal()] = userId != 0 && preferences.getBoolean(key(userId, option), false);
            }
            loadedUserId = userId;
        }
        return values;
    }

    public boolean isEnabled(Option option) {
        return current()[option.ordinal()];
    }

    public int enabledCount() {
        int count = 0;
        for (boolean value : current()) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    public void setEnabled(Option option, boolean enabled) {
        long userId;
        synchronized (this) {
            current();
            userId = loadedUserId;
            if (userId == 0 || values[option.ordinal()] == enabled) {
                return;
            }
            values[option.ordinal()] = enabled;
        }
        preferences().edit().putBoolean(key(userId, option), enabled).apply();
        if (option == Option.ONLINE && enabled) {
            TGHubGhostOnline.onEnabled(account);
        }
    }

    public boolean dontReadMessages() {
        return isEnabled(Option.READ_MESSAGES);
    }

    public boolean dontReadStories() {
        return isEnabled(Option.READ_STORIES);
    }

    public boolean dontSendOnline() {
        return isEnabled(Option.ONLINE);
    }

    public boolean dontSendTyping() {
        return isEnabled(Option.TYPING);
    }
}
