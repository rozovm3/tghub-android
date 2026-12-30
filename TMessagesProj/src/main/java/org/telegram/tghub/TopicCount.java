package org.telegram.tghub;

import java.util.Locale;

/**
 * What a forum topic (or a user's chat in a channel's direct messages) with a mark of Ghost Mode shows as unread
 * ({@link TGHubSeen}): the messages after the mark that are on the phone, whatever Telegram counts. Only the queries
 * and the arithmetic, no Android: tested by {@code TopicCountTest}.
 *
 * The read flag of the rows is not asked. A list of topics that comes anew saves the newest message of each without it,
 * and history from the server has it by the read position of the whole group; the topic's own position is before the
 * mark, so everything after the mark is unread.
 */
final class TopicCount {

    /** The first number a query gives, 0: none. */
    interface Rows {
        int number(String query) throws Exception;
    }

    /** The mark from now on: also after a real read that reached it, if something is left. 0: it goes, Telegram's count is right. */
    final int mark;
    /** The messages after it, below 0: nothing is known of them. */
    final int unread;
    /** Messages after the mark are missing on the phone: {@code unread} is the least there can be. */
    final boolean gap;
    /** There is something, and Telegram counts nothing. */
    final boolean uncounted;

    private TopicCount(int mark, int unread, boolean gap, boolean uncounted) {
        this.mark = mark;
        this.unread = unread;
        this.gap = gap;
        this.uncounted = uncounted;
    }

    /** {@code readMax}, {@code top}, {@code real}: the topic's real read position, newest message and unread count, by its row. */
    static TopicCount of(Rows rows, long dialogId, long topicId, int mark, int readMax, int top, int real) throws Exception {
        final int from = Math.max(mark, readMax);
        final boolean known = top <= from || rows.number(has(dialogId, topicId, top)) > 0;
        // (0 or 1, the newest one) is the gap of a topic that was never opened, (1, 1) is none
        final boolean gap = top > from && rows.number(gaps(dialogId, topicId, from, top)) > 0;
        final int after = rows.number(after(dialogId, topicId, from));
        if (readMax >= mark && after <= Math.max(0, real) && !(gap && !known && real <= 0)) {
            return new TopicCount(0, 0, false, false);
        }
        // The newest one may have just been deleted, the row still names it: what is left counts all the same
        final int unread = known || gap || after > 0 ? after : -1;
        return new TopicCount(from, unread, gap, real <= 0 && LeftUnread.ofTopic(unread, gap) > 0);
    }

    private static String where(long dialogId, long topicId) {
        return String.format(Locale.US, " WHERE uid = %d AND topic_id = %d", dialogId, topicId);
    }

    private static String has(long dialogId, long topicId, int id) {
        return "SELECT COUNT(*) FROM messages_topics" + where(dialogId, topicId) + " AND mid = " + id;
    }

    private static String gaps(long dialogId, long topicId, int from, int top) {
        return "SELECT COUNT(*) FROM messages_holes_topics" + where(dialogId, topicId) + " AND end > " + (from + 1) + " AND start < " + top;
    }

    private static String after(long dialogId, long topicId, int from) {
        return "SELECT COUNT(*) FROM messages_topics" + where(dialogId, topicId) + " AND out = 0 AND mid > " + from;
    }

    /** The message an opened topic starts at: the first one after the mark. */
    static String first(long dialogId, long topicId, int from) {
        return "SELECT min(mid) FROM messages_topics" + where(dialogId, topicId) + " AND out = 0 AND mid > " + from;
    }
}
