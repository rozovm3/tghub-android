package org.telegram.tghub.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** Ghost Mode on several devices, without the user interface. */
public class GhostRulesTest {

    private static final int READ = 0, ONLINE = 2;

    private final boolean[] on = new boolean[GhostRules.ITEMS], locked = new boolean[GhostRules.ITEMS];
    private final GhostRules rules = new GhostRules();
    private final GhostRules.Mode mode = new GhostRules.Mode() {
        @Override
        public boolean on(int item) {
            return on[item];
        }

        @Override
        public boolean locked(int item) {
            return locked[item];
        }
    };

    /** The value all devices have, as the client writes it down. */
    private final Long[] common = new Long[GhostRules.ITEMS];

    private boolean came(int item, Long value, int from) {
        final boolean turnOn = rules.came(mode, item, value, common[item], from);
        common[item] = value;
        on[item] |= turnOn;
        return turnOn;
    }

    @Test
    public void onTakesEffectAtOnceAndAgain() {
        assertTrue(came(READ, 1L, GhostRules.OTHER_DEVICE));
        assertFalse("on already: no second notice", came(READ, 1L, GhostRules.OTHER_DEVICE));
        on[READ] = false; // the user, only here
        rules.changedHere(READ);
        assertTrue("turned on once more elsewhere, though the common value was on", came(READ, 1L, GhostRules.OTHER_DEVICE));
    }

    @Test
    public void offWaitsUntilItIsSeen() {
        Arrays.fill(on, true);
        assertFalse(came(READ, 0L, GhostRules.OTHER_DEVICE));
        assertFalse(came(ONLINE, 0L, GhostRules.OTHER_DEVICE));
        assertTrue("until then the more private state holds", on[READ] && on[ONLINE]);
        final GhostRules restarted = new GhostRules();
        restarted.restore(rules.waiting());
        assertEquals(Arrays.asList(READ, ONLINE), restarted.due(mode));
        assertEquals("asking is not telling", Arrays.asList(READ, ONLINE), rules.due(mode));
        rules.changedHere(READ);
        assertEquals(Collections.singletonList(ONLINE), rules.due(mode));
    }

    @Test
    public void offIsOvertaken() {
        Arrays.fill(on, true);
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        came(READ, 1L, GhostRules.OTHER_DEVICE);
        assertTrue("on again elsewhere", rules.due(mode).isEmpty());
        came(READ, 1L, GhostRules.OTHER_DEVICE);
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        came(READ, null, GhostRules.OTHER_DEVICE);
        assertTrue("taken back with all that a stolen device wrote", rules.due(mode).isEmpty() && on[READ]);
    }

    @Test
    public void lockedStays() {
        Arrays.fill(on, true);
        locked[READ] = true;
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        assertEquals(0, rules.waiting());
        came(ONLINE, 0L, GhostRules.OTHER_DEVICE);
        locked[ONLINE] = true; // before the notice
        assertTrue(rules.due(mode).isEmpty());
        assertEquals(0, rules.waiting());
    }

    @Test
    public void offWhileCatchingUpIsLeftOut() {
        Arrays.fill(on, true);
        came(READ, 0L, GhostRules.CATCHING_UP);
        assertEquals(0, rules.waiting());
        on[READ] = false;
        assertTrue(came(READ, 1L, GhostRules.CATCHING_UP));
    }

    @Test
    public void repetitionsChangeNothing() {
        on[ONLINE] = true;
        for (int from : new int[]{GhostRules.REPEATED, GhostRules.OWN}) {
            assertFalse("what was turned off only here stays off", came(READ, 1L, from));
            came(ONLINE, 0L, from);
            assertEquals(0, rules.waiting());
        }
        came(ONLINE, 1L, GhostRules.OTHER_DEVICE);
        came(ONLINE, 0L, GhostRules.OTHER_DEVICE);
        came(ONLINE, 1L, GhostRules.REPEATED);
        assertEquals("nor what waits", Collections.singletonList(ONLINE), rules.due(mode));
    }

    /** The engine tells all settings again, e.g. after a stolen device was disconnected. */
    @Test
    public void theSameValueOnceMore() {
        Arrays.fill(on, true);
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        assertEquals(Collections.singletonList(READ), rules.due(mode));
        rules.changedHere(READ); // "Оставить здесь"
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        assertTrue("kept on here", rules.due(mode).isEmpty() && on[READ]);
        assertFalse("on already: nothing, and no notice", came(ONLINE, 1L, GhostRules.OTHER_DEVICE));
        came(ONLINE, 0L, GhostRules.OTHER_DEVICE);
        came(ONLINE, 0L, GhostRules.OTHER_DEVICE);
        assertEquals("not seen yet: it still waits", Collections.singletonList(ONLINE), rules.due(mode));
        came(READ, 1L, GhostRules.OTHER_DEVICE);
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        assertTrue("off after on is a new one", rules.due(mode).contains(READ));
    }

    @Test
    public void offKnownFromCatchingUpAndFromHere() {
        Arrays.fill(on, true);
        came(READ, 0L, GhostRules.CATCHING_UP);
        came(READ, 0L, GhostRules.OTHER_DEVICE);
        came(ONLINE, 0L, GhostRules.OWN);
        came(ONLINE, 0L, GhostRules.OTHER_DEVICE);
        assertEquals(0, rules.waiting());
    }

    @Test
    public void unknownItemsAreIgnored() {
        assertFalse(came(0, 0L, GhostRules.OTHER_DEVICE));
        assertFalse(rules.came(mode, 5, 1L, null, GhostRules.OTHER_DEVICE));
        assertFalse(rules.came(mode, -1, 1L, null, GhostRules.OTHER_DEVICE));
    }
}
