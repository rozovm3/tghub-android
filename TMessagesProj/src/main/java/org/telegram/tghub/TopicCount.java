package org.telegram.tghub;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

    /** The mark from now on: after a real read that reached it, that read position while something is left. 0: it goes, nothing is left. */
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
        if (readMax >= mark) {
            if (after == 0 && (known || !gap)) {
                return new TopicCount(0, 0, false, false);
            }
            // Not even where Telegram counts as many now: the next list from the server may have none of them again
            return new TopicCount(from, Math.max(after, real), gap, real <= 0);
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

    /** The message an opened topic starts at ({@code topicId} 0: a bot's list of all topics): the first one after the mark. */
    static String first(long dialogId, long topicId, int from) {
        return "SELECT min(mid) FROM " + (topicId == 0 ? "messages_v2 WHERE uid = " + dialogId : "messages_topics" + where(dialogId, topicId)) + " AND out = 0 AND mid > " + from;
    }

    /**
     * The newest message of a topic after {@code top}, which its row names as the newest: a list from the server may be
     * older than what came meanwhile. Not after {@code newest}, the last one the user could know of.
     */
    static String last(long dialogId, long topicId, int top, int newest) {
        return "SELECT max(mid) FROM messages_topics" + where(dialogId, topicId) + " AND out = 0 AND mid > " + top + " AND mid < " + (newest + 1L);
    }

    /**
     * The messages after the mark of a bot's list of all topics, without those that were read or seen in their topics:
     * {@code borders} has the position of each topic. By the rows alone too, for the same reasons. After a full resync the
     * topics still have messages that the chat has not: only what the chat has is taken off.
     */
    static int ofAll(Rows rows, long dialogId, int mark, Map<Long, Integer> borders) throws Exception {
        final String all = "SELECT COUNT(*) FROM messages_v2 WHERE uid = " + dialogId + " AND out = 0 AND mid > " + mark;
        int left = rows.number(all);
        for (Map.Entry<Long, Integer> topic : borders.entrySet()) {
            if (left > 0 && topic.getValue() > mark) {
                final String upTo = " AND mid < " + (topic.getValue() + 1L);
                left -= rows.number(all + upTo + " AND mid IN (SELECT mid FROM messages_topics" + where(dialogId, topic.getKey()) + " AND mid > " + mark + upTo + ")");
            }
        }
        return Math.max(0, left);
    }

    /** {@link #ofAll} without the messages of these topics, whatever was seen in them. */
    static int ofAllWithout(Rows rows, long dialogId, int mark, Map<Long, Integer> borders, Set<Long> topics) throws Exception {
        final Map<Long, Integer> all = new HashMap<>(borders);
        for (Long topicId : topics) {
            all.put(topicId, Integer.MAX_VALUE);
        }
        return ofAll(rows, dialogId, mark, all);
    }

    /** Whether the chat is in the list of chats: one that was left goes from there, and its topics stay in the database. */
    static boolean inList(Rows rows, long dialogId) throws Exception {
        return rows.number("SELECT COUNT(*) FROM dialogs WHERE did = " + dialogId) > 0;
    }
}
