package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Per-chat exceptions (spec docs/spec/chat-exceptions.md): saving, reading and typing of one chat as the user chooses
 * there, over the account's settings. Whole chats only, by dialog id. Kept per account in {@code tghub.db}, so they
 * have the same protection as the rest and go on logout; deleting or leaving a chat keeps them. Ghost Mode's N/N
 * switch and counter do not count them.
 *
 * <p>Thread-safe: the reads ask on the UI thread, the capture on the storage queue, typing on the network path.
 */
public final class TGHubChatExceptions {

    public static final int KIND_SAVE = 0;
    public static final int KIND_READ = 1;
    public static final int KIND_TYPING = 2;

    public static final int DEFAULT = 0;
    public static final int NEVER = 1;
    public static final int ALWAYS = 2;

    @SuppressWarnings("unchecked")
    private static final Map<Long, int[]>[] maps = new Map[UserConfig.MAX_ACCOUNT_COUNT];

    /** Open screens that show them. */
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    private TGHubChatExceptions() {
    }

    /** {@code changed} runs on the interface thread after any change, wherever it came from, until {@link #unlisten}. */
    static void listen(Runnable changed) {
        listeners.add(changed);
    }

    static void unlisten(Runnable changed) {
        listeners.remove(changed);
    }

    private static Map<Long, int[]> map(int account) {
        Map<Long, int[]> map = maps[account];
        if (map == null) {
            synchronized (TGHubChatExceptions.class) {
                map = maps[account];
                if (map == null) {
                    final ConcurrentHashMap<Long, int[]> loaded = new ConcurrentHashMap<>();
                    if (UserConfig.getInstance(account).getClientUserId() != 0) {
                        loaded.putAll(TGHubHistoryStore.getInstance(account).loadExceptions());
                    }
                    maps[account] = map = loaded;
                }
            }
        }
        return map;
    }

    /** {@link #DEFAULT}, {@link #NEVER} or {@link #ALWAYS}. */
    public static int get(int account, long dialogId, int kind) {
        if (dialogId == 0 || UserConfig.getInstance(account).getClientUserId() == 0) {
            return DEFAULT;
        }
        final int[] values = map(account).get(dialogId);
        return values == null ? DEFAULT : values[kind];
    }

    public static void set(int account, long dialogId, int kind, int value) {
        set(account, dialogId, kind, value, false);
    }

    /** Another device has set it: written in the transaction that is open on this thread. */
    static void setFromSync(int account, long dialogId, int kind, int value) {
        set(account, dialogId, kind, value, true);
    }

    private static void set(int account, long dialogId, int kind, int value, boolean here) {
        if (dialogId == 0 || UserConfig.getInstance(account).getClientUserId() == 0) {
            return;
        }
        final Map<Long, int[]> map = map(account);
        final int[] current = map.get(dialogId);
        TGHubSync.onException(account, dialogId, kind, current == null ? DEFAULT : current[kind], value);
        final int[] values = current == null ? new int[3] : current.clone();
        values[kind] = value;
        if (values[0] == DEFAULT && values[1] == DEFAULT && values[2] == DEFAULT) {
            map.remove(dialogId);
        } else {
            map.put(dialogId, values);
        }
        if (here) {
            TGHubHistoryStore.getInstance(account).putException(dialogId, values);
        } else {
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistoryStore.getInstance(account).putException(dialogId, values));
        }
        if (kind == KIND_READ) {
            TGHubSeen.refresh(account); // the chat's look follows its reading again
        }
        if (!listeners.isEmpty()) {
            AndroidUtilities.runOnUIThread(() -> {
                for (Runnable listener : listeners) {
                    listener.run();
                }
            });
        }
    }

    /** Whether any chat has this value for this kind (the global early checks). */
    public static boolean any(int account, int kind, int value) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return false;
        }
        for (int[] values : map(account).values()) {
            if (values[kind] == value) {
                return true;
            }
        }
        return false;
    }

    /** How many chats have any. */
    static int count(int account) {
        return UserConfig.getInstance(account).getClientUserId() == 0 ? 0 : map(account).size();
    }

    static Map<Long, int[]> all(int account) {
        return new java.util.HashMap<>(map(account));
    }

    /** Read from the database again (storage queue, when it opens) or forgotten (logout). */
    static void preload(int account) {
        map(account);
    }

    static void forget(int account) {
        synchronized (TGHubChatExceptions.class) {
            maps[account] = null;
        }
    }
}
