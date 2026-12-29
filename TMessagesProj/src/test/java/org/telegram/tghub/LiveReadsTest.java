package org.telegram.tghub;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;

public class LiveReadsTest {

    /** The newest first; a minus: a saved deleted message. {@code read}: up to which number they are read. */
    private static LiveReads.Rows rows(int read, int... ids) {
        return new LiveReads.Rows() {
            @Override
            public int size() {
                return ids.length;
            }

            @Override
            public boolean live(int index) {
                return ids[index] > 0;
            }

            @Override
            public int id(int index) {
                return Math.abs(ids[index]);
            }

            @Override
            public boolean unread(int index) {
                return Math.abs(ids[index]) > read;
            }
        };
    }

    private static int date(int[][] unread, Integer... deleted) throws Exception {
        final int[] at = {-1};
        return LiveReads.date(new LiveReads.Dates() {
            @Override
            public boolean next() {
                return ++at[0] < unread.length;
            }

            @Override
            public int id() {
                return unread[at[0]][0];
            }

            @Override
            public int date() {
                return unread[at[0]][1];
            }
        }, new HashSet<>(Arrays.asList(deleted)));
    }

    @Test
    public void aDeletedMessageAtTheEndOfATopicThatIsReadReadsNothing() {
        assertEquals(-1, LiveReads.before(rows(12, -20, 12, 11), 0, true, 12));
    }

    @Test
    public void whatIsBeforeItIsRead() {
        assertEquals(2, LiveReads.before(rows(10, -21, -20, 12, 11, 10), 0, true, 10));
        assertEquals(2, LiveReads.before(rows(10, -21, -20, 12, 11, 10), 0, false, 0));
    }

    @Test
    public void whatIsAfterItIsNot() {
        assertEquals(2, LiveReads.before(rows(10, 30, -20, 12), 1, true, 10));
        assertEquals(-1, LiveReads.before(rows(12, 30, -20, 12), 1, false, 0));
    }

    @Test
    public void nothingButDeletedMessages() {
        assertEquals(-1, LiveReads.before(rows(0, -21, -20), 0, true, 0));
        assertEquals(0, LiveReads.newest(rows(0, -21, -20)));
        assertEquals(0, LiveReads.newest(rows(0)));
    }

    @Test
    public void theNewestIsOneTelegramHas() {
        assertEquals(12, LiveReads.newest(rows(0, -20, 12, 11)));
        assertEquals(30, LiveReads.newest(rows(0, 30, -20, 12)));
    }

    @Test
    public void theOtherSideOfASecretChatIsNotToldTheDateOfWhatItDeleted() throws Exception {
        final int[][] unread = {{-9, 900}, {-8, 800}, {-7, 700}};
        assertEquals(900, date(unread));
        assertEquals(800, date(unread, -9));
        assertEquals(700, date(unread, -9, -8));
        assertEquals(0, date(unread, -9, -8, -7));
        assertEquals(0, date(new int[0][]));
    }
}
