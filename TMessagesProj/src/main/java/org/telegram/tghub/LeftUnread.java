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

    /** By the marks of the topics: {@code seen} of the messages are before them. */
    static int byTopics(int real, int seen) {
        return real <= 0 ? real : Math.max(0, real - Math.max(0, seen));
    }

    /**
     * Of a chat that has a mark of its own and marks of its topics: a bot with topics, seen in one list and topic by
     * topic. Each of them leaves out only what was seen, so the smaller number is the nearer one.
     */
    static int byBoth(int byMark, int byTopics) {
        return Math.min(byMark, byTopics);
    }
}
