package org.telegram.tghub;

import android.util.SparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TGHub, "Непрочитанное удалённое" (docs/spec/message-history.md): somebody else's message that was deleted before the
 * user saw it, and is saved here, stays in the counters until the user gets to it. Display only: Telegram's read state,
 * its requests and answers are never touched.
 *
 * <p>What the user has seen: the larger of the real read and the mark of {@link TGHubSeen}, which rises for such a copy
 * also where no reads are held. A copy after it is unseen and is added to the count that is shown
 * ({@link TGHubSeen#unread}). Which copies may be unseen is kept in the database of the saved ones ({@code unseen}),
 * decided when they are saved: what was saved before this existed has nothing there and counts as seen. A secret chat
 * keeps deleted messages in Telegram's own database, where they stay unread by themselves.
 *
 * <p>Written on the storage queue, read by any thread.
 */
public final class TGHubUnseen {

    /** The unseen copies of a chat, by id; {@code topics} beside them: 0 where the chat has none. Never changed. */
    private static final class Copies {
        final int[] ids;
        final long[] topics;

        Copies(ArrayList<long[]> all) {
            Collections.sort(all, (a, b) -> Long.compare(a[0], b[0]));
            ids = new int[all.size()];
            topics = new long[all.size()];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = (int) all.get(i)[0];
                topics[i] = all.get(i)[1];
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static final Map<Long, Copies>[] chats = new Map[UserConfig.MAX_ACCOUNT_COUNT];

    static {
        for (int account = 0; account < chats.length; account++) {
            chats[account] = new ConcurrentHashMap<>();
        }
    }

    private TGHubUnseen() {
    }

    // --- what is shown ---

    /** The unseen copies of a chat ({@code topicId} 0: with those of all its topics) or of one topic. Any thread. */
    public static int count(int account, long dialogId, long topicId) {
        final Copies copies = chats[account].get(dialogId);
        int count = 0;
        if (copies != null) {
            final Borders borders = new Borders(account, dialogId);
            for (int i = 0; i < copies.ids.length; i++) {
                if (borders.unseen(copies, i, topicId)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** They themselves, oldest first. */
    public static int[] unseen(int account, long dialogId, long topicId) {
        final Copies copies = chats[account].get(dialogId);
        if (copies == null) {
            return NONE;
        }
        final int[] unseen = new int[copies.ids.length];
        final Borders borders = new Borders(account, dialogId);
        int count = 0;
        for (int i = 0; i < copies.ids.length; i++) {
            if (borders.unseen(copies, i, topicId)) {
                unseen[count++] = copies.ids[i];
            }
        }
        return Arrays.copyOf(unseen, count);
    }

    private static final int[] NONE = {};

    /** The oldest unseen copy of a chat or topic, 0: none. */
    public static int first(int account, long dialogId, long topicId) {
        final Copies copies = chats[account].get(dialogId);
        if (copies != null) {
            final Borders borders = new Borders(account, dialogId);
            for (int i = 0; i < copies.ids.length; i++) {
                if (borders.unseen(copies, i, topicId)) {
                    return copies.ids[i];
                }
            }
        }
        return 0;
    }

    /**
     * The number on the open chat's "to the end" button beside Telegram's: the unseen copies. Not those that Telegram
     * still counts there, a message that was deleted while the chat was open and shows as unread. UI thread.
     */
    public static int more(int account, long dialogId, long topicId, SparseArray<MessageObject> open) {
        final Copies copies = chats[account].get(dialogId);
        int count = 0;
        if (copies != null) {
            final Borders borders = new Borders(account, dialogId);
            for (int i = 0; i < copies.ids.length; i++) {
                if (borders.unseen(copies, i, topicId)) {
                    final MessageObject message = open.get(copies.ids[i]);
                    count += message != null && message.isUnread() ? 0 : 1;
                }
            }
        }
        return count;
    }

    /**
     * Whether something in the chat is unread that Telegram's own count does not have: unseen copies, or messages of a
     * topic after the user's mark. Then the menus offer "Read", not "Mark as unread".
     */
    public static boolean any(int account, TLRPC.Dialog dialog) {
        return dialog != null && (count(account, dialog.id, 0) > 0 || dialog.unread_count <= 0 && TGHubSeen.active(account, dialog.id) && TGHubSeen.unread(account, dialog) > 0);
    }

    /** Whether this message is an unseen copy. */
    public static boolean is(int account, long dialogId, int id) {
        final Copies copies = chats[account].get(dialogId);
        final int at = copies == null ? -1 : Arrays.binarySearch(copies.ids, id);
        return at >= 0 && new Borders(account, dialogId).unseen(copies, at, 0);
    }

    /** Whether this message is a saved deleted one that the user has seen: nothing unread begins with it. */
    public static boolean passed(int account, long dialogId, int id) {
        return TGHubHistory.isCopy(account, dialogId, id) && !is(account, dialogId, id);
    }

    /**
     * Where the unread messages begin on the page a chat or topic opens with ({@code MessagesController.processLoadedMessages}):
     * {@code firstUnread} by Telegram or the oldest unseen copy, if it is on the page: the older of the two.
     */
    public static int firstUnread(int account, long dialogId, long topicId, int unread, int firstUnread, ArrayList<TLRPC.Message> page) {
        final int first = first(account, dialogId, topicId);
        for (int i = 0; first != 0 && i < page.size(); i++) {
            if (page.get(i).id == first) {
                return unread > 0 && firstUnread > 0 ? Math.min(first, firstUnread) : first;
            }
        }
        return firstUnread;
    }

    /**
     * For a page that is read from Telegram's database: the oldest unseen copy (0: none), and how far down the page has to
     * reach for nothing to lie between them: to the next message, before the next gap (nobody knows what is in a gap).
     */
    private static final Map<TLRPC.messages_Messages, int[]> openings = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Hook in {@code MessagesStorage.getMessagesInternal}, a chat or topic opens where its unread messages begin and its
     * page is about to be read. Before Telegram notes a gap in front of the oldest message it has: in a chat that was
     * never opened that is the first message left, and the copies would be in the gap. Storage queue.
     */
    public static void onOpening(int account, SQLiteDatabase database, TLRPC.messages_Messages page, long dialogId, long topicId) {
        final int first = first(account, dialogId, topicId);
        int reach = 0;
        if (first != 0) {
            final String where = " WHERE uid = " + dialogId + (topicId != 0 ? " AND topic_id = " + topicId : "");
            final String messages = topicId != 0 ? "messages_topics" : "messages_v2";
            final String gaps = topicId != 0 ? "messages_holes_topics" : "messages_holes";
            try {
                reach = Math.min(least(database, "SELECT min(mid) FROM " + messages + where + " AND mid > " + first),
                    least(database, "SELECT min(start) FROM " + gaps + where + " AND end > " + first));
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        openings.put(page, new int[]{first, reach});
    }

    private static int least(SQLiteDatabase database, String query) throws Exception {
        final SQLiteCursor cursor = database.queryFinalized(query);
        try {
            return cursor.next() && !cursor.isNull(0) ? cursor.intValue(0) : Integer.MAX_VALUE;
        } finally {
            cursor.dispose();
        }
    }

    /**
     * From which id on the page a chat or topic opens with shows saved copies: its own first message {@code from}, or the
     * oldest unseen copy where nothing else can lie between them, no other message and no gap. Without it a copy older
     * than everything that is left would be missing on the page, and the unread messages would seem to begin after it.
     *
     * @param askedFrom the message the server was asked from, 0: from the end
     * @param all there is nothing older than this page, if it came from the server
     */
    static int from(int account, TLRPC.messages_Messages page, long dialogId, long topicId, int askedFrom, boolean all, int from) {
        final int[] opening = openings.remove(page);
        if (opening == null) { // from the server: it answers with some older than the asked one, if there are any
            final int first = first(account, dialogId, topicId);
            return first != 0 && (askedFrom > 0 ? from >= askedFrom : all) ? Math.min(first, from) : from;
        }
        return opening[0] != 0 && from <= opening[1] ? Math.min(opening[0], from) : from;
    }

    /** The last message of what the open chat shows with this one: of its album. */
    public static int lastOf(MessageObject message, MessageObject.GroupedMessages album) {
        int last = message.getId();
        for (int i = 0; album != null && i < album.messages.size(); i++) {
            last = Math.max(last, album.messages.get(i).getId());
        }
        return last;
    }

    /** The chats that have some. */
    static Collection<Long> chats(int account) {
        return chats[account].keySet();
    }

    /** The same for a query on the chats, with those that have unseen messages Telegram does not count: a condition that is never true where there are none. */
    public static String chatsForQuery(int account) {
        final StringBuilder list = new StringBuilder();
        final HashSet<Long> all = new HashSet<>(chats[account].keySet());
        all.addAll(TGHubSeen.uncounted(account));
        for (Long dialogId : all) {
            list.append(list.length() == 0 ? "" : ",").append(dialogId.longValue());
        }
        return "(" + list + ")";
    }

    /** Adds a topic's to the forum's numbers ({@code TopicsController.getForumUnreadCount}): topics with something unread, and messages in those not muted. */
    public static void addTopic(int account, long dialogId, TLRPC.TL_forumTopic topic, int[] counts) {
        final long topicId = TGHubSeen.topicId(account, dialogId, topic);
        final int copies = chats[account].containsKey(dialogId) ? count(account, dialogId, topicId) : 0;
        if (copies > 0) {
            counts[0] += TGHubSeen.live(account, dialogId, topicId, topic.unread_count) > 0 ? 0 : 1;
            counts[3] += MessagesController.getInstance(account).isDialogMuted(dialogId, topic.id) ? 0 : copies;
        }
    }

    /** Adds the forums that have some to those with something unread: 1 each ({@code MessagesStorage.calcUnreadCounters}). Storage queue. */
    public static void addForums(int account, LongSparseIntArray unread) {
        TGHubSeen.addForums(account, unread); // first: the copies are added to its numbers
        for (Map.Entry<Long, Copies> chat : chats[account].entrySet()) {
            final long[] topics = chat.getValue().topics;
            if ((topics[0] != 0 || isForum(account, chat.getKey())) && count(account, chat.getKey(), 0) > 0) {
                unread.put(chat.getKey(), 1);
            }
        }
    }

    /** Whether a topic of this forum has some. */
    static boolean anyUnmuted(int account, long dialogId) {
        final Copies copies = chats[account].get(dialogId);
        if (copies != null) {
            final Borders borders = new Borders(account, dialogId);
            final MessagesController controller = MessagesController.getInstance(account);
            for (int i = 0; i < copies.ids.length; i++) {
                if (borders.unseen(copies, i, 0) && !controller.isDialogMuted(dialogId, borders.topic(copies.topics[i]))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What the user has seen of a chat and its topics, as far as this process knows it now. */
    private static final class Borders {
        final int account;
        final long dialogId;
        final boolean topics;
        final boolean forum;
        private final HashMap<Long, Integer> known = new HashMap<>();

        Borders(int account, long dialogId) {
            this.account = account;
            this.dialogId = dialogId;
            topics = hasTopics(account, dialogId);
            forum = topics && MessagesController.getInstance(account).isForum(dialogId);
        }

        /** The chat may have become a forum, or stopped being one, since the copy was saved. */
        long topic(long saved) {
            return !topics ? 0 : saved == 0 && forum ? GENERAL : saved;
        }

        int of(long topic) {
            Integer border = known.get(topic);
            if (border == null) {
                border = Math.max(TGHubSeen.mark(account, dialogId, topic), realRead(account, dialogId, topic));
                known.put(topic, border);
            }
            return border;
        }

        boolean unseen(Copies copies, int i, long topicId) {
            final long topic = topic(copies.topics[i]);
            return (topicId == 0 || topicId == topic) && copies.ids[i] > of(topic);
        }
    }

    /** Whether what is unread in this chat is counted by its topics (a channel's direct messages: its admins' chats). */
    private static boolean hasTopics(int account, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (controller.isForum(dialogId)) {
            return true;
        }
        final TLRPC.Chat chat = dialogId < 0 ? controller.getChat(-dialogId) : null;
        return chat != null && chat.monoforum && ChatObject.canManageMonoForum(account, chat);
    }

    /** The topic a message is in, by the database: the chat may not be loaded yet. Storage queue. */
    private static long topicOf(int account, long dialogId, TLRPC.Message message) {
        if (isForum(account, dialogId)) {
            final long topic = MessageObject.getTopicId(account, message, true);
            return topic == 0 ? GENERAL : topic;
        }
        if (message.saved_peer_id == null || !MessagesStorage.getInstance(account).isForum(dialogId, MessagesStorage.FORUM_TYPE_DIRECT)) {
            return 0;
        }
        final long user = DialogObject.getPeerDialogId(message.saved_peer_id);
        return TGHubSeen.intQuery(account, String.format(Locale.US, "SELECT COUNT(*) FROM topics WHERE did = %d AND topic_id = %d", dialogId, user)) > 0 ? user : 0;
    }

    private static final int GENERAL = 1;

    private static boolean isForum(int account, long dialogId) {
        return MessagesStorage.getInstance(account).isForum(dialogId, MessagesStorage.FORUM_TYPE_CHAT | MessagesStorage.FORUM_TYPE_BOT);
    }

    private static int realRead(int account, long dialogId, long topic) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (topic == 0) {
            final Integer read = controller.dialogs_read_inbox_max.get(dialogId);
            return read == null ? 0 : read;
        }
        final TLRPC.TL_forumTopic loaded = controller.getTopicsController().findTopic(-dialogId, topic);
        return loaded == null ? 0 : loaded.read_inbox_max_id;
    }

    // --- what is seen ---

    /**
     * The open chat ({@code topicId} 0) or topic has shown its messages up to {@code id}, the user reads it: the mark
     * rises to the last unseen copy among them, with or without Ghost Mode. UI thread.
     */
    public static void onShown(int account, long dialogId, long topicId, int id) {
        see(account, dialogId, topicId, id);
    }

    /** "Прочитать", "Отметить как прочитанное", "Прочитать все" and the like: the whole chat, or a topic of it. UI thread. */
    public static void seeAll(int account, long dialogId, long topicId) {
        see(account, dialogId, topicId, Integer.MAX_VALUE);
    }

    private static void see(int account, long dialogId, long topicId, int id) {
        final Copies copies = chats[account].get(dialogId);
        if (copies == null) {
            return;
        }
        final Borders borders = new Borders(account, dialogId);
        final HashMap<Long, Integer> last = new HashMap<>();
        for (int i = 0; i < copies.ids.length && copies.ids[i] <= id; i++) {
            if (borders.unseen(copies, i, topicId)) {
                last.put(borders.topic(copies.topics[i]), copies.ids[i]);
            }
        }
        for (Map.Entry<Long, Integer> topic : last.entrySet()) {
            TGHubSeen.raiseForCopy(account, dialogId, topic.getKey(), topic.getValue());
        }
        if (!last.isEmpty()) {
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> settle(account, dialogId));
        }
    }

    /**
     * The user marks a chat as read that has nothing unread but copies: they are seen, and there is nothing to ask
     * Telegram for. False: Telegram's own way goes on, with the copies seen. UI thread.
     */
    public static boolean onMarkRead(int account, TLRPC.Dialog dialog) {
        if (dialog == null || count(account, dialog.id, 0) == 0) {
            return false;
        }
        boolean more = dialog.unread_count > 0 || dialog.unread_mark || dialog.unread_mentions_count > 0;
        final ArrayList<TLRPC.TL_forumTopic> topics = hasTopics(account, dialog.id) ? MessagesController.getInstance(account).getTopicsController().getTopics(-dialog.id) : null;
        more |= TGHubSeen.uncounted(account).contains(dialog.id); // the topics may not be loaded
        for (int i = 0; topics != null && i < topics.size() && !more; i++) {
            more = hasMore(account, dialog.id, topics.get(i));
        }
        seeAll(account, dialog.id, 0);
        return !more;
    }

    /** The same for a topic. */
    public static boolean onMarkRead(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        final long topicId = TGHubSeen.topicId(account, dialogId, topic);
        if (count(account, dialogId, topicId) == 0) {
            return false;
        }
        final boolean more = hasMore(account, dialogId, topic);
        seeAll(account, dialogId, topicId);
        return !more;
    }

    /** Whether the topic has anything unread but copies, by Telegram's counts or by the user's mark. */
    private static boolean hasMore(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        return topic.unread_count > 0 || topic.unread_mentions_count > 0 || TGHubSeen.live(account, dialogId, TGHubSeen.topicId(account, dialogId, topic), topic.unread_count) > 0;
    }

    /** "Прочитать все" in a folder of the chats list (-1: everywhere). Storage queue. */
    public static void seeAllOf(int account, int folderId) {
        for (Long dialogId : new ArrayList<>(chats[account].keySet())) {
            if (folderId < 0 || TGHubSeen.intQuery(account, String.format(Locale.US, "SELECT COUNT(*) FROM dialogs WHERE did = %d AND folder_id = %d", dialogId, folderId)) > 0) {
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> seeAll(account, dialogId, 0));
            }
        }
    }

    // --- keeping it (storage queue) ---

    /** The account's storage opened. */
    static void load(int account) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return;
        }
        final HashMap<Long, ArrayList<long[]>> all = TGHubHistoryStore.getInstance(account).unseen(0);
        chats[account].keySet().retainAll(all.keySet());
        for (Long dialogId : all.keySet()) {
            check(account, dialogId);
        }
    }

    static void forget(int account) {
        chats[account].clear();
    }

    /**
     * Messages were just saved because somebody deleted them, or were saved already by another device that heard of it
     * first, right before Telegram deletes them: those the user has not seen count from now on.
     */
    static void onSaved(int account, Collection<TLRPC.Message> messages) {
        final HashSet<Long> changed = new HashSet<>();
        for (TLRPC.Message message : messages) {
            final long dialogId = message.dialog_id;
            if (message.out || message.id <= 0 || DialogObject.isEncryptedDialog(dialogId) || dialogId == UserConfig.getInstance(account).getClientUserId()) {
                continue;
            }
            final long topic = topicOf(account, dialogId, message);
            if (message.id > border(account, dialogId, topic)) { // Telegram still has them here: it deletes them after this
                TGHubHistoryStore.getInstance(account).setUnseen(dialogId, message.id, topic);
                changed.add(dialogId);
            }
        }
        for (Long dialogId : changed) {
            read(account, dialogId);
        }
        if (!changed.isEmpty()) {
            TGHubSeen.countAgain(account, changed);
        }
    }

    /**
     * What the user has seen of a chat or topic by the databases: the real read and our mark, that of the other devices
     * too. All of it, where Telegram has no row for it: then no counter is shown that could ever go away.
     */
    private static int border(int account, long dialogId, long topic) {
        int border = Integer.MAX_VALUE;
        SQLiteCursor cursor = null;
        try {
            final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
            cursor = database.queryFinalized(topic == 0 ? String.format(Locale.US, "SELECT inbox_max FROM dialogs WHERE did = %d", dialogId)
                : String.format(Locale.US, "SELECT max_read_id FROM topics WHERE did = %d AND topic_id = %d", dialogId, topic));
            if (cursor.next()) {
                border = cursor.intValue(0);
            }
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
        border = Math.max(border, TGHubSeen.mark(account, dialogId, topic));
        border = Math.max(border, realRead(account, dialogId, topic));
        return Math.max(border, TGHubHistoryStore.getInstance(account).sync.seen(topic == 0 ? Long.toString(dialogId) : dialogId + "_" + topic));
    }

    /** What has been seen meanwhile does not count any more, also after the next start. */
    static void settle(int account, long dialogId) {
        check(account, dialogId);
        TGHubSeen.countAgain(account, Collections.singleton(dialogId));
    }

    /**
     * Which copies of the chat are unseen: not what the user has seen, here or on another device, nor (it came from
     * another device) what Telegram still has here. That one it counts itself until it deletes it too.
     */
    private static void check(int account, long dialogId) {
        final TGHubHistoryStore store = TGHubHistoryStore.getInstance(account);
        final HashSet<Long> done = new HashSet<>();
        final ArrayList<long[]> all = store.unseen(dialogId).get(dialogId);
        for (int i = 0; all != null && i < all.size(); i++) {
            final long topic = all.get(i)[1];
            if (done.add(topic)) {
                store.setSeen(dialogId, topic, border(account, dialogId, topic == 0 && isForum(account, dialogId) ? GENERAL : topic));
            }
        }
        final ArrayList<long[]> left = store.unseen(dialogId).get(dialogId);
        for (int from = 0; left != null && from < left.size(); from += 500) {
            final StringBuilder ids = new StringBuilder();
            for (int i = from; i < Math.min(left.size(), from + 500); i++) {
                ids.append(i == from ? "" : ",").append(left.get(i)[0]);
            }
            SQLiteCursor cursor = null;
            try {
                cursor = MessagesStorage.getInstance(account).getDatabase().queryFinalized(String.format(Locale.US, "SELECT mid FROM messages_v2 WHERE uid = %d AND mid IN (%s)", dialogId, ids));
                while (cursor.next()) {
                    store.setSeen(dialogId, cursor.intValue(0));
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }
        }
        read(account, dialogId);
    }

    /** Hook where a real read is saved, or a topic goes ({@code MessagesStorage}). */
    public static void onRead(int account, long dialogId) {
        TGHubSeen.onRead(account, dialogId);
        if (chats[account].containsKey(dialogId)) {
            settle(account, dialogId);
        }
    }

    /** Copies of the chat (0: of any) have come or gone, by the user, by age or by Sync. */
    static void onChanged(int account, long dialogId) {
        final HashSet<Long> changed = new HashSet<>();
        if (dialogId == 0) {
            changed.addAll(chats[account].keySet());
            load(account);
            changed.addAll(chats[account].keySet());
        } else {
            final boolean had = chats[account].containsKey(dialogId);
            read(account, dialogId);
            if (had || chats[account].containsKey(dialogId)) {
                changed.add(dialogId);
            }
        }
        if (!changed.isEmpty()) {
            TGHubSeen.countAgain(account, changed);
        }
    }

    /** TGHub Sync has changed what is saved of this chat. */
    static void onCame(int account, long dialogId) {
        final boolean had = chats[account].containsKey(dialogId);
        check(account, dialogId);
        if (had || chats[account].containsKey(dialogId)) {
            TGHubSeen.countAgain(account, Collections.singleton(dialogId));
        }
    }

    /** The user cleared the chat's history or deleted the chat: what is saved stays, and is seen. */
    static void onOwnClear(int account, long dialogId) {
        TGHubHistoryStore.getInstance(account).setAllSeen(dialogId);
        onChanged(account, dialogId);
    }

    private static void read(int account, long dialogId) {
        final ArrayList<long[]> all = TGHubHistoryStore.getInstance(account).unseen(dialogId).get(dialogId);
        if (all == null || all.isEmpty()) {
            chats[account].remove(dialogId);
        } else {
            chats[account].put(dialogId, new Copies(all));
        }
    }
}
