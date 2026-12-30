package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TGHub Ghost Mode v1.1, read hidden locally: while reads are held back in a chat ("Don't read messages", or the
 * chat's "Never read"), what the user has seen there looks read on the phone, while the server and the other side
 * still see it unread. Display only: the real read state ({@code dialogs_read_inbox_max}, {@code unread_count}, the
 * database) and the network are never touched.
 *
 * <p>The mark (spec ghost-mode.md, "Поведение v1.1"): when the open chat shows its messages
 * ({@code ChatActivity.updateMessagesVisiblePart}, where Telegram would read them), the newest one shown is kept as
 * what the user has seen, per chat, forum topic and comments thread; a secret chat, which reads by date, keeps the
 * date. It only grows. Shown then: the incoming unread messages after the mark, and the mentions and reactions there,
 * counted in the account's database (storage queue) and kept here; never more than the real counts, but of a topic,
 * whose real count may lack some. A chat whose newest message is not in the database, or with a gap after the mark
 * ({@link ChatCount}), goes by its real count, a topic with a gap after the mark shows at least 1. The mark goes once a real read ("Read", "Read on
 * interaction", another device) reaches it; a topic's goes on with the read position while Telegram counts less than is
 * left ({@link TopicCount}). Kept in the app's preferences per user, like the Ghost Mode settings;
 * erased on logout ({@link TGHubAccount}).
 *
 * <p>Thread-safe: the dialog list and chat read it on the UI thread, the counters on the storage queue, the badge on
 * the notifications queue.
 */
public final class TGHubSeen {

    private static final String PREFERENCES = "tghub_seen";
    /** The marks' keys after the user id; the older count marks had none. */
    private static final String MARK = "m";
    /** The real unread count when the mark was set: what is shown when the messages after the mark are not on the phone. */
    private static final String BASELINE = "b";

    /** What is shown of a chat with a mark: unread after it (-1 not known: the real count), mentions, reactions. */
    private static final class Counts {
        final int unread;
        final int mentions;
        final int reactions;
        /** Messages after the mark are missing on the phone (not told of a bot's list of all topics), {@code unread} is the least there can be. */
        final boolean gap;
        /** A topic's: it has something unseen, and Telegram counts nothing. Of a bot's list of all topics: it has something, and maybe Telegram counts nothing. */
        final boolean uncounted;

        Counts(int unread, int mentions, int reactions, boolean gap, boolean uncounted) {
            this.unread = unread;
            this.mentions = mentions;
            this.reactions = reactions;
            this.gap = gap;
            this.uncounted = uncounted;
        }

        Counts(int unread, int mentions, int reactions) {
            this(unread, mentions, reactions, false, false);
        }

        boolean same(Counts other) {
            return other != null && other.unread == unread && other.mentions == mentions && other.reactions == reactions && other.gap == gap && other.uncounted == uncounted;
        }
    }

    @SuppressWarnings("unchecked")
    private static final Map<String, Integer>[] marks = new Map[UserConfig.MAX_ACCOUNT_COUNT];
    @SuppressWarnings("unchecked")
    private static final Map<String, Integer>[] baselines = new Map[UserConfig.MAX_ACCOUNT_COUNT];
    @SuppressWarnings("unchecked")
    private static final Map<String, Counts>[] counts = new Map[UserConfig.MAX_ACCOUNT_COUNT];
    @SuppressWarnings("unchecked")
    private static final Set<String>[] pending = new Set[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] loadedUserId = new long[UserConfig.MAX_ACCOUNT_COUNT];
    /** When the full count on its way runs (UI thread). */
    private static final long[] recountAt = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private TGHubSeen() {
    }

    /** Whether the chat's display hides what the user has seen: reads are held in it. */
    public static boolean active(int account, long dialogId) {
        return TGHubGhostRead.holdsAutomaticRead(account, dialogId);
    }

    // --- what is shown ---

    /**
     * The topic id TGHub keys a topic by: a forum topic's id; for a channel's direct messages (monoforum), one chat
     * per user, the user's dialog id, as Telegram keys its storage and the open chat (a monoforum topic's
     * {@code id} is only a hash of it).
     */
    public static long topicId(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        if (topic == null) {
            return 0;
        }
        return topic.from_id != null && MessagesController.getInstance(account).isMonoForum(dialogId) ? DialogObject.getPeerDialogId(topic.from_id) : topic.id;
    }

    /**
     * The unread count to show for a chat ({@code topicId} 0) or a forum topic, from its real one: what
     * {@link #live} leaves of it, and the deleted messages the user has not seen ({@link TGHubUnseen}).
     */
    public static int unread(int account, long dialogId, long topicId, int realUnread) {
        final int copies = TGHubUnseen.count(account, dialogId, topicId);
        final int live = live(account, dialogId, topicId, realUnread);
        return copies == 0 ? live : Math.max(0, live) + copies;
    }

    /**
     * Of the unread messages Telegram has, those to show: without what the user has seen. A topic with a mark goes by
     * the mark alone ({@link LeftUnread#ofTopic}).
     */
    public static int live(int account, long dialogId, long topicId, int realUnread) {
        final boolean bot = topicId == 0 && dialogId > 0 && !marks(account).isEmpty() && MessagesController.getInstance(account).isForum(dialogId);
        if (realUnread <= 0 && topicId == 0 && !bot) {
            return realUnread;
        }
        final Counts shown = shown(account, dialogId, topicId);
        if (shown == null) {
            return topicId == 0 && !marks(account).isEmpty() && MessagesController.getInstance(account).isForum(dialogId) && active(account, dialogId)
                ? lessTopics(account, dialogId, realUnread) : realUnread;
        }
        if (topicId != 0 && shown.unread >= 0) {
            return LeftUnread.ofTopic(shown.unread, shown.gap);
        }
        if (bot && shown.unread >= 0) {
            return shown.unread; // its list of all topics, counted like a topic
        }
        if (realUnread <= 0) {
            return bot ? lessTopics(account, dialogId, realUnread) : realUnread;
        }
        // The messages after the mark may not be on the phone (a full resync, differenceTooLong): then by the real counts
        final Integer before = baselines[account].get(key(dialogId, topicId));
        final int left = shown.gap ? LeftUnread.withGap(realUnread, shown.unread, before) : LeftUnread.byMark(realUnread, shown.unread, before);
        // A bot with topics has its own mark, of the list of all, and those of its topics, also from other devices
        return bot && left > 0
            ? LeftUnread.byBoth(left, lessTopics(account, dialogId, realUnread)) : left;
    }

    /**
     * The unread count to show for a chat outside its row in the chats list (search, widgets, the next channel, a
     * community): Telegram's own, and where reads are held what the row shows.
     */
    public static int unread(int account, TLRPC.Dialog dialog) {
        if (dialog == null) {
            return 0;
        }
        final int copies = TGHubUnseen.count(account, dialog.id, 0);
        if (!active(account, dialog.id)) {
            return copies == 0 ? dialog.unread_count : Math.max(0, dialog.unread_count) + copies;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.Chat chat = dialog.id < 0 ? controller.getChat(-dialog.id) : null;
        if (chat != null && (chat.forum || chat.monoforum && ChatObject.canManageMonoForum(account, chat))) {
            if (controller.getTopicsController().getTopics(chat.id) != null) {
                return controller.getTopicsController().getForumUnreadCount(chat.id)[0];
            }
            return Math.max(0, lessTopics(account, dialog.id, dialog.unread_count)) + copies;
        }
        return unread(account, dialog.id, 0, dialog.unread_count);
    }

    /**
     * The unread messages of a whole forum, or of a bot with topics, less what the user has seen in its topics, by
     * their marks. While they are not loaded, by the real counts when the marks were set. Any thread.
     */
    private static int lessTopics(int account, long dialogId, int realUnread) {
        final String prefix = dialogId + "_";
        boolean marked = false;
        for (String key : marks(account).keySet()) {
            marked |= key.startsWith(prefix);
        }
        if (!marked) {
            return realUnread; // nothing of it is hidden: as Telegram shows it
        }
        int seen = 0;
        boolean more = false;
        final ArrayList<TLRPC.TL_forumTopic> topics = MessagesController.getInstance(account).getTopicsController().getTopics(-dialogId);
        if (topics != null) {
            for (TLRPC.TL_forumTopic topic : topics.toArray(new TLRPC.TL_forumTopic[0])) {
                if (topic != null && topicId(account, dialogId, topic) != 0) {
                    final int left = live(account, dialogId, topicId(account, dialogId, topic), topic.unread_count);
                    seen += Math.max(0, topic.unread_count - left); // the chat may count what the topic does not: never more than it has
                    more |= left > 0;
                }
            }
        } else {
            for (String key : marks(account).keySet()) {
                if (key.startsWith(prefix)) {
                    final Integer baseline = baselines[account].get(key);
                    seen += baseline != null ? baseline : 0;
                }
            }
            final Set<Long> left = leftForums[account];
            more = left != null && left.contains(dialogId) || uncounted(account).contains(dialogId);
        }
        return LeftUnread.byTopics(realUnread, seen, more);
    }

    /** The groups and bots with something left in a topic, by the database, when the folders were counted last. */
    @SuppressWarnings("unchecked")
    private static final Set<Long>[] leftForums = new Set[UserConfig.MAX_ACCOUNT_COUNT];

    /** Where the folders are counted ({@link TGHubUnseen#addForums}): {@code unread} has the chats with something left in a topic. Storage queue. */
    static void addForums(int account, LongSparseIntArray unread) {
        for (Long dialogId : uncounted(account)) {
            unread.put(dialogId, 1);
        }
        final HashSet<Long> left = new HashSet<>();
        for (int i = 0; i < unread.size(); i++) {
            left.add(unread.keyAt(i));
        }
        leftForums[account] = left;
        badgeForums[account] = forBadge(account);
    }

    /** Those of {@link #uncounted} that the app badge counts, when the folders were counted last. */
    @SuppressWarnings("unchecked")
    private static final Set<Long>[] badgeForums = new Set[UserConfig.MAX_ACCOUNT_COUNT];

    /**
     * The chats of the list with something unseen in a topic that is not muted, where Telegram counts nothing. In a bot's
     * list of all topics the messages of muted topics are left out, as Telegram does. Storage queue.
     */
    private static Set<Long> forBadge(int account) {
        final HashSet<Long> result = new HashSet<>();
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        if (database == null || marks(account).isEmpty()) {
            return result;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TopicCount.Rows rows = query -> intQuery(database, query);
        for (Map.Entry<String, Counts> entry : counts[account].entrySet()) {
            final long dialogId = dialogOf(entry.getKey()), topicId = topicOf(entry.getKey());
            final Integer mark = marks(account).get(entry.getKey());
            if (!entry.getValue().uncounted || mark == null || result.contains(dialogId) || !active(account, dialogId) || controller.isDialogMuted(dialogId, topicId)) {
                continue;
            }
            try {
                if (!TopicCount.inList(rows, dialogId)) {
                    continue;
                }
                if (topicId == 0) {
                    final Map<Long, Integer> borders = borders(account, database, dialogId);
                    final HashSet<Long> muted = new HashSet<>();
                    for (Long topic : borders.keySet()) {
                        if (controller.isDialogMuted(dialogId, topic)) {
                            muted.add(topic);
                        }
                    }
                    if (TopicCount.ofAllWithout(rows, dialogId, mark, borders, muted) == 0) {
                        continue;
                    }
                }
                result.add(dialogId);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return result;
    }

    /** The chats with a topic where something is unseen and Telegram counts nothing. Any thread. */
    static Set<Long> uncounted(int account) {
        final HashSet<Long> result = new HashSet<>();
        if (!marks(account).isEmpty()) {
            for (Map.Entry<String, Counts> entry : counts[account].entrySet()) {
                if (entry.getValue().uncounted && active(account, dialogOf(entry.getKey()))) {
                    result.add(dialogOf(entry.getKey()));
                }
            }
        }
        return result;
    }

    /** {@link #uncounted} for a query on the chats: a condition that is never true where there are none. */
    public static String uncountedForQuery(int account) {
        return "(" + android.text.TextUtils.join(",", uncounted(account)) + ")";
    }

    /** Whether Telegram still has something unread in the chat while reads are held in it: "Read" reads it, though it may look read. */
    public static boolean readable(int account, long dialogId) {
        final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
        return dialog != null && dialog.unread_count > 0 && active(account, dialogId);
    }

    /** {@link #unread} of a forum topic, or of a user's chat in a channel's direct messages. */
    public static int unread(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        return topic == null ? 0 : unread(account, dialogId, topicId(account, dialogId, topic), topic.unread_count);
    }

    /** Whether all that Telegram has unread in the chat is what the user has seen. */
    public static boolean hidesAll(int account, long dialogId, long topicId, int realUnread) {
        return realUnread > 0 && live(account, dialogId, topicId, realUnread) == 0;
    }

    /** The mentions count to show: those after the mark. ({@code realUnread} is not used.) */
    public static int mentions(int account, long dialogId, long topicId, int realUnread, int realMentions) {
        if (realMentions <= 0) {
            return realMentions;
        }
        final Counts shown = shown(account, dialogId, topicId);
        return shown == null || shown.unread < 0 || shown.gap ? realMentions : Math.min(realMentions, shown.mentions);
    }

    /** The reactions count to show: those on messages after the mark. ({@code realUnread} is not used.) */
    public static int reactions(int account, long dialogId, long topicId, int realUnread, int realReactions) {
        if (realReactions <= 0) {
            return realReactions;
        }
        final Counts shown = shown(account, dialogId, topicId);
        if (shown == null || shown.unread < 0 || shown.gap) {
            return realReactions;
        }
        if (realReactions > shown.reactions) {
            requestCount(account, key(dialogId, topicId)); // a reaction may have come since it was counted
        }
        return Math.min(realReactions, shown.reactions);
    }

    /** The counts to show, if the chat has a mark and its reads are held; counted first if they are not yet. */
    private static Counts shown(int account, long dialogId, long topicId) {
        final String key = key(dialogId, topicId);
        if (!marks(account).containsKey(key) || !active(account, dialogId)) {
            return null;
        }
        Counts shown = counts[account].get(key);
        if (shown == null) {
            if (onStorageQueue(account)) {
                count(account, key);
                shown = counts[account].get(key);
            } else {
                requestCount(account, key);
            }
        }
        return shown;
    }

    /**
     * Where the open chat starts and its unread separator goes ({@code MessagesStorage.getMessagesInternal}, storage
     * queue): the mark, if the chat ({@code topicId} 0) or topic has one and its reads are held, else 0. A date for a
     * secret chat.
     */
    public static int markForLoad(int account, long dialogId, long topicId) {
        final Integer mark = marks(account).get(key(dialogId, topicId));
        return mark != null && active(account, dialogId) ? mark : 0;
    }

    // --- what is seen ---

    /**
     * The open chat ({@code topicId} 0) or forum topic showed messages up to {@code maxVisibleId} while its reads were
     * held ({@code ChatActivity}, UI thread), where Telegram would read them.
     */
    public static void onViewed(int account, long dialogId, long topicId, int maxVisibleId) {
        if (maxVisibleId <= 0 || !active(account, dialogId)) {
            return;
        }
        if (topicId == 0 && hasTopics(account, dialogId)) {
            final long now = SystemClock.elapsedRealtime();
            if (togetherDialog[account] != dialogId || togetherId[account] != maxVisibleId || now - togetherAt[account] > 2000) { // this is asked at every scroll
                togetherDialog[account] = dialogId;
                togetherId[account] = maxVisibleId;
                togetherAt[account] = now;
                onViewedTogether(account, dialogId, maxVisibleId);
            }
            if (dialogId < 0) {
                return; // a forum's unread is its topics', a channel's direct messages' (its admins) are their chats'
            }
        }
        raise(account, key(dialogId, topicId), maxVisibleId, realUnread(account, dialogId, topicId), true);
    }

    /** What {@link #onViewed} asked for last with all topics in one list, and when (UI thread). */
    private static final long[] togetherDialog = new long[UserConfig.MAX_ACCOUNT_COUNT], togetherAt = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final int[] togetherId = new int[UserConfig.MAX_ACCOUNT_COUNT];

    /** A forum, a bot with topics, or a channel's direct messages for its admins. */
    private static boolean hasTopics(int account, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        return controller.isForum(dialogId) || dialogId < 0 && controller.isMonoForumWithManageRights(dialogId);
    }

    /** The query for the message a topic with a mark, or a bot's list of all ({@code topicId} 0), opens at ({@link #markForLoad}): the first one after it. */
    public static String firstInTopic(long dialogId, long topicId, int mark) {
        return TopicCount.first(dialogId, topicId, mark);
    }

    /**
     * The unread topics of a chat, those with a mark also where Telegram counts nothing, and the newest message of each up
     * to a number: the topic's last one, else the last unread one here. A mark is a message of its topic: other devices take no other (TGHub Sync).
     */
    private static final String TOPICS_UP_TO = "SELECT t.topic_id, t.unread_count, CASE WHEN t.top_message BETWEEN 1 AND %2$d THEN t.top_message ELSE"
        + " (SELECT MAX(m.mid) FROM messages_topics AS m WHERE m.uid = t.did AND m.topic_id = t.topic_id AND m.mid > t.max_read_id AND m.mid BETWEEN 1 AND %2$d AND m.out = 0) END"
        + " FROM topics AS t WHERE t.did = %1$d AND (t.unread_count > 0 OR t.topic_id IN (%3$s)) AND t.max_read_id < %2$d";

    /** The messages of all topics were seen in one list, up to {@code id}: each topic has its own mark. Any thread. */
    private static void onViewedTogether(int account, long dialogId, int id) {
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<int[]> seen = new ArrayList<>();
            final ArrayList<Long> topics = new ArrayList<>();
            final StringBuilder marked = new StringBuilder();
            final String prefix = dialogId + "_";
            for (String key : marks(account).keySet()) {
                if (key.startsWith(prefix)) {
                    marked.append(marked.length() == 0 ? "" : ",").append(key, prefix.length(), key.length());
                }
            }
            SQLiteCursor cursor = null;
            try {
                cursor = MessagesStorage.getInstance(account).getDatabase().queryFinalized(String.format(Locale.US, TOPICS_UP_TO, dialogId, id, marked));
                while (cursor.next()) {
                    topics.add(cursor.longValue(0));
                    seen.add(new int[]{cursor.intValue(1), cursor.intValue(2)});
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }
            if (topics.isEmpty()) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                for (int i = 0; i < topics.size() && active(account, dialogId); i++) {
                    if (topics.get(i) != 0 && seen.get(i)[1] > 0) {
                        raise(account, key(dialogId, topics.get(i)), seen.get(i)[1], seen.get(i)[0], true);
                    }
                }
            });
        });
    }

    /**
     * "Read" was used on a topic, and Telegram reads it up to {@code top}, the newest message its row names. If newer ones
     * are here already, they are seen too, else the topic would stay unread: up to {@code newest}, {@link #newest} at the
     * tap, not one that came after it. Only the mark, no request. UI thread.
     */
    public static void onMarkedRead(int account, long dialogId, long topicId, int top, int newest) {
        if (newest <= top || !active(account, dialogId) || !marks(account).containsKey(key(dialogId, topicId))) {
            return; // it goes by Telegram's count
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final int last = intQuery(account, TopicCount.last(dialogId, topicId, top, newest));
            if (last > 0) {
                AndroidUtilities.runOnUIThread(() -> raise(account, key(dialogId, topicId), last, realUnread(account, dialogId, topicId), true));
            }
        });
    }

    /** The newest message of the chat the app knows of now, 0: unknown. UI thread. */
    public static int newest(int account, long dialogId) {
        final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
        return dialog == null ? 0 : dialog.top_message;
    }

    /** What the user has seen by the mark alone, also where no reads are held. Any thread. */
    static int mark(int account, long dialogId, long topicId) {
        final Integer mark = marks(account).get(key(dialogId, topicId));
        return mark == null ? 0 : mark;
    }

    /** The user has seen this saved deleted message ({@link TGHubUnseen}): the mark rises, also where no reads are held. UI thread. */
    static void raiseForCopy(int account, long dialogId, long topicId, int id) {
        raise(account, key(dialogId, topicId), id, realUnread(account, dialogId, topicId), true);
    }

    private static int realUnread(int account, long dialogId, long topicId) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (topicId == 0) {
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            return dialog != null ? dialog.unread_count : 0;
        }
        final TLRPC.TL_forumTopic topic = controller.getTopicsController().findTopic(-dialogId, topicId);
        return topic != null ? topic.unread_count : 0;
    }

    /** {@link #onViewed} for a secret chat, which reads by date: {@code maxSeenDate} is the newest unread one shown. */
    public static void onViewedByDate(int account, long dialogId, int maxSeenDate) {
        if (maxSeenDate <= 0 || !active(account, dialogId)) {
            return;
        }
        final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
        raise(account, key(dialogId, 0), maxSeenDate, dialog != null ? dialog.unread_count : 0, true);
    }

    /**
     * Channel comments showed messages up to {@code maxVisibleId} (ids of the discussion group) while the group's
     * reads were held. The thread is known by the channel's post ({@code postDialogId}, {@code postId}), which shows
     * the comments' unread dot.
     */
    public static void onViewedComments(int account, long discussionId, long postDialogId, int postId, int maxVisibleId) {
        if (maxVisibleId <= 0 || postId == 0 || !active(account, discussionId)) {
            return;
        }
        raise(account, commentsKey(postDialogId, postId), maxVisibleId, 0, false);
    }

    /** The comments thread's mark (an id of the discussion group), 0 if none or its reads are not held. */
    public static int commentsMark(int account, long discussionId, long postDialogId, int postId) {
        final Integer mark = marks(account).get(commentsKey(postDialogId, postId));
        return mark != null && active(account, discussionId) ? mark : 0;
    }

    /**
     * Whether the channel post shows the unread dot of its comments ({@code ChatMessageCell}): Telegram's rule, less
     * the comments the user has seen.
     */
    public static boolean commentsUnread(MessageObject post, TLRPC.MessageReplies replies) {
        if (replies == null || replies.read_max_id == 0 || replies.read_max_id >= replies.max_id) {
            return false;
        }
        if (post == null || replies.channel_id == 0) {
            return true;
        }
        final int mark = commentsMark(post.currentAccount, -replies.channel_id, post.getDialogId(), post.getId());
        return mark < replies.max_id;
    }

    private static void raise(int account, String key, int mark, int realUnread, boolean counted) {
        final Integer old = marks(account).get(key);
        if (old != null && old >= mark) {
            final Counts shown = counts[account].get(key);
            if (shown != null && shown.gap) {
                requestCount(account, key); // the open topic may have loaded what was missing
            }
            return;
        }
        setMark(account, key, mark, realUnread);
        if (counted) {
            requestCount(account, key);
            NotificationsController.getInstance(account).tghubRemoveSeen(dialogOf(key), Integer.MIN_VALUE);
            TGHubSync.onMark(account, key);
        }
    }

    // --- counting (storage queue) ---

    private static boolean onStorageQueue(int account) {
        return Thread.currentThread() == MessagesStorage.getInstance(account).getStorageQueue();
    }

    private static void requestCount(int account, String key) {
        marks(account);
        if (!pending[account].add(key)) {
            return;
        }
        final String all = key.indexOf('_') > 0 && dialogOf(key) > 0 ? key(dialogOf(key), 0) : null;
        if (all != null && marks(account).containsKey(all)) {
            requestCount(account, all); // what is seen in a topic of a bot is not left in its list of all
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            pending[account].remove(key);
            final Counts before = counts[account].get(key);
            count(account, key);
            final Counts after = counts[account].get(key);
            if (after == null ? before != null : !after.same(before)) {
                changed(account);
                if (LeftUnread.turned(left(before), left(after))) {
                    sortUnreadLists(account);
                }
                MessagesStorage.getInstance(account).updateWidgets(dialogOf(key));
            }
        });
    }

    private static Integer left(Counts shown) {
        return shown == null || shown.unread < 0 || shown.gap ? null : (Integer) shown.unread;
    }

    /** Counts what is shown of the chat, or drops its mark once a real read has reached it. Storage queue. */
    private static void count(int account, String key) {
        final Integer markValue = marks(account).get(key);
        if (markValue == null || key.startsWith("c")) {
            counts[account].remove(key);
            return;
        }
        final int mark = markValue;
        final long dialogId = dialogOf(key);
        final long topicId = topicOf(key);
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        if (database == null) {
            return;
        }
        SQLiteCursor cursor = null;
        try {
            final Counts result;
            if (DialogObject.isEncryptedDialog(dialogId)) {
                result = new Counts(intQuery(database, String.format(Locale.US,
                    "SELECT COUNT(*) FROM messages_v2 WHERE uid = %d AND date > %d AND out = 0 AND read_state IN(0,2)", dialogId, mark)), 0, 0);
            } else {
                int readMax = 0;
                int top = 0;
                int topicUnread = 0;
                boolean saved = false;
                if (topicId == 0) {
                    cursor = database.queryFinalized(String.format(Locale.US, "SELECT inbox_max, last_mid FROM dialogs WHERE did = %d", dialogId));
                } else {
                    cursor = database.queryFinalized(String.format(Locale.US, "SELECT max_read_id, top_message, unread_count FROM topics WHERE did = %d AND topic_id = %d", dialogId, topicId));
                }
                if (cursor.next()) {
                    saved = true;
                    readMax = cursor.intValue(0);
                    top = cursor.intValue(1);
                    topicUnread = topicId == 0 ? 0 : cursor.intValue(2);
                }
                cursor.dispose();
                cursor = null;
                if (topicId != 0) {
                    if (!saved) { // deleted, or not loaded again yet: nothing to count, and nothing that "Read" could reach
                        counts[account].put(key, new Counts(-1, 0, 0));
                        return;
                    }
                    final TopicCount topic = TopicCount.of(query -> intQuery(database, query), dialogId, topicId, mark, readMax, top, topicUnread);
                    if (topic.mark != mark && !moveMark(account, key, mark, topic.mark)) { // a real read reached it: it goes, or moves on with the read position
                        return; // the user has seen more meanwhile: it is counted again after this
                    }
                    if (topic.mark == 0) {
                        counts[account].remove(key);
                        return;
                    }
                    final int mentions = intQuery(database, String.format(Locale.US,
                        "SELECT COUNT(*) FROM messages_topics WHERE uid = %d AND topic_id = %d AND mid > %d AND mention = 1 AND read_state IN(0,1)", dialogId, topicId, topic.mark));
                    final int reactions = intQuery(database, String.format(Locale.US,
                        "SELECT COUNT(*) FROM reaction_mentions_topics WHERE dialog_id = %d AND topic_id = %d AND state = 1 AND message_id > %d", dialogId, topicId, topic.mark));
                    result = new Counts(topic.unread, mentions, reactions, topic.gap, topic.uncounted);
                    if (topic.unread >= 0) {
                        // for lessTopics while the topics are not loaded, also of a mark that came by Sync meanwhile
                        baselines[account].put(key, Math.max(0, topicUnread - LeftUnread.ofTopic(topic.unread, topic.gap)));
                    }
                } else if (readMax >= mark) {
                    if (moveMark(account, key, mark, 0)) { // a real read reached it
                        counts[account].remove(key);
                    }
                    return;
                } else if (top > mark && intQuery(database, String.format(Locale.US, "SELECT COUNT(*) FROM messages_v2 WHERE uid = %d AND mid = %d", dialogId, top)) == 0) {
                    result = new Counts(-1, 0, 0); // the newest messages are not on the phone: the real count
                } else {
                    final boolean bot = dialogId > 0 && MessagesStorage.getInstance(account).isForum(dialogId, MessagesStorage.FORUM_TYPE_BOT);
                    final ChatCount chat = bot ? null : ChatCount.of(query -> intQuery(database, query), dialogId, mark, readMax);
                    final int unread = bot ? TopicCount.ofAll(query -> intQuery(database, query), dialogId, mark, borders(account, database, dialogId)) : chat.after;
                    if (chat != null && chat.seen >= 0) {
                        baselines[account].put(key, chat.seen);
                    }
                    result = new Counts(unread,
                        intQuery(database, String.format(Locale.US, "SELECT COUNT(*) FROM messages_v2 WHERE uid = %d AND mid > %d AND mention = 1 AND read_state IN(0,1)", dialogId, mark)),
                        intQuery(database, String.format(Locale.US, "SELECT COUNT(*) FROM reaction_mentions WHERE dialog_id = %d AND state = 1 AND message_id > %d", dialogId, mark)),
                        chat != null && chat.gap, bot && unread > 0);
                }
            }
            counts[account].put(key, result);
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
    }

    /** Up to where each topic of a bot was read or seen. Storage queue. */
    private static Map<Long, Integer> borders(int account, SQLiteDatabase database, long dialogId) throws Exception {
        final Map<Long, Integer> borders = new java.util.HashMap<>();
        final SQLiteCursor cursor = database.queryFinalized("SELECT topic_id, max_read_id FROM topics WHERE did = " + dialogId);
        try {
            while (cursor.next()) {
                borders.put(cursor.longValue(0), cursor.intValue(1));
            }
        } finally {
            cursor.dispose();
        }
        final String prefix = dialogId + "_";
        for (Map.Entry<String, Integer> mark : marks(account).entrySet()) { // also of a topic that is not in the list now
            if (mark.getKey().startsWith(prefix)) {
                borders.merge(Long.parseLong(mark.getKey().substring(prefix.length())), mark.getValue(), Math::max);
            }
        }
        return borders;
    }

    static int intQuery(int account, String sql) {
        try {
            return intQuery(MessagesStorage.getInstance(account).getDatabase(), sql);
        } catch (Exception e) {
            FileLog.e(e);
            return 0;
        }
    }

    private static int intQuery(SQLiteDatabase database, String sql) throws Exception {
        final SQLiteCursor cursor = database.queryFinalized(sql);
        try {
            return cursor.next() ? cursor.intValue(0) : 0;
        } finally {
            cursor.dispose();
        }
    }

    /**
     * The account's storage opened ({@code TGHubHistory.onStorageOpened}, storage queue): the older count marks
     * become id marks, and every mark is counted, so that the lists show right from the start.
     */
    public static void preload(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) {
            return;
        }
        migrate(account, userId);
        for (String key : new ArrayList<>(marks(account).keySet())) {
            count(account, key);
        }
        changed(account);
    }

    /**
     * The marks of older versions were counts of seen unread messages: each becomes the id (date in a secret chat) of
     * the newest of the oldest that many unread messages on the phone, else it is dropped.
     */
    private static void migrate(int account, long userId) {
        final String prefix = userId + "_";
        final SharedPreferences preferences = preferences();
        final SharedPreferences.Editor editor = preferences.edit();
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        boolean any = false;
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            final String name = entry.getKey();
            if (!name.startsWith(prefix) || name.startsWith(prefix + MARK) || name.startsWith(prefix + BASELINE)) {
                continue;
            }
            any = true;
            editor.remove(name);
            if (!(entry.getValue() instanceof Integer) || database == null) {
                continue;
            }
            final int seen = (Integer) entry.getValue();
            final String key = name.substring(prefix.length());
            try {
                final int split = key.indexOf('_');
                final long dialogId = Long.parseLong(split < 0 ? key : key.substring(0, split));
                final long topicId = split < 0 ? 0 : Long.parseLong(key.substring(split + 1));
                if (seen <= 0) {
                    continue;
                }
                final int mark;
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    mark = intQuery(database, String.format(Locale.US, "SELECT date FROM messages_v2 WHERE uid = %d AND out = 0 AND read_state IN(0,2) ORDER BY date ASC LIMIT 1 OFFSET %d", dialogId, seen - 1));
                } else if (topicId == 0) {
                    mark = intQuery(database, String.format(Locale.US, "SELECT mid FROM messages_v2 WHERE uid = %d AND out = 0 AND read_state IN(0,2) AND mid > 0 ORDER BY mid ASC LIMIT 1 OFFSET %d", dialogId, seen - 1));
                } else {
                    mark = intQuery(database, String.format(Locale.US, "SELECT mid FROM messages_topics WHERE uid = %d AND topic_id = %d AND out = 0 AND read_state IN(0,2) AND mid > 0 ORDER BY mid ASC LIMIT 1 OFFSET %d", dialogId, topicId, seen - 1));
                }
                if (mark > 0) {
                    marks(account).put(key, mark);
                    baselines[account].put(key, seen);
                    editor.putInt(prefix + MARK + key, mark);
                    editor.putInt(prefix + BASELINE + key, seen);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        if (any) {
            editor.apply();
        }
    }

    // --- counters elsewhere ---

    /**
     * The folder counters ({@code MessagesStorage}) change by deltas, which do not know what is hidden: when any of
     * the chats they change has a mark, it is counted again, and the folders in full, a little later (storage queue).
     * Nor do they know of unseen deleted messages.
     */
    public static void onCountersChanged(int account, LongSparseIntArray dialogs, LongSparseIntArray mentions) {
        final HashSet<Long> changed = new HashSet<>();
        for (LongSparseIntArray array : new LongSparseIntArray[]{dialogs, mentions}) {
            for (int i = 0; array != null && i < array.size(); i++) {
                changed.add(array.keyAt(i));
            }
        }
        if (countMarks(account, changed) || !Collections.disjoint(changed, TGHubUnseen.chats(account))) {
            recountLater(account);
        }
    }

    /**
     * Chats were loaded from the server again, or messages of theirs deleted: what is shown of those with a mark is
     * counted anew, and when it changed, the folders too. The real read may have moved: the same for unseen deleted
     * messages. Any thread.
     */
    public static void onDialogsChanged(int account, Collection<Long> dialogs) {
        if (dialogs == null || dialogs.isEmpty()) {
            return;
        }
        countMarks(account, dialogs);
        final HashSet<Long> copies = new HashSet<>(dialogs);
        copies.retainAll(TGHubUnseen.chats(account));
        if (!copies.isEmpty()) {
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                for (Long dialogId : copies) {
                    TGHubUnseen.onRead(account, dialogId);
                }
            });
        }
    }

    /**
     * Messages were saved: when the topics of a chat come anew, their newest messages are saved after the list, and what
     * was counted with the list did not have them. Storage queue.
     */
    public static void onWritten(int account, Collection<TLRPC.Message> messages) {
        if (marks(account).isEmpty()) {
            return;
        }
        final HashSet<Long> dialogs = new HashSet<>();
        for (TLRPC.Message message : messages) {
            dialogs.add(MessageObject.getDialogId(message));
        }
        for (String key : marks(account).keySet()) {
            if (!key.startsWith("c") && key.indexOf('_') > 0 && dialogs.contains(dialogOf(key)) && active(account, dialogOf(key))) {
                requestCount(account, key);
            }
        }
    }

    /** A real read was saved, or topics came anew from the server: what is shown goes by them at once. Any thread. */
    static void onRead(int account, long dialogId) {
        if (countMarks(account, Collections.singleton(dialogId))) {
            recountLater(account);
        }
    }

    /** Counts what is shown of these chats anew. True: some of them has a mark. */
    private static boolean countMarks(int account, Collection<Long> dialogs) {
        if (dialogs.isEmpty() || !TGHubGhostRead.holdsAnywhere(account)) {
            return false;
        }
        boolean any = false;
        for (String key : marks(account).keySet()) {
            try {
                if (!key.startsWith("c") && dialogs.contains(dialogOf(key))) {
                    requestCount(account, key);
                    any = true;
                }
            } catch (NumberFormatException ignore) {
            }
        }
        return any;
    }

    /**
     * The app badge of an account ({@code NotificationsController}, notifications queue): its total less what is
     * hidden of the chats it counts ({@code pushDialogs}: chat to unread count; forums count as 1 there and stay).
     */
    public static int badge(int account, int total, LongSparseArray<Integer> pushDialogs) {
        return hideSeen(account, total, pushDialogs) + badgeOfUncounted(account, pushDialogs) + badgeOfCopies(account, pushDialogs, false);
    }

    /**
     * What the unseen deleted messages add to the badge: of the chats that are not muted, as in Telegram's sum, where a
     * forum counts as one; counting chats, one for each that is not there already.
     */
    private static int badgeOfCopies(int account, LongSparseArray<Integer> pushDialogs, boolean countChats) {
        int more = 0;
        final MessagesController controller = MessagesController.getInstance(account);
        for (Long dialogId : TGHubUnseen.chats(account)) {
            if (notInBadge(controller, dialogId) || !TGHubUnseen.anyUnmuted(account, dialogId)) {
                continue;
            }
            if (countChats || controller.isForum(dialogId)) {
                more += missingInBadge(account, dialogId, pushDialogs) ? 1 : 0;
            } else {
                more += TGHubUnseen.count(account, dialogId, 0);
            }
        }
        return more;
    }

    /**
     * What the chats with something unseen that Telegram does not count ({@link #forBadge}) add to the badge: one each. Not those that {@link #badgeOfCopies} adds.
     */
    private static int badgeOfUncounted(int account, LongSparseArray<Integer> pushDialogs) {
        final Set<Long> counted = badgeForums[account];
        if (counted == null) {
            return 0;
        }
        int more = 0;
        final MessagesController controller = MessagesController.getInstance(account);
        final Set<Long> now = uncounted(account); // something of it may have been seen since
        now.retainAll(counted);
        for (Long dialogId : now) {
            final boolean left = controller.getChat(-dialogId) != null && notInBadge(controller, dialogId); // at a start the chat may not be loaded yet
            if (!left && !TGHubUnseen.anyUnmuted(account, dialogId) && missingInBadge(account, dialogId, pushDialogs)) {
                more++;
            }
        }
        return more;
    }

    /** A chat or topic was muted or not any more: Telegram's sum does not know of what is added to the badge. Any thread. */
    public static void onMuted(int account) {
        if (!uncounted(account).isEmpty() || !TGHubUnseen.chats(account).isEmpty()) {
            recountLater(account);
        }
    }

    private static boolean notInBadge(MessagesController controller, long dialogId) {
        final TLRPC.Chat chat = dialogId < 0 ? controller.getChat(-dialogId) : null;
        return dialogId < 0 && (ChatObject.isNotInChat(chat) || ChatObject.isCommunity(chat));
    }

    private static boolean missingInBadge(int account, long dialogId, LongSparseArray<Integer> pushDialogs) {
        final Integer real = pushDialogs.get(dialogId);
        return LeftUnread.missingInBadge(real, real == null ? 0 : live(account, dialogId, 0, real));
    }

    private static int hideSeen(int account, int total, LongSparseArray<Integer> pushDialogs) {
        if (!TGHubGhostRead.holdsAnywhere(account) || marks(account).isEmpty()) {
            return total;
        }
        int hidden = 0;
        for (int i = 0; i < pushDialogs.size(); i++) {
            final long dialogId = pushDialogs.keyAt(i);
            final Integer count = pushDialogs.valueAt(i);
            if (count != null && count > 0) {
                final int unread = live(account, dialogId, 0, count);
                // In Telegram's sum a forum counts as one
                hidden += MessagesController.getInstance(account).isForum(dialogId) ? (unread == 0 ? 1 : 0) : count - unread;
            }
        }
        return Math.max(0, total - hidden);
    }

    /** The app badge counting chats ("count chats", muted ones left out): the chats with something unseen. */
    public static int badgeChats(int account, LongSparseArray<Integer> pushDialogs) {
        if (!TGHubGhostRead.holdsAnywhere(account) || marks(account).isEmpty()) {
            return pushDialogs.size() + badgeOfCopies(account, pushDialogs, true);
        }
        int chats = badgeOfUncounted(account, pushDialogs) + badgeOfCopies(account, pushDialogs, true);
        for (int i = 0; i < pushDialogs.size(); i++) {
            final Integer count = pushDialogs.valueAt(i);
            if (count == null || count <= 0 || live(account, pushDialogs.keyAt(i), 0, count) > 0) {
                chats++;
            }
        }
        return chats;
    }

    // --- notifications ---
    // What the user has seen is not notified again, also when Ghost Mode has been turned off meanwhile and the lists
    // show it as unread: these ask for the mark only, not whether reads are held now.

    /**
     * For the unread messages loaded at a start (storage queue): a condition that leaves out those up to the chats'
     * marks, and those of topics that are read ({@link #topicNotRead}). The marks of these chats are counted here, so
     * that the numbers of the notification are right at once.
     */
    public static String notSeen(int account, LongSparseArray<Integer> dialogs, Utilities.CallbackReturn<Long, Boolean> isForum) {
        final Map<String, Integer> all = marks(account);
        for (String key : all.keySet()) {
            if (!key.startsWith("c") && !counts[account].containsKey(key) && dialogs.indexOfKey(dialogOf(key)) >= 0) {
                count(account, key);
            }
        }
        // One CASE each, not a condition per chat: SQLite takes no expression deeper than 1000
        final StringBuilder ids = new StringBuilder(), dates = new StringBuilder();
        for (int i = 0; !all.isEmpty() && i < dialogs.size(); i++) {
            final long dialogId = dialogs.keyAt(i);
            final Integer mark = all.get(key(dialogId, 0));
            if (mark != null) {
                (DialogObject.isEncryptedDialog(dialogId) ? dates : ids).append(" WHEN ").append(dialogId).append(" THEN ").append(mark.intValue());
            }
        }
        return (ids.length() == 0 ? "" : " AND mid > CASE uid" + ids + " ELSE mid - 1 END")
            + (dates.length() == 0 ? "" : " AND date > CASE uid" + dates + " ELSE date - 1 END") + topicNotRead(account, dialogs, isForum);
    }

    /**
     * A read topic of a group leaves its messages unread in {@code messages_v2} while another topic is not read: only
     * the topic knows. With or without Ghost Mode.
     */
    private static String topicNotRead(int account, LongSparseArray<Integer> dialogs, Utilities.CallbackReturn<Long, Boolean> isForum) {
        final StringBuilder forums = new StringBuilder();
        SQLiteCursor cursor = null;
        try {
            cursor = MessagesStorage.getInstance(account).getDatabase().queryFinalized("SELECT DISTINCT did FROM topics WHERE did < 0");
            while (cursor.next()) {
                final long dialogId = cursor.longValue(0);
                if (dialogs.indexOfKey(dialogId) >= 0 && isForum.run(dialogId)) {
                    forums.append(forums.length() == 0 ? "" : ",").append(dialogId);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            return "";
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
        return forums.length() == 0 ? "" : " AND NOT (uid IN (" + forums + ") AND EXISTS(SELECT 1 FROM messages_topics AS m JOIN topics AS t ON t.did = m.uid AND t.topic_id = m.topic_id"
            + " WHERE m.mid = messages_v2.mid AND m.uid = messages_v2.uid AND m.mid <= t.max_read_id))";
    }

    /** Whether the user has seen this message, in its chat or topic. Any thread. */
    public static boolean seen(int account, TLRPC.Message message) {
        final Map<String, Integer> all = marks(account);
        if (message == null || all.isEmpty()) {
            return false;
        }
        final long dialogId = MessageObject.getDialogId(message);
        final Integer mark = all.get(key(dialogId, 0));
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return mark != null && message.date <= mark;
        }
        if (message.id <= 0) {
            return false;
        }
        if (mark != null && message.id <= mark) {
            return true;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final long topicId = controller.isMonoForum(dialogId) ? DialogObject.getPeerDialogId(message.saved_peer_id)
            : MessageObject.getTopicId(account, message, controller.isForum(dialogId));
        final Integer topicMark = topicId == 0 ? null : all.get(key(dialogId, topicId));
        return topicMark != null && message.id <= topicMark;
    }

    /** {@link #seen} of what has a notification: a reaction as in the lists, by the message it is on. */
    public static boolean hides(int account, MessageObject message) {
        return message != null && message.messageOwner != null && !message.isStoryPush && !message.isStoryReactionPush && !message.messageOwner.from_scheduled
            && seen(account, message.messageOwner);
    }

    /**
     * Whether a message that has just come was seen on another device before it came here: no notification. A reaction
     * is new also on a message seen before, and a secret chat, which is not synced, may get one late.
     */
    public static boolean seenElsewhere(int account, MessageObject message) {
        return message != null && !message.isReactionPush && !DialogObject.isEncryptedDialog(message.getDialogId()) && hides(account, message);
    }

    /**
     * The chats and numbers a notification tells of: {@code dialogs} (chat to unread count) without what the user has
     * seen. Not less than there are messages in {@code notified}: the last ones may not be counted yet. Notifications
     * queue.
     */
    public static LongSparseArray<Integer> unseen(int account, LongSparseArray<Integer> dialogs, Collection<MessageObject> notified) {
        if (!TGHubGhostRead.holdsAnywhere(account) || marks(account).isEmpty()) {
            return dialogs;
        }
        final LongSparseArray<Integer> result = new LongSparseArray<>();
        for (int i = 0; i < dialogs.size(); i++) {
            final long dialogId = dialogs.keyAt(i);
            final int real = dialogs.valueAt(i) == null ? 0 : dialogs.valueAt(i);
            int unread = live(account, dialogId, 0, real); // Telegram takes away the notification of a deleted message
            if (unread < real) {
                int here = 0;
                for (MessageObject message : notified) {
                    if (message.getDialogId() == dialogId) {
                        here++;
                    }
                }
                unread = Math.min(real, Math.max(unread, here));
            }
            if (unread > 0) {
                result.put(dialogId, unread);
            }
        }
        return result;
    }

    /** The sum of {@link #unseen} as Telegram adds: a forum counts as one, a community not at all. */
    public static int total(int account, LongSparseArray<Integer> dialogs) {
        final MessagesController controller = MessagesController.getInstance(account);
        int total = 0;
        for (int i = 0; i < dialogs.size(); i++) {
            final long dialogId = dialogs.keyAt(i);
            total += controller.isCommunity(dialogId) ? 0 : controller.isForum(dialogId) ? 1 : dialogs.valueAt(i);
        }
        return total;
    }

    /** "Don't read messages" or a chat's "Reading" changed: everything shows again by the current state. */
    public static void refresh(int account) {
        changed(account);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> { // while no reads were held, nothing was counted
            for (String key : new ArrayList<>(marks(account).keySet())) {
                count(account, key);
            }
            changed(account);
            sortUnreadLists(account);
        });
    }

    /**
     * Unseen deleted messages of these chats have come or gone ({@link TGHubUnseen}, storage queue): everything shows it,
     * once the task at work, which may be Telegram deleting them, is done.
     */
    static void countAgain(int account, Collection<Long> dialogs) {
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            changed(account);
            for (Long dialogId : dialogs) {
                storage.updateWidgets(dialogId);
            }
            sortUnreadLists(account);
        });
    }

    /** The lists of unread chats are on their way to be sorted (UI thread). */
    private static final boolean[] sorting = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    /** What is shown as unread changed, and Telegram's counts did not: a chat comes into a list that hides read chats, or leaves it. Once for many changes. */
    private static void sortUnreadLists(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            if (sorting[account]) {
                return;
            }
            sorting[account] = true;
            AndroidUtilities.runOnUIThread(() -> {
                sorting[account] = false;
                final MessagesController controller = MessagesController.getInstance(account);
                if (controller.dialogsListsHideRead()) {
                    controller.sortDialogs(null);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
            }, 100);
        });
    }

    private static void changed(int account) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE));
        recountLater(account);
    }

    /** All folders in full, 300 ms after the first change: a stream of changes does not put it off. */
    private static void recountLater(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            final long now = SystemClock.elapsedRealtime();
            if (recountAt[account] > now) {
                return; // one is on its way and will see this change
            }
            recountAt[account] = now + 300;
            final MessagesStorage storage = MessagesStorage.getInstance(account);
            storage.getStorageQueue().postRunnable(() -> {
                storage.resetAllUnreadCounters(false);
                NotificationsController.getInstance(account).updateBadge();
            }, 300);
        });
    }

    // --- TGHub Sync ---

    /** The account's marks by their keys, as they are now. */
    static Map<String, Integer> all(int account) {
        return new java.util.HashMap<>(marks(account));
    }

    private static final boolean[] told = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    /**
     * The mark all devices agree on, where reads are held in the chat; {@code known} is the one they agreed on before.
     * It may be a lower one: what a stolen device had marked does not count any more. A mark of this device that the
     * others do not know yet stays. Display only, as every mark. For deleted messages it counts also where no reads
     * are held ({@link TGHubUnseen}).
     */
    static void fromSync(int account, long dialogId, long topicId, int known, int id) {
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubUnseen.onRead(account, dialogId));
        AndroidUtilities.runOnUIThread(() -> {
            final String key = key(dialogId, topicId);
            final Integer own = marks(account).get(key);
            if (topicId == 0 && id > 0 && active(account, dialogId) && hasTopics(account, dialogId)) {
                onViewedTogether(account, dialogId, id); // seen there with all topics in one list
            }
            if (!active(account, dialogId) || own != null && (own == id || own > known && own > id) || own == null && id <= 0) {
                return;
            }
            setMark(account, key, id, realUnread(account, dialogId, topicId));
            requestCount(account, key);
            NotificationsController.getInstance(account).tghubRemoveSeen(dialogId, Integer.MIN_VALUE);
            if (!told[account]) { // the lists, tabs and the open chat follow at once, once for all marks of a batch
                told[account] = true;
                MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                    told[account] = false;
                    changed(account);
                });
            }
        });
    }

    // --- the marks ---

    private static String key(long dialogId, long topicId) {
        return topicId == 0 ? Long.toString(dialogId) : dialogId + "_" + topicId;
    }

    /** The chat of such a key; 0 for a comments thread's. */
    private static long dialogOf(String key) {
        final int split = key.indexOf('_');
        return key.startsWith("c") ? 0 : Long.parseLong(split < 0 ? key : key.substring(0, split));
    }

    /** The topic of such a key, 0: the chat itself. Not for a comments thread's. */
    private static long topicOf(String key) {
        final int split = key.indexOf('_');
        return split < 0 ? 0 : Long.parseLong(key.substring(split + 1));
    }

    private static String commentsKey(long postDialogId, int postId) {
        return "c" + postDialogId + "_" + postId;
    }

    /** {@link #setMark}, unless the user has seen more meanwhile. */
    private static synchronized boolean moveMark(int account, String key, int from, int to) {
        final Integer now = marks(account).get(key);
        if (now == null || now != from) {
            return false;
        }
        setMark(account, key, to, 0);
        return true;
    }

    private static synchronized void setMark(int account, String key, int mark, int baseline) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) {
            return;
        }
        final SharedPreferences.Editor editor = preferences().edit();
        if (mark <= 0) {
            marks(account).remove(key);
            baselines[account].remove(key);
            editor.remove(userId + "_" + MARK + key);
            editor.remove(userId + "_" + BASELINE + key);
        } else {
            marks(account).put(key, mark);
            baselines[account].put(key, Math.max(0, baseline));
            editor.putInt(userId + "_" + MARK + key, mark);
            editor.putInt(userId + "_" + BASELINE + key, Math.max(0, baseline));
        }
        editor.apply();
    }

    private static synchronized Map<String, Integer> marks(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        Map<String, Integer> map = marks[account];
        if (map == null || loadedUserId[account] != userId) {
            map = new ConcurrentHashMap<>();
            final Map<String, Integer> bases = new ConcurrentHashMap<>();
            if (userId != 0) {
                final String prefix = userId + "_" + MARK;
                final String basePrefix = userId + "_" + BASELINE;
                for (Map.Entry<String, ?> entry : preferences().getAll().entrySet()) {
                    if (!(entry.getValue() instanceof Integer)) {
                        continue;
                    }
                    if (entry.getKey().startsWith(prefix)) {
                        map.put(entry.getKey().substring(prefix.length()), (Integer) entry.getValue());
                    } else if (entry.getKey().startsWith(basePrefix)) {
                        bases.put(entry.getKey().substring(basePrefix.length()), (Integer) entry.getValue());
                    }
                }
            }
            baselines[account] = bases;
            marks[account] = map;
            counts[account] = new ConcurrentHashMap<>();
            pending[account] = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
            loadedUserId[account] = userId;
        }
        return map;
    }

    /** What is set is on the disk when this returns, also what was only on its way there. */
    static void flush() {
        preferences().edit().commit();
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
