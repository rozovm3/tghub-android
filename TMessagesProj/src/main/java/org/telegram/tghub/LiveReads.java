package org.telegram.tghub;

import java.util.Set;

/**
 * TGHub: up to which message a chat is read when saved deleted messages stand in it. A read position is the number or the
 * date of a message Telegram has: never that of a saved deleted one, which would tell that it is still here. Seeing one
 * reads what is before it, as if it were not there; that it is seen itself is kept on this device ({@code TGHubUnseen}).
 *
 * <p>Nothing of Android here: {@code LiveReadsTest}.
 */
public final class LiveReads {

    /** The list of the open chat, the newest message first. */
    public interface Rows {
        int size();

        /** Whether it is a message of this chat that Telegram has. */
        boolean live(int index);

        int id(int index);

        /** Whether it is incoming and not read. */
        boolean unread(int index);
    }

    /** Unread incoming messages of a secret chat, the newest first. */
    public interface Dates {
        boolean next() throws Exception;

        int id() throws Exception;

        int date() throws Exception;
    }

    private LiveReads() {
    }

    /**
     * The place of the newest message to be read now that the saved deleted one at {@code from} is on the screen, or -1:
     * nothing new. A topic, comments and direct messages ({@code thread}) are read by number, {@code readTill} is how far
     * they are; another chat by its unread messages.
     */
    public static int before(Rows rows, int from, boolean thread, int readTill) {
        for (int a = Math.max(0, from), N = rows.size(); a < N; a++) {
            if (!rows.live(a)) {
                continue;
            }
            if (thread) {
                return rows.id(a) > readTill ? a : -1;
            } else if (rows.unread(a)) {
                return a;
            }
        }
        return -1;
    }

    /** The number of the newest message that Telegram has, or 0: there is none in the list. */
    public static int newest(Rows rows) {
        for (int a = 0, N = rows.size(); a < N; a++) {
            if (rows.live(a)) {
                return rows.id(a);
            }
        }
        return 0;
    }

    /** Up to which date a secret chat is read for the other side, or 0: it has deleted all that is unread here. */
    public static int date(Dates unread, Set<Integer> deleted) throws Exception {
        while (unread.next()) {
            if (!deleted.contains(unread.id())) {
                return unread.date();
            }
        }
        return 0;
    }
}
