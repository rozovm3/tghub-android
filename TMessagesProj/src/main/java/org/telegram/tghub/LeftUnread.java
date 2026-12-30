package org.telegram.tghub;

/**
 * TGHub: how many of the unread messages Telegram counts in a chat are left without those the user has seen while reads
 * were held back ({@code TGHubSeen}).
 *
 * <p>Nothing of Android here: {@code LeftUnreadTest}.
 */
final class LeftUnread {

    private LeftUnread() {
    }

    /**
     * By the mark of the chat or topic itself. {@code after}: the unread messages after it, below 0 if they are not on
     * the phone; then what came since the mark by {@code before}, the count when it was set, or null.
     */
    static int byMark(int real, int after, Integer before) {
        if (real <= 0) {
            return real;
        }
        if (after < 0) {
            return before == null ? real : Math.max(0, real - before);
        }
        return Math.min(real, after);
    }

    /**
     * Of a chat where messages after the mark are missing on the phone: Telegram's count without what was seen, {@code before}
     * (null: not known), and not less than the messages {@code after} the mark that are there.
     */
    static int withGap(int real, int after, Integer before) {
        return Math.max(byMark(real, -1, before), Math.min(real, after));
    }

    /**
     * Of a topic with a mark: the messages {@code after} it, whatever Telegram counts. Its count may stand still where
     * the topic was never read, or be 0 in a list that came anew. {@code gap}: some messages after the mark are not on
     * the phone, and nobody knows how many: there is something, so not none.
     */
    static int ofTopic(int after, boolean gap) {
        return gap ? Math.max(1, after) : after;
    }

    /**
     * By the marks of the topics: {@code seen} of the messages are before them. {@code more}: a topic is known to have
     * something left. Then it is not none: the count of the chat may be lower than those of its topics.
     */
    static int byTopics(int real, int seen, boolean more) {
        if (real <= 0) {
            return more ? 1 : real;
        }
        return Math.max(more ? 1 : 0, real - Math.max(0, seen));
    }

    /**
     * Of a chat that has a mark of its own and marks of its topics: a bot with topics, seen in one list and topic by
     * topic. Each of them leaves out only what was seen, so the smaller number is the nearer one.
     */
    static int byBoth(int byMark, int byTopics) {
        return Math.min(byMark, byTopics);
    }

    /**
     * Whether a chat or topic with {@code before} unread messages and now {@code after} may come into a list of unread
     * chats, or leave it. Null: it has no mark, or nothing is known of it, and Telegram's count is shown.
     */
    static boolean turned(Integer before, Integer after) {
        return before == null || after == null || before > 0 != after > 0;
    }

    /**
     * Whether a chat with something unseen is missing in the app badge: Telegram's sum has it by {@code real} (null: not
     * at all), of which {@code left} are shown.
     */
    static boolean missingInBadge(Integer real, int left) {
        return real == null || real > 0 && left <= 0;
    }
}
