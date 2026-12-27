package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Сохранять дату чтения" (spec docs/spec/read-date-last-seen.md): when the other person read my messages, for the
 * cases in which Telegram does not say it. Only from the updates that come anyway; nothing is asked for. One record
 * per person, the last one: which messages were read, and when. Telegram's own answer always comes first.
 *
 * <p>An update that comes while the client is connected has the exact time. One that was caught up gives only an
 * interval: from the last moment up to which everything had come, until now.
 */
public final class TGHubReadDates {

    /** An update this many seconds old at most came when it happened (as Telegram itself judges it). */
    static final int FRESH = 30;

    /** For {@code after}: the time is exact. */
    static final int EXACT = -1;

    /** The messages after {@code minId} up to {@code maxId} were read at {@code date}, or between {@code after} and it. */
    static final class Read {
        final int minId, maxId, after, date;

        Read(int minId, int maxId, int after, int date) {
            this.minId = minId;
            this.maxId = maxId;
            this.after = after;
            this.date = date;
        }

        boolean has(int id) {
            return id > minId && id <= maxId;
        }
    }

    @SuppressWarnings("unchecked")
    private static final Map<Long, Read>[] maps = new Map[UserConfig.MAX_ACCOUNT_COUNT];
    /** User id of the account to the last moment up to which everything has come. */
    private static final Map<Long, Integer> contacts = new ConcurrentHashMap<>();

    private TGHubReadDates() {
    }

    // --- hooks ---

    /** In {@code MessagesController.processUpdates}, before Telegram decides what fits. Its queue. */
    public static void onUpdates(int account, TLRPC.Updates updates) {
        try {
            if (!TGHubHistorySettings.saveReadDates(account)) {
                return;
            }
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            final boolean fresh = Math.abs(now - updates.date) < FRESH;
            final List<TLRPC.Update> list = list(updates);
            final MessagesStorage storage = MessagesStorage.getInstance(account);
            final int pts = storage.getLastPtsValue();
            for (Map.Entry<Long, TL_update.TL_updateReadHistoryOutbox> read : reads(list).entrySet()) {
                final int max = read.getValue().max_id;
                // With an update missing before it, only of the last message is it known that it was not read before.
                final int min = follows(list, pts, read.getValue().pts) ? readBefore(account, read.getKey(), max) : max - 1;
                save(account, read.getKey(), min, max, fresh ? EXACT : contact(account), fresh ? updates.date : now);
            }
            final int last = lastPts(updates, list);
            if (fresh && last > 0) {
                final int date = updates.date;
                Utilities.stageQueue.postRunnable(() -> {
                    if (storage.getLastPtsValue() >= last) { // so nothing older is missing
                        setContact(account, date);
                    }
                });
            }
        } catch (RuntimeException e) {
            FileLog.e(e); // the updates themselves are more important
        }
    }

