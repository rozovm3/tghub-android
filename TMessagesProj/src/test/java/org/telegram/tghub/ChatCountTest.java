package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** An ordinary chat with a mark, by the queries of {@link ChatCount} on rows in memory. */
public class ChatCountTest {

    /** As {@link TGHubSeen} shows it: {@code before} is the count when the mark was set. */
    private static int shown(TopicCountTest.Topic chat, int mark, Integer before) throws Exception {
        final ChatCount count = ChatCount.of(chat, TopicCountTest.GROUP, mark, chat.readMax);
        return count.gap ? LeftUnread.withGap(chat.real, count.after, count.seen >= 0 ? (Integer) count.seen : before)
            : LeftUnread.byMark(chat.real, count.after, before);
    }

    @Test
    public void theNewestMessageAfterAFullResyncIsDeleted() throws Exception {
        final TopicCountTest.Topic chat = new TopicCountTest.Topic(20, 10).come(30);
        chat.holes.add(new int[]{0, 30}); // all before it is gone from the phone
        assertEquals(10, shown(chat, 20, 0));
        chat.delete(30);
        chat.real = 9;
        assertEquals(9, shown(chat, 20, 0));
        chat.come(20); // also where the seen one is there
        chat.holes.set(0, new int[]{20, 30});
        assertEquals(9, shown(chat, 20, 0));
        chat.holes.clear(); // they are loaded
        chat.come(21, 22, 23, 24, 25, 26, 27, 28, 29);
        assertEquals(9, shown(chat, 20, 0));
        assertEquals(2, shown(chat, 27, 9));
    }

    @Test
    public void whatWasSeenIsTakenOff() throws Exception {
        final TopicCountTest.Topic chat = new TopicCountTest.Topic(15, 15).come(30);
        chat.holes.add(new int[]{0, 30}); // 16 to 20 were seen, and are gone too
        assertEquals(10, shown(chat, 20, 5));
        assertEquals(15, shown(chat, 20, null));
        assertEquals(1, shown(chat, 20, 15)); // not less than what is here
    }

    @Test
    public void seenUpToTheGap() throws Exception {
        final TopicCountTest.Topic chat = new TopicCountTest.Topic(20, 10).come(20, 21, 22, 30);
        chat.holes.add(new int[]{1, 1});
        chat.holes.add(new int[]{22, 30});
        assertEquals(8, shown(chat, 22, 10)); // the count at the mark had those in the gap
        chat.delete(30);
        chat.real = 9;
        assertEquals(7, shown(chat, 22, 10));
        chat.real = 2; // nothing was in the gap
        assertEquals(0, shown(chat, 22, 10));
    }

    @Test
    public void everythingIsHere() throws Exception {
        final TopicCountTest.Topic chat = new TopicCountTest.Topic(20, 3).come(20, 21, 22, 23);
        chat.holes.add(new int[]{0, 15}); // older history does not matter
        assertFalse(ChatCount.of(chat, TopicCountTest.GROUP, 21, 20).gap);
        assertEquals(2, shown(chat, 21, 1));
        assertEquals(0, shown(chat, 23, 3));
        chat.holes.add(new int[]{18, 23});
        assertTrue(ChatCount.of(chat, TopicCountTest.GROUP, 21, 20).gap);
        assertFalse(ChatCount.of(chat, TopicCountTest.GROUP, 23, 20).gap); // the newest one was seen
    }
}
