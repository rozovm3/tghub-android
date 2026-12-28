package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

public class OpenCopiesTest {

    /** What is in the list; it is loaded from {@code from} to its end. */
    private final TreeSet<Integer> list = new TreeSet<>();
    private int from = 0, till = Integer.MAX_VALUE;

    private final OpenCopies copies = new OpenCopies(new OpenCopies.Rows() {
        @Override
        public boolean has(int id) {
            return list.contains(id);
        }

        @Override
        public boolean covers(int id) {
            return id >= from && id <= till;
        }
    });

    private int atEnd(int... unseen) {
        return copies.seenTill(unseen, list.isEmpty() ? 0 : list.last(), true);
    }

    private void put(Integer... ids) {
        list.addAll(Arrays.asList(ids));
    }

    /** The store gives {@code found} of those the chat has asked for. */
    private boolean read(Integer... found) {
        final ArrayList<Integer> now = copies.take();
        put(found);
        return copies.taken(now);
    }

    @Test
    public void theLastRowsAreCopies() {
        put(10, 20, 21, 22);
        assertEquals(20, copies.seenTill(new int[]{20, 21, 22}, 20, false));
        assertEquals(22, atEnd(20, 21, 22));
        assertFalse(copies.ready());
    }

    @Test
    public void oneThatHasNoRowYetIsNotSeenAtTheEnd() {
        put(10, 20);
        assertEquals(20, atEnd(20, 30));
        assertTrue(copies.ready()); // nobody has told of it, the list asks
        assertFalse(read(30));
        assertEquals(20, copies.seenTill(new int[]{20, 30}, 20, false)); // it is below the screen
        assertEquals(30, atEnd(20, 30));
        assertFalse(copies.ready());
    }

    @Test
    public void whileItIsBeingRead() {
        put(10);
        copies.came(Collections.singleton(30));
        final List<Integer> now = copies.take();
        assertEquals(Collections.singletonList(30), now);
        assertEquals(0, atEnd(30));
        assertFalse(copies.ready()); // not asked for twice
        assertTrue(copies.take().isEmpty());
        put(30);
        copies.taken(now);
        assertEquals(30, atEnd(30));
    }

    @Test
    public void oneAboveTheScreenWithoutItsRow() {
        put(10, 40);
        assertEquals(0, atEnd(20, 40));
        assertEquals(10, atEnd(10, 20, 40));
        read(20);
        assertEquals(40, atEnd(20, 40));
    }

    @Test
    public void farAboveWhatIsLoaded() {
        from = 30;
        put(30, 40);
        assertEquals(40, atEnd(5, 40));
        assertFalse(copies.ready());
    }

    @Test
    public void belowWhatIsLoaded() {
        till = 40;
        put(30, 40);
        assertEquals(40, copies.seenTill(new int[]{40, 50}, 40, false));
        assertFalse(copies.ready());
    }

    @Test
    public void theCounterDoesNotStay() {
        put(10);
        assertEquals(0, atEnd(30, 31));
        assertTrue(read(31)); // 30 is of another topic, or cannot be read
        assertEquals(31, atEnd(30, 31));
        assertEquals(30, copies.seenTill(new int[]{30, 31}, 30, false));
        list.remove(31);
        assertEquals(0, copies.seenTill(new int[]{30}, 10, false)); // the end is not on the screen
        copies.came(Collections.singleton(30)); // the other device has it anew
        assertEquals(0, atEnd(30));
        assertTrue(copies.ready());
    }

    @Test
    public void nothingButCopies() {
        assertEquals(0, atEnd(7, 8));
        read(7, 8);
        assertEquals(7, copies.seenTill(new int[]{7, 8}, 7, false));
        assertEquals(8, atEnd(7, 8));
    }

    @Test
    public void anEmptyChatWithOneThatCannotBeShown() {
        assertEquals(0, atEnd(7));
        assertTrue(read());
        assertEquals(7, atEnd(7));
    }

    @Test
    public void theListCouldNotTakeIt() {
        put(10);
        copies.came(Collections.singleton(30));
        final List<Integer> now = copies.take();
        copies.came(Collections.singleton(30)); // the history is loaded anew
        assertFalse(copies.taken(now));
        assertEquals(0, atEnd(30));
        assertTrue(copies.ready());
    }

    @Test
    public void moreThanAreReadAtOnce() {
        final int[] unseen = new int[OpenCopies.MOST + 50];
        final ArrayList<Integer> all = new ArrayList<>();
        for (int i = 0; i < unseen.length; i++) {
            unseen[i] = 100 + i;
            all.add(unseen[i]);
        }
        put(10);
        copies.came(all);
        ArrayList<Integer> now = copies.take();
        assertEquals(OpenCopies.MOST, now.size());
        assertEquals(unseen[unseen.length - 1], (int) now.get(0));
        list.addAll(now);
        copies.taken(now);
        assertEquals(0, atEnd(unseen)); // the older ones are not there
        now = copies.take();
        assertEquals(50, now.size());
        list.addAll(now);
        copies.taken(now);
        assertEquals(unseen[unseen.length - 1], atEnd(unseen));
    }
}