    /** The answer to "what was missed", asked with the state of {@code date}. The same queue. */
    public static void onDifference(int account, TLObject response, int date) {
        try {
            if (!(response instanceof TLRPC.updates_Difference) || !TGHubHistorySettings.saveReadDates(account)) {
                return;
            }
            final TLRPC.updates_Difference difference = (TLRPC.updates_Difference) response;
            if (contact(account) == 0) {
                setContact(account, date);
            }
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            for (Map.Entry<Long, TL_update.TL_updateReadHistoryOutbox> read : reads(difference.other_updates).entrySet()) {
                final int max = read.getValue().max_id;
                save(account, read.getKey(), readBefore(account, read.getKey(), max), max, contact(account), now);
            }
            if (difference instanceof TLRPC.TL_updates_difference) { // the last part: from here on nothing is missing
                setContact(account, difference.state.date);
            } else if (difference instanceof TLRPC.TL_updates_differenceEmpty) {
                setContact(account, difference.date);
            }
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    // --- what the updates say ---

    private static List<TLRPC.Update> list(TLRPC.Updates updates) {
        if (updates instanceof TLRPC.TL_updateShort) {
            final ArrayList<TLRPC.Update> one = new ArrayList<>();
            one.add(updates.update);
            return one;
        }
        return updates instanceof TLRPC.TL_updates || updates instanceof TLRPC.TL_updatesCombined ? updates.updates : new ArrayList<>();
    }

    /** The furthest one of each private chat. */
    static Map<Long, TL_update.TL_updateReadHistoryOutbox> reads(List<TLRPC.Update> updates) {
        final HashMap<Long, TL_update.TL_updateReadHistoryOutbox> reads = new HashMap<>();
        for (TLRPC.Update update : updates) {
            if (update instanceof TL_update.TL_updateReadHistoryOutbox) {
                final TL_update.TL_updateReadHistoryOutbox read = (TL_update.TL_updateReadHistoryOutbox) update;
                final long userId = read.peer instanceof TLRPC.TL_peerUser ? read.peer.user_id : 0;
                final TL_update.TL_updateReadHistoryOutbox other = reads.get(userId);
                if (userId != 0 && (other == null || other.max_id < read.max_id)) {
                    reads.put(userId, read);
                }
            }
        }
        return reads;
    }

    /** {pts, how many}, of the updates of private chats that say it. */
    private static int[] pts(TLRPC.Update update) {
        if (update instanceof TL_update.TL_updateReadHistoryOutbox) {
            return new int[]{((TL_update.TL_updateReadHistoryOutbox) update).pts, ((TL_update.TL_updateReadHistoryOutbox) update).pts_count};
        } else if (update instanceof TL_update.TL_updateReadHistoryInbox) {
            return new int[]{((TL_update.TL_updateReadHistoryInbox) update).pts, ((TL_update.TL_updateReadHistoryInbox) update).pts_count};
        } else if (update instanceof TL_update.TL_updateNewMessage) {
            return new int[]{((TL_update.TL_updateNewMessage) update).pts, ((TL_update.TL_updateNewMessage) update).pts_count};
        } else if (update instanceof TL_update.TL_updateEditMessage) {
            return new int[]{((TL_update.TL_updateEditMessage) update).pts, ((TL_update.TL_updateEditMessage) update).pts_count};
        } else if (update instanceof TL_update.TL_updateDeleteMessages) {
            return new int[]{((TL_update.TL_updateDeleteMessages) update).pts, ((TL_update.TL_updateDeleteMessages) update).pts_count};
        }
        return null;
    }

    /** Whether nothing is missing between the state {@code from} and the update with {@code to}. */
    static boolean follows(List<TLRPC.Update> updates, int from, int to) {
        final ArrayList<int[]> all = new ArrayList<>();
        for (TLRPC.Update update : updates) {
            final int[] pts = pts(update);
            if (pts != null) {
                all.add(pts);
            }
        }
        all.sort((a, b) -> Integer.compare(a[0], b[0]));
        for (int[] pts : all) {
            if (pts[0] - pts[1] == from) {
                from = pts[0];
            }
        }
        return from >= to;
    }

    private static int lastPts(TLRPC.Updates updates, List<TLRPC.Update> list) {
        int last = updates instanceof TLRPC.TL_updateShortMessage || updates instanceof TLRPC.TL_updateShortChatMessage ? updates.pts : 0;
        for (TLRPC.Update update : list) {
            final int[] pts = pts(update);
            if (pts != null) {
                last = Math.max(last, pts[0]);
            }
        }
        return last;
    }

    /** Up to which message the person had read until now. */
    private static int readBefore(int account, long userId, int max) {
        final MessagesController controller = MessagesController.getInstance(account);
        Integer before = controller.dialogs_read_outbox_max.get(userId);
        if (before == null) {
            before = MessagesStorage.getInstance(account).getDialogReadMax(true, userId);
        }
        // Nothing was read, or the chat is not known here: then this one message is certain, the earlier ones are not.
        return before == 0 ? max - 1 : before;
    }

    // --- the last moment up to which everything has come ---

    private static int contact(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        Integer contact = contacts.get(userId);
        if (contact == null) {
            contacts.put(userId, contact = TGHubHistorySettings.readContact(account));
        }
        return contact;
    }

    /** On the disk to the minute: after a restart the interval may be a little wider, never too narrow. */
    private static void setContact(int account, int date) {
        if (date > contact(account)) {
            contacts.put(UserConfig.getInstance(account).getClientUserId(), date);
            if (date - TGHubHistorySettings.readContact(account) >= 60) {
                TGHubHistorySettings.setReadContact(account, date);
            }
        }
    }

    // --- records ---

    private static Map<Long, Read> map(int account) {
        Map<Long, Read> map = maps[account];
        if (map == null) {
            synchronized (TGHubReadDates.class) {
                map = maps[account];
                if (map == null) {
                    map = new ConcurrentHashMap<>();
                    if (UserConfig.getInstance(account).getClientUserId() != 0) {
                        map.putAll(TGHubHistoryStore.getInstance(account).loadReadDates());
                    }
                    maps[account] = map;
                }
            }
        }
        return map;
    }

    /** Read at {@code date} if {@code after} is {@link #EXACT}, otherwise between them; 0: since when is not known. */
    private static void save(int account, long userId, int min, int max, int after, int date) {
        if (min >= max || after == 0) {
            return; // known already, or nothing that can be said
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            if (UserConfig.getInstance(account).getClientUserId() != self || !TGHubHistorySettings.saveReadDates(account) || !isPerson(account, userId)) {
                return;
            }
            final Read before = map(account).get(userId);
            if (before != null && before.maxId >= max) {
                return;
            }
            final Read read = new Read(min, max, after, date);
            map(account).put(userId, read);
            TGHubHistoryStore.getInstance(account).putReadDate(userId, read);
        });
    }

    /**
     * Whether it is a person of whom something may be kept: no bot, no service account, not the user, and no chat with
     * "Не сохранять". Storage queue.
     */
    static boolean isPerson(int account, long userId) {
        final TLRPC.User user = user(account, userId);
        return userId > 0 && userId != UserConfig.getInstance(account).getClientUserId() && user != null && isPerson(user)
            && TGHubChatExceptions.get(account, userId, TGHubChatExceptions.KIND_SAVE) != TGHubChatExceptions.NEVER;
    }

    static boolean isPerson(TLRPC.User user) {
        return !user.bot && !user.self && !user.support && !UserObject.isDeleted(user) && !UserObject.isReplyUser(user) && !UserObject.isAnonymous(user)
            && !UserObject.isService(user.id) && user.id != UserObject.VERIFY && !MessagesController.isSupportUser(user);
    }

    /** What is known of the person, also when Telegram has not loaded it yet. Storage queue. */
    static TLRPC.User user(int account, long userId) {
        final TLRPC.User user = MessagesController.getInstance(account).getUser(userId);
        return user != null && !user.min ? user : MessagesStorage.getInstance(account).getUser(userId);
    }

    static boolean any(int account) {
        return !map(account).isEmpty();
    }

    /** What the database no longer has: read again when needed. */
    static void forget(int account) {
        synchronized (TGHubReadDates.class) {
            maps[account] = null;
        }
    }

    static void preload(int account) {
        map(account);
    }

    /** The user logged out. */
    static void forgetContact(long userId) {
        contacts.remove(userId);
    }

    // --- showing ---

    /** Whether there is something to show for this message of mine. */
    public static boolean knows(MessageObject message) {
        return message != null && text(message.currentAccount, message.getDialogId(), message.getId(), message.messageOwner.date) != null;
    }

    /** Whether the official client would not ask for this message's date: it is too old, or the person hides it. */
    public static boolean telegramDoesNotAsk(int account, long dialogId, int messageDate) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.UserFull info = controller.getUserFull(dialogId);
        return info != null && info.read_dates_private
            || ConnectionsManager.getInstance(account).getCurrentTime() - messageDate >= controller.config.pmReadDateExpirePeriod.get();
    }

    /** "Прочитано в 23:18"; null when nothing is known. */
    public static String text(int account, long dialogId, int messageId, int messageDate) {
        if (dialogId <= 0 || !DialogObject.isUserDialog(dialogId) || messageId <= 0 || !TGHubHistorySettings.saveReadDates(account)) {
            return null;
        }
        final Read read = map(account).get(dialogId);
        if (read == null || !read.has(messageId)) {
            return null;
        }
        if (read.after == EXACT) {
            return TGHubStrings.readAt(TGHubTimes.day(read.date), TGHubTimes.time(read.date));
        }
        final int after = Math.max(read.after, messageDate); // not before it was sent
        final String from = TGHubTimes.time(after), to = TGHubTimes.time(read.date);
        if (!TGHubTimes.sameDay(after, read.date)) {
            return TGHubStrings.readBetween(null, TGHubTimes.dayAndTime(after), TGHubTimes.dayAndTime(read.date));
        }
        return from.equals(to) || after >= read.date ? TGHubStrings.readAt(TGHubTimes.day(read.date), to) : TGHubStrings.readBetween(TGHubTimes.day(read.date), from, to);
    }

    /** What shows them is drawn again. */
    static void refresh(int account) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_STATUS));
    }
}
