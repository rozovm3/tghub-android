package org.telegram.tghub;

import java.util.Locale;

/**
 * What an ordinary chat with a mark of Ghost Mode has after it ({@link TGHubSeen}): the unread messages on the phone, and
 * whether some may be missing there, as after a full resync. Then their number does not tell, whatever the newest message
 * is: it may have been deleted. Only the queries, no Android: tested by {@code ChatCountTest}.
 */
final class ChatCount {

    /** The unread messages after the mark that are on the phone. */
    final int after;
    /** Messages after the mark are missing on the phone. */
    final boolean gap;
    /** With a gap: how many of the unread messages Telegram counts are seen, below 0: some of those are missing too. */
    final int seen;

    private ChatCount(int after, boolean gap, int seen) {
        this.after = after;
        this.gap = gap;
        this.seen = seen;
    }

    static ChatCount of(TopicCount.Rows rows, long dialogId, int mark, int readMax) throws Exception {
        final String chat = " WHERE uid = " + dialogId;
        final String unread = "SELECT COUNT(*) FROM messages_v2" + chat + " AND out = 0 AND read_state IN(0,2) AND mid > ";
        final String gaps = "SELECT COUNT(*) FROM messages_holes" + chat + " AND end > %d AND start < %d";
        final int after = rows.number(unread + mark);
        if (rows.number(String.format(Locale.US, gaps, mark + 1L, Integer.MAX_VALUE)) == 0) {
            return new ChatCount(after, false, -1);
        }
        final boolean known = rows.number(String.format(Locale.US, gaps, readMax + 1L, mark)) == 0;
        return new ChatCount(after, true, known ? rows.number(unread + readMax + " AND mid < " + (mark + 1L)) : -1);
    }
}
