package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.collection.LongSparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.TLRPC;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TGHub Ghost Mode v1.1, read hidden locally: while "Don't read messages" holds the reads back, a chat the user has
 * seen looks read on the phone (always, as in AyuGram: no switch, the owner's decision of 2026-12-14), while the server and the other side still see it unread. Display only: the real read
 * state ({@code dialogs_read_inbox_max}, {@code unread_count}, the database) and the network are never touched.
 *
 * <p>The mark: when the open chat shows its last message ({@code ChatActivity.updateMessagesVisiblePart}, where
 * Telegram would read it), the chat's real unread count at that moment is kept as what the user has seen
 * ({@code base}), per chat and per forum topic. Shown then: the real count minus that, that is the messages that came
 * after (0 until a new one comes). The real count only grows while reads are held; when it drops (a real read: "Read",
 * "Read on interaction", another device) the mark drops with it, so it never hides what came later. Kept in the app's
 * preferences per user, like the Ghost Mode settings.
 *
 * <p>Thread-safe: the dialog list and chat read it on the UI thread, the counters on the storage queue, the badge on
 * the notifications queue.
 */
public final class TGHubSeen {

    private static final String PREFERENCES = "tghub_seen";

    @SuppressWarnings("unchecked")
    private static final Map<String, Integer>[] bases = new Map[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] loadedUserId = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final Runnable[] recounts = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];

    private TGHubSeen() {
    }

    /** Whether the chat's display hides what the user has seen: reads are held in it. */
    public static boolean active(int account, long dialogId) {
        return TGHubGhostRead.holdsAutomaticRead(account, dialogId);
    }

    /** The unread count to show for a chat ({@code topicId} 0) or a forum topic, from its real one. */
    public static int unread(int account, long dialogId, long topicId, int realUnread) {
        final Integer base = base(account, dialogId, topicId, realUnread);
        if (base == null || !active(account, dialogId)) {
            return realUnread;
        }
        return Math.max(0, realUnread - base);
    }

    /** Whether all of the chat's unread is what the user has seen: its mentions and reactions are not shown either. */
    public static boolean hidesAll(int account, long dialogId, long topicId, int realUnread) {
        final Integer base = base(account, dialogId, topicId, realUnread);
        return base != null && realUnread <= base && active(account, dialogId);
    }

    /** The mentions (or reactions) count to show. */
    public static int mentions(int account, long dialogId, long topicId, int realUnread, int realMentions) {
        return realMentions > 0 && hidesAll(account, dialogId, topicId, realUnread) ? 0 : realMentions;
    }

    /**
     * The open chat showed messages up to {@code maxVisibleId} while its read was held ({@code ChatActivity}, UI
     * thread), where Telegram would read them. {@code newerIncoming}: how many incoming messages below it are not shown
     * yet, when the chat has its newest messages loaded; -1 when it does not know. Seen then is the unread less those.
     * Returns true when all the chat's unread is seen.
     */
    public static boolean onViewed(int account, long dialogId, long topicId, int maxVisibleId, int newerIncoming) {
        if (maxVisibleId <= 0 || !active(account, dialogId)) {
            return false;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final int topMessage, realUnread;
        final TLRPC.Chat chat = dialogId < 0 ? controller.getChat(-dialogId) : null;
        if (topicId == 0 && chat != null && (chat.forum || chat.monoforum)) {
            return false; // a forum's unread is its topics'
        }
        if (topicId == 0) {
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (dialog == null) {
                return false;
            }
            topMessage = dialog.top_message;
            realUnread = dialog.unread_count;
        } else {
            final TLRPC.TL_forumTopic topic = controller.getTopicsController().findTopic(-dialogId, topicId);
            if (topic == null) {
                return false;
            }
            topMessage = topic.top_message;
            realUnread = topic.unread_count;
        }
        final int seen;
        if (maxVisibleId >= topMessage) {
            seen = realUnread;
        } else if (newerIncoming >= 0) {
            seen = Math.min(realUnread, realUnread - newerIncoming);
        } else {
            return false;
        }
        if (realUnread <= 0 || seen <= 0) {
            return seen == realUnread;
        }
        final Integer base = base(account, dialogId, topicId, realUnread);
        if (base == null || base < seen) {
            setBase(account, dialogId, topicId, seen);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE);
            recountLater(account);
        }
        return seen == realUnread;
    }

    /**
     * {@link #onViewed} for a secret chat, which reads by date: {@code maxSeenDate} is the date of the newest unread
     * message on screen, {@code newerIncoming} how many unread incoming messages are newer than it (-1: unknown).
     */
    public static boolean onViewedByDate(int account, long dialogId, int maxSeenDate, int newerIncoming) {
        if (maxSeenDate <= 0 || !active(account, dialogId)) {
            return false;
        }
        final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
        if (dialog == null) {
            return false;
        }
        final int realUnread = dialog.unread_count;
        final int seen;
        if (newerIncoming >= 0) {
            seen = Math.max(0, realUnread - newerIncoming);
        } else if (maxSeenDate >= dialog.last_message_date) {
            seen = realUnread;
        } else {
            return false;
        }
        if (realUnread <= 0 || seen <= 0) {
            return seen == realUnread;
        }
        final Integer base = base(account, dialogId, 0, realUnread);
        if (base == null || base < seen) {
            setBase(account, dialogId, 0, seen);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE);
            recountLater(account);
        }
        return seen == realUnread;
    }

    /**
     * The folder counters ({@code MessagesStorage}) change by deltas, which do not know what is hidden: when any of
     * the chats they change has a mark, they are counted again in full, a little later (storage queue).
     */
    public static void onCountersChanged(int account, LongSparseIntArray dialogs) {
        if (dialogs == null || !TGHubGhostRead.holdsAnywhere(account)) {
            return;
        }
        final Map<String, Integer> map = map(account);
        if (map.isEmpty()) {
            return;
        }
        for (int i = 0; i < dialogs.size(); i++) {
            if (map.containsKey(Long.toString(dialogs.keyAt(i)))) {
                recountLater(account);
                return;
            }
        }
    }

    /**
     * The app badge of an account ({@code NotificationsController}, notifications queue): its total less what is
     * hidden of the chats it counts ({@code pushDialogs}: chat to unread count; forums count as 1 there and stay).
     */
    public static int badge(int account, int total, LongSparseArray<Integer> pushDialogs) {
        if (!TGHubGhostRead.holdsAnywhere(account) || map(account).isEmpty()) {
            return total;
        }
        int hidden = 0;
        for (int i = 0; i < pushDialogs.size(); i++) {
            final long dialogId = pushDialogs.keyAt(i);
            final Integer count = pushDialogs.valueAt(i);
            if (count != null && count > 0) {
                hidden += count - unread(account, dialogId, 0, count);
            }
        }
        return Math.max(0, total - hidden);
    }

    /** "Don't read messages" changed: everything shows again by the current state. */
    public static void refresh(int account) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE));
        recountLater(account);
    }

    private static void recountLater(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            final MessagesStorage storage = MessagesStorage.getInstance(account);
            Runnable recount = recounts[account];
            if (recount == null) {
                recounts[account] = recount = () -> {
                    storage.resetAllUnreadCounters(false);
                    NotificationsController.getInstance(account).updateBadge();
                };
            }
            storage.getStorageQueue().cancelRunnable(recount);
            storage.getStorageQueue().postRunnable(recount, 300);
        });
    }

    // --- the marks ---

    private static String key(long dialogId, long topicId) {
        return topicId == 0 ? Long.toString(dialogId) : dialogId + "_" + topicId;
    }

    /** The mark, lowered to the real count when that has dropped below it (a real read). */
    private static Integer base(int account, long dialogId, long topicId, int realUnread) {
        final Map<String, Integer> map = map(account);
        if (map.isEmpty()) {
            return null;
        }
        final String key = key(dialogId, topicId);
        final Integer base = map.get(key);
        if (base != null && realUnread < base) {
            final int lowered = Math.max(0, realUnread);
            setBase(account, dialogId, topicId, lowered);
            return lowered == 0 ? null : lowered;
        }
        return base;
    }

    private static void setBase(int account, long dialogId, long topicId, int base) {
        final String key = key(dialogId, topicId);
        final long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) {
            return;
        }
        final SharedPreferences.Editor editor = preferences().edit();
        if (base <= 0) {
            map(account).remove(key);
            editor.remove(userId + "_" + key);
        } else {
            map(account).put(key, base);
            editor.putInt(userId + "_" + key, base);
        }
        editor.apply();
    }

    private static synchronized Map<String, Integer> map(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        Map<String, Integer> map = bases[account];
        if (map == null || loadedUserId[account] != userId) {
            map = new ConcurrentHashMap<>();
            if (userId != 0) {
                final String prefix = userId + "_";
                for (Map.Entry<String, ?> entry : preferences().getAll().entrySet()) {
                    if (entry.getKey().startsWith(prefix) && entry.getValue() instanceof Integer) {
                        map.put(entry.getKey().substring(prefix.length()), (Integer) entry.getValue());
                    }
                }
            }
            bases[account] = map;
            loadedUserId[account] = userId;
        }
        return map;
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
