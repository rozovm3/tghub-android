package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The queries of {@link TopicCount} run on rows in memory, with the read flags Telegram leaves there. */
public class TopicCountTest {

    static final long GROUP = -100, TOPIC = 7, OTHER = 8;

    /** The tables of messages and {@code messages_holes_topics} of a chat with topics, and the row of one topic. */
    static final class Topic implements TopicCount.Rows {
        final List<int[]> messages = new ArrayList<>(); // messages_topics: mid, out, read_state, topic
        final List<int[]> chat = new ArrayList<>(); // messages_v2, the same
        final List<int[]> holes = new ArrayList<>(); // start, end
        boolean inList = true;
        int readMax, top, real;

        Topic(int readMax, int real) {
            this.readMax = readMax;
            this.real = real;
        }

        /** REPLACE INTO messages_topics. */
        void put(int id, boolean out, boolean read) {
            put(id, out, read, TOPIC);
        }

        void put(int id, boolean out, boolean read, long topic) {
            delete(id);
            messages.add(new int[]{id, out ? 1 : 0, read ? 1 : 0, (int) topic});
            chat.add(new int[]{id, out ? 1 : 0, read ? 1 : 0, 0});
        }

        /** New messages, as they come while the app runs. */
        Topic come(int... ids) {
            for (int id : ids) {
                put(id, false, false);
                top = Math.max(top, id);
            }
            return this;
        }

        void delete(int id) {
            messages.removeIf(row -> row[0] == id);
            chat.removeIf(row -> row[0] == id);
        }

        /** The list of topics comes anew: the newest message is saved again, and without its unread flag. */
        void reload(int count) {
            real = count;
            put(top, false, true);
        }

        TopicCount count(int mark) throws Exception {
            return TopicCount.of(this, GROUP, TOPIC, mark, readMax, top, real);
        }

        int shown(int mark) throws Exception {
            final TopicCount count = count(mark);
            return count.unread < 0 || count.mark == 0 ? real : LeftUnread.ofTopic(count.unread, count.gap);
        }

        /** In the list of all topics of a bot, read or seen in them up to there. */
        int all(int mark, int topic, int other) throws Exception {
            final Map<Long, Integer> borders = new HashMap<>();
            borders.put(TOPIC, topic);
            borders.put(OTHER, other);
            return TopicCount.ofAll(this, GROUP, mark, borders);
        }

        int opensAt(int mark) throws Exception {
            return number(TopicCount.first(GROUP, TOPIC, mark));
        }

        private static final Pattern QUERY = Pattern.compile("SELECT (COUNT\\(\\*\\)|min\\(mid\\)|max\\(mid\\)) FROM (\\w+) WHERE (.+)");
        private static final Pattern CONDITION = Pattern.compile("(\\w+) (=|<|>|IN) ?(-?\\d+|\\([\\d,]+\\))");

        private static final String AMONG = " AND mid IN (";

        @Override
        public int number(String query) {
            final int among = query.indexOf(AMONG);
            if (among < 0) {
                return number(query, null);
            }
            final List<Integer> ids = new ArrayList<>();
            final String inner = query.substring(among + AMONG.length(), query.length() - 1).replace("SELECT mid ", "SELECT max(mid) ");
            for (int[] row : messages) { // one by one, as the numbers of a query are not kept
                if (number(inner + " AND mid = " + row[0], null) != 0) {
                    ids.add(row[0]);
                }
            }
            return number(query.substring(0, among), ids);
        }

        private int number(String query, List<Integer> among) {
            final Matcher parts = QUERY.matcher(query);
            assertTrue(query, parts.matches());
            final boolean ofMessages = parts.group(2).equals("messages_topics") || parts.group(2).equals("messages_v2");
            if (parts.group(2).equals("dialogs")) {
                return parts.group(3).equals("did = " + GROUP) && inList ? 1 : 0;
            }
            assertTrue(query, ofMessages || parts.group(2).equals("messages_holes_topics") || parts.group(2).equals("messages_holes"));
            int count = 0, least = 0, last = 0;
            for (int[] row : !ofMessages ? holes : parts.group(2).equals("messages_v2") ? chat : messages) {
                boolean fits = among == null || among.contains(row[0]);
                for (String condition : parts.group(3).split(" AND ")) {
                    final Matcher one = CONDITION.matcher(condition);
                    assertTrue(condition, one.matches());
                    fits &= fits(value(one.group(1), row, ofMessages), one.group(2), one.group(3));
                }
                if (fits) {
                    count++;
                    least = least == 0 ? row[0] : Math.min(least, row[0]);
                    last = Math.max(last, row[0]);
                }
            }
            return parts.group(1).startsWith("C") ? count : parts.group(1).startsWith("min") ? least : last;
        }

        private static long value(String column, int[] row, boolean ofMessages) {
            switch (column) {
                case "uid": return GROUP;
                case "topic_id": assertTrue("messages_v2 has no topics", !ofMessages || row[3] != 0); return ofMessages ? row[3] : TOPIC;
                case "mid": case "start": return row[0];
                case "out": case "end": return row[1];
                case "read_state": return row[2];
                default: throw new AssertionError(column);
            }
        }

