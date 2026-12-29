package org.telegram.tghub;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LeftUnreadTest {

    /** A bot with topics: 10 were seen in the list of all topics, then others came. */
    private static int bot(int real, int after, Integer before, int seenInTopics) {
        return LeftUnread.byBoth(LeftUnread.byMark(real, after, before), LeftUnread.byTopics(real, seenInTopics));
    }

    @Test
    public void newMessagesSeenInTheirTopicsAreNotLeft() {
        assertEquals(5, bot(15, 5, 10, 0));
        assertEquals(0, bot(15, 5, 10, 15)); // all of them, on another device
        assertEquals(2, bot(15, 5, 10, 13)); // one topic of two
    }

    @Test
    public void theMarkOfTheChatStillCountsWithoutTheTopics() {
        assertEquals(5, bot(15, 5, 10, 3)); // the topics know of less
        assertEquals(0, bot(10, 0, 10, 0));
    }

    @Test
    public void messagesThatAreNotOnThePhone() {
        assertEquals(5, bot(15, -1, 10, 0));
        assertEquals(0, bot(15, -1, 10, 15));
        assertEquals(1, bot(15, -1, null, 14)); // the count at the mark is not known
        assertEquals(15, bot(15, -1, null, 0));
        assertEquals(0, LeftUnread.byMark(3, -1, 10)); // fewer than then: some were read meanwhile
    }

    @Test
    public void neverMoreThanTelegramHasAndNeverLessThanNone() {
        assertEquals(4, LeftUnread.byMark(4, 9, 0));
        assertEquals(0, LeftUnread.byTopics(4, 9));
        assertEquals(4, LeftUnread.byTopics(4, -1));
        assertEquals(0, bot(0, 3, 0, 0));
        assertEquals(-1, bot(-1, 3, 0, 2)); // as Telegram gave it
    }
}
