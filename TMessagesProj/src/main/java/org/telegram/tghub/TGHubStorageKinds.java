package org.telegram.tghub;

/**
 * Which kinds the storage screen shows and which of them are ticked. The rows, the diagram and what is cleared all go by
 * this: a kind without a row is never ticked, so nothing goes that the user has not seen chosen.
 */
final class TGHubStorageKinds {

    private boolean[] saved = new boolean[TGHubHistoryStore.KIND_COUNT];
    private final boolean[] ticked = new boolean[TGHubHistoryStore.KIND_COUNT];
    private boolean known;

    /** What there is now. At first all of it is ticked; a kind that comes later is not, until the user ticks it. */
    void update(boolean[] saved) {
        for (int kind = 0; kind < ticked.length; kind++) {
            ticked[kind] = saved[kind] && (ticked[kind] || !known);
        }
        this.saved = saved.clone();
        known = true;
    }

    boolean isSaved(int kind) {
        return saved[kind];
    }

    boolean isTicked(int kind) {
        return ticked[kind];
    }

    void toggle(int kind) {
        ticked[kind] = saved[kind] && !ticked[kind];
    }

    /** The kinds to be cleared, as they are now; null if there are none. */
    boolean[] chosen() {
        for (boolean value : ticked) {
            if (value) {
                return ticked.clone();
            }
        }
        return null;
    }
}
