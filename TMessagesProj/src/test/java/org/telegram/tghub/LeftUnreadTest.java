package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LeftUnreadTest {

    /** A bot with topics: 10 were seen in the list of all topics, then others came. */
    private static int bot(int real, int after, Integer before, int seenInTopics) {
        return LeftUnread.byBoth(LeftUnread.byMark(real, after, before), LeftUnread.byTopics(real, seenInTopics, false));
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
        assertEquals(0, LeftUnread.byTopics(4, 9, false));
        assertEquals(4, LeftUnread.byTopics(4, -1, false));
        assertEquals(0, bot(0, 3, 0, 0));
        assertEquals(-1, bot(-1, 3, 0, 2)); // as Telegram gave it
    }

    @Test
    public void aTopicGoesByItsMarkAlone() {
        assertEquals(3, LeftUnread.ofTopic(3, false)); // also where Telegram counts none of them, or only the last one
        assertEquals(0, LeftUnread.ofTopic(0, false)); // seen, whatever Telegram counts
    }

    @Test
    public void aTopicWithAGapIsNeverEmpty() {
        assertEquals(1, LeftUnread.ofTopic(0, true));
        assertEquals(4, LeftUnread.ofTopic(4, true)); // those on the phone are known
    }

    @Test
    public void aSeenTopicDoesNotHideAnother() {
        // 5 seen in one topic, one new in another, but the group counts only 1: it was read further than its topics
        assertEquals(1, LeftUnread.byTopics(1, 5, true));
        assertEquals(1, LeftUnread.byTopics(6, 5, true));
        assertEquals(1, LeftUnread.byTopics(0, 0, true)); // new ones that Telegram does not count
        assertEquals(0, LeftUnread.byTopics(5, 5, false));
        assertEquals(0, LeftUnread.byTopics(0, 0, false));
    }

    @Test
    public void theListOfABotDoesNotCountTwice() {
        // the bot counts 3, its topic 1 of them; the topic shows all 3 that are after its mark
        assertEquals(3, LeftUnread.byTopics(3, Math.max(0, 1 - 3), true));
        assertEquals(0, LeftUnread.byBoth(LeftUnread.byMark(3, 0, 0), LeftUnread.byTopics(3, 0, true))); // all seen in the list of all
    }

    @Test
    public void aListOfUnreadChatsIsSortedWhenOneComesOrGoes() {
        assertTrue(LeftUnread.turned(0, 1)); // new, Telegram still counts none
        assertTrue(LeftUnread.turned(3, 0)); // seen
        assertFalse(LeftUnread.turned(3, 2)); // not at every message that is seen
        assertFalse(LeftUnread.turned(0, 0));
        assertTrue(LeftUnread.turned(null, 0)); // it went by Telegram's count until now
        assertTrue(LeftUnread.turned(1, null));
    }

    @Test
    public void theBadgeHasAChatOnce() {
        assertTrue(LeftUnread.missingInBadge(null, 0)); // Telegram counts nothing in it
        assertTrue(LeftUnread.missingInBadge(4, 0)); // it was taken off as seen
        assertFalse(LeftUnread.missingInBadge(4, 1));
        assertFalse(LeftUnread.missingInBadge(0, 0)); // it is there without a number
    }
}