        private static boolean fits(long value, String how, String with) {
            switch (how) {
                case "=": return value == Long.parseLong(with);
                case "<": return value < Long.parseLong(with);
                case ">": return value > Long.parseLong(with);
                default: return ("," + with.substring(1, with.length() - 1) + ",").contains("," + value + ",");
            }
        }
    }

    @Test
    public void theListComesAnewTwice() throws Exception {
        final Topic topic = new Topic(100, 0).come(140, 150, 151);
        assertEquals(1, topic.shown(150));
        topic.reload(0);
        topic.reload(0);
        assertEquals(1, topic.shown(150));
        assertEquals(151, topic.opensAt(150));
        topic.come(152);
        topic.reload(1);
        topic.reload(0);
        assertEquals(2, topic.shown(150));
        assertEquals(151, topic.opensAt(150));
        assertEquals(0, topic.shown(152));
        assertTrue(topic.count(150).uncounted);
        assertFalse(topic.count(152).uncounted);
    }

    @Test
    public void theNewestMessageWasDeleted() throws Exception {
        final Topic topic = new Topic(0, 0).come(199, 200, 201);
        topic.delete(201);
        assertEquals(1, topic.shown(199)); // the topic's row still names 201
        assertEquals(200, topic.opensAt(199));
        topic.top = 200;
        assertEquals(1, topic.shown(199));
        topic.delete(200);
        assertEquals(-1, topic.count(199).unread); // nothing is known: Telegram's count
        assertFalse(topic.count(199).uncounted);
        topic.top = 199;
        assertEquals(0, topic.count(199).unread);
    }

    /** A topic seen up to 26, which Telegram has as read up to 25 with nothing unread. */
    private static Topic seen() {
        return new Topic(25, 0).come(25, 26);
    }

    @Test
    public void messagesThatCameWhileTheAppWasClosed() throws Exception {
        final Topic all = seen().come(27, 28, 29, 30); // all of them were sent again
        assertEquals(4, all.shown(26));
        assertTrue(all.count(26).uncounted);
        for (int count : new int[]{0, 5}) { // what the list of topics tells
            final Topic newest = seen(); // only the newest one came, with the list
            newest.top = 30;
            newest.reload(count);
            assertEquals(1, newest.shown(26));
            assertEquals(count == 0, newest.count(26).uncounted);
            newest.come(31);
            assertEquals(2, newest.shown(26));

            final Topic cleared = new Topic(25, count); // the group was too far behind: its topics came anew
            cleared.top = 30;
            cleared.holes.add(new int[]{0, 30});
            assertEquals(1, cleared.shown(26)); // before the newest message is saved
            cleared.reload(count);
            assertEquals(1, cleared.shown(26));
            cleared.come(31);
            assertEquals(2, cleared.shown(26));
        }
    }

    @Test
    public void theCountOfTelegramComesAndGoes() throws Exception {
        final Topic topic = seen();
        assertEquals(26, topic.count(26).mark);
        assertEquals(0, topic.count(26).unread);
        topic.come(27);
        for (int count : new int[]{0, 1, 0}) {
            topic.reload(count);
            assertEquals(26, topic.count(26).mark);
            assertEquals(1, topic.shown(26));
            assertEquals(27, topic.opensAt(26));
        }
    }

    @Test
    public void twoUnseenWhereTelegramCountsOne() throws Exception {
        for (int readMax : new int[]{24, 25}) {
            final Topic topic = new Topic(readMax, 0).come(24, 25, 26); // 26 is not seen, and nothing else is known after a start
            topic.reload(0);
            assertEquals(1, topic.shown(25));
            topic.come(27);
            topic.real = 1;
            assertEquals(2, topic.shown(25));
        }
    }

    @Test
    public void theLastCountedMessageWasDeleted() throws Exception {
        final Topic topic = seen().come(27);
        topic.reload(1);
        topic.delete(27); // it had no unread flag: Telegram's count stays
        topic.top = 26;
        assertEquals(0, topic.count(26).unread);
        assertFalse(topic.count(26).uncounted);
    }

    @Test
    public void readWithoutAKnownNewestMessage() throws Exception {
        final Topic topic = seen().come(27);
        topic.top = 0;
        assertEquals(1, topic.shown(26));
        assertEquals(27, topic.number(TopicCount.last(GROUP, TOPIC, topic.top, 27))); // the mark goes there
        assertEquals(0, topic.count(27).unread);
        topic.delete(27);
        topic.top = topic.readMax = 27; // it was deleted and the row still names it: "Read" reaches it
        assertEquals(0, topic.count(26).mark);
    }

    @Test
    public void myOwnMessagesDoNotCount() throws Exception {
        final Topic topic = new Topic(0, 0).come(10, 11);
        topic.put(12, true, false);
        topic.top = 12;
        assertEquals(1, topic.shown(10));
    }

