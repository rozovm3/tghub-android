package org.telegram.tghub;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;

public class ShownRowsTest {

    /** Unread messages and the last message of each topic. */
    private final HashMap<String, int[]> topics = new HashMap<>();
    private final ShownRows<Object, String> rows = new ShownRows<>(topic -> topics.get(topic).clone());
    private final Object first = new Object(), second = new Object();

    private void fillBoth() {
        topics.put("a", new int[]{3, 20});
        topics.put("b", new int[]{1, 30});
        rows.filled(first, "a");
        rows.filled(second, "b");
    }

    @Test
    public void nothingChanged() {
        fillBoth();
        assertFalse(rows.isOld(first));
        assertFalse(rows.isOld(second));
    }

    @Test
    public void onlyTheRowOfTheTopicThatWasSeenIsOld() {
        fillBoth();
        topics.put("a", new int[]{0, 20});
        assertTrue(rows.isOld(first));
        assertFalse(rows.isOld(second));
    }

    @Test
    public void anotherLastMessageWithTheSameCount() {
        fillBoth();
        topics.put("b", new int[]{1, 31});
        assertTrue(rows.isOld(second));
    }

    @Test
    public void aRowIsNewAgainOnceItIsFilled() {
        fillBoth();
        topics.put("a", new int[]{0, 20});
        rows.filled(first, "a");
        assertFalse(rows.isOld(first));
    }

    @Test
    public void aRowThatIsUsedAgainForAnotherTopicOrForNone() {
        fillBoth();
        rows.filled(first, "b");
        topics.put("a", new int[]{0, 20});
        assertFalse(rows.isOld(first));
        rows.filled(first, null);
        topics.put("b", new int[]{0, 30});
        assertFalse(rows.isOld(first));
        assertTrue(rows.isOld(second));
        assertFalse(rows.isOld(new Object()));
    }
}
