package org.telegram.tghub.sync;

import java.util.ArrayList;
import java.util.List;

/**
 * What a change of Ghost Mode on another device does here (docs/spec/sync-clients.md, "Режим призрака"): on, at once;
 * off, only on the open screen together with a notice. Until then it waits, and the more private state holds. The five
 * items of the common switch only. Any thread.
 */
public final class GhostRules {

    public static final int ITEMS = 5;

    /** Where a value comes from. */
    public static final int OTHER_DEVICE = 0,
        /** The engine repeats what this device has just said. */
        OWN = 1,
        /** The engine repeats the whole state. */
        REPEATED = 2,
        /** This device was connected a moment ago and is still reading what there was before. */
        CATCHING_UP = 3;

    /** Ghost Mode on this device. */
    public interface Mode {
        boolean on(int item);

        /** The user has locked the item: the common switch leaves it alone. */
        boolean locked(int item);
    }

    private int waiting;

    /**
     * {@code value} null: nobody has set it any more. {@code last}: the value all devices had before, null if none; the
     * engine may tell of the same one again, and that "off" is not a new one. Returns whether the item has to be turned
     * on now.
     */
    public synchronized boolean came(Mode mode, int item, Long value, Long last, int from) {
        if (item < 0 || item >= ITEMS || from == OWN || from == REPEATED) {
            return false;
        }
        if (value == null || value != 0) {
            waiting &= ~(1 << item);
            return value != null && !mode.on(item);
        }
        if (from == OTHER_DEVICE && (last == null || last != 0) && mode.on(item) && !mode.locked(item)) {
            waiting |= 1 << item;
        }
        return false;
    }

    /** The user has turned the item on or off here: that is newer than what waits. */
    public synchronized void changedHere(int item) {
        waiting &= ~(1 << item);
    }

    /** What is to be turned off once the user can see it. What does not apply any more is forgotten. */
    public synchronized List<Integer> due(Mode mode) {
        final List<Integer> result = new ArrayList<>();
        for (int item = 0; item < ITEMS; item++) {
            if ((waiting & 1 << item) == 0) {
                continue;
            }
            if (mode.on(item) && !mode.locked(item)) {
                result.add(item);
            } else {
                waiting &= ~(1 << item);
            }
        }
        return result;
    }

    /** What waits, to be kept over a restart. */
    public synchronized byte waiting() {
        return (byte) waiting;
    }

    public synchronized void restore(byte waiting) {
        this.waiting = waiting & (1 << ITEMS) - 1;
    }
}