    @Test
    public void aRealReadPassesTheMark() throws Exception {
        final Topic topic = new Topic(0, 0).come(20, 25, 26);
        assertEquals(2, topic.shown(20));
        topic.reload(0);
        topic.readMax = 25; // another device read up to there
        final TopicCount count = topic.count(20);
        assertEquals(25, count.mark);
        assertEquals(1, count.unread);
        assertEquals(26, topic.opensAt(count.mark));
        topic.real = 1; // counted here by the rows when that read came, or by Telegram
        assertEquals(25, topic.count(20).mark);
        assertEquals(1, topic.shown(20));
        assertEquals(1, topic.shown(25));
        topic.reload(0); // the next list has none of them again
        assertEquals(25, topic.count(25).mark);
        assertEquals(1, topic.shown(25));
        assertTrue(topic.count(25).uncounted);
        topic.real = 3; // Telegram knows of more, not all of it is here
        assertEquals(3, topic.shown(25));
        topic.real = 0;
        topic.readMax = 26; // all of it was read
        assertEquals(0, topic.count(25).mark);
    }

    @Test
    public void aGapAfterTheMark() throws Exception {
        final Topic topic = new Topic(0, 0).come(50);
        topic.top = 90;
        topic.holes.add(new int[]{0, 90}); // the newest message is not saved yet
        assertEquals(1, topic.shown(50));
        topic.readMax = 60;
        assertEquals(60, topic.count(50).mark); // still something after it
        topic.put(90, true, false); // it is my own: Telegram's none is right
        assertEquals(0, topic.count(50).mark);
        topic.readMax = 0;
        topic.holes.set(0, new int[]{1, 1}); // everything is here
        topic.come(91);
        assertEquals(1, topic.shown(50));
        assertFalse(topic.count(50).gap);
    }

    @Test
    public void readWithAnOlderNewestMessage() throws Exception {
        final Topic topic = new Topic(0, 0).come(20, 26, 27);
        topic.top = 26; // a list from the server from before 27 came
        assertEquals(2, topic.shown(20));
        assertEquals(27, topic.number(TopicCount.last(GROUP, TOPIC, topic.top, 27)));
        assertEquals(0, topic.number(TopicCount.last(GROUP, TOPIC, topic.top, 26))); // 27 came after the tap
        topic.readMax = 26; // "Read"
        assertEquals(1, topic.shown(20));
        assertEquals(0, topic.shown(27)); // the mark goes on to it
        assertEquals(0, topic.number(TopicCount.last(GROUP, TOPIC, 27, 27)));
    }

    @Test
    public void theListOfAllTopicsOfABot() throws Exception {
        final Topic bot = new Topic(100, 1).come(140, 150);
        bot.put(151, false, false, OTHER);
        assertEquals(1, bot.all(150, 150, 0));
        bot.put(151, false, true, OTHER); // the list of topics came anew
        assertEquals(1, bot.all(150, 150, 0));
        assertEquals(151, bot.number(TopicCount.first(GROUP, 0, 150)));
        assertEquals(0, bot.all(150, 150, 151)); // seen or read in its topic
        bot.come(152);
        bot.put(153, true, false);
        assertEquals(2, bot.all(150, 150, 0));
        assertEquals(1, bot.all(150, 150, 151));
        assertEquals(1, bot.all(150, 152, 0));
        assertEquals(0, bot.all(152, 0, 0));
    }

    @Test
    public void theIconLeavesOutTheMutedTopicsOfABot() throws Exception {
        final Topic bot = new Topic(100, 1).come(150);
        final Map<Long, Integer> borders = new HashMap<>();
        borders.put(TOPIC, 150);
        borders.put(OTHER, 0);
        final Set<Long> muted = Collections.singleton(OTHER);
        bot.put(151, false, false, OTHER);
        assertEquals(1, TopicCount.ofAll(bot, GROUP, 150, borders)); // the row shows it
        assertEquals(0, TopicCount.ofAllWithout(bot, GROUP, 150, borders, muted));
        assertEquals(1, TopicCount.ofAllWithout(bot, GROUP, 150, borders, Collections.emptySet()));
        bot.come(152); // in a topic that is not muted
        assertEquals(1, TopicCount.ofAllWithout(bot, GROUP, 150, borders, muted));
        assertEquals(0, (int) borders.get(OTHER));
    }

    @Test
    public void aGroupThatWasLeftIsNotInTheList() throws Exception {
        final Topic group = seen().come(27);
        assertTrue(TopicCount.inList(group, GROUP));
        group.inList = false;
        assertTrue(group.count(26).uncounted); // its topics are still there
        assertFalse(TopicCount.inList(group, GROUP));
    }

    @Test
    public void theListOfAllTopicsOfABotAfterAFullResync() throws Exception {
        final Topic bot = new Topic(100, 1).come(150, 151, 152, 153, 154, 155, 156, 157, 158, 159, 160);
        assertEquals(0, bot.all(150, 160, 0));
        bot.chat.clear(); // the topics keep theirs
        bot.put(161, false, true, OTHER);
        assertEquals(1, bot.all(150, 160, 0));
        bot.put(160, false, true); // and a seen one is loaded again
        assertEquals(1, bot.all(150, 160, 0));
        assertEquals(0, bot.all(150, 160, 161));
    }
}
