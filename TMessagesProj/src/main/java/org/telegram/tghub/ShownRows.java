package org.telegram.tghub;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * TGHub: what the rows of a list on the screen show, so that a change redraws those it concerns and no other. A row that
 * is gone is forgotten by itself.
 *
 * <p>UI thread. Nothing of Android here: {@code ShownRowsTest}.
 */
final class ShownRows<R, T> {

    /** What the row of this thing is to show now. */
    interface Now<T> {
        int[] of(T thing);
    }

    private static final class Shown<T> {
        final T thing;
        final int[] values;

        Shown(T thing, int[] values) {
            this.thing = thing;
            this.values = values;
        }
    }

    private final Map<R, Shown<T>> rows = new WeakHashMap<>();
    private final Now<T> now;

    ShownRows(Now<T> now) {
        this.now = now;
    }

    /** The row is filled for this thing now; null: for nothing that changes by itself. */
    void filled(R row, T thing) {
        if (thing == null) {
            rows.remove(row);
        } else {
            rows.put(row, new Shown<>(thing, now.of(thing)));
        }
    }

    /** Whether the row shows something else than it would if it were filled now. */
    boolean isOld(R row) {
        final Shown<T> shown = rows.get(row);
        return shown != null && !Arrays.equals(shown.values, now.of(shown.thing));
    }
}
