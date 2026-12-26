package org.telegram.tghub;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

/**
 * The order in which new media is downloaded before its chat is opened ({@link TGHubMediaAhead}): the newest first, a few
 * photos and voice messages and one larger file at a time, never more than the last 50 of a chat. Only the order: what
 * is downloaded and how, others decide. One thread.
 */
final class TGHubAheadQueue {

    static final int MOST_IN_CHAT = 50;
    /** Photos and voice messages at a time, as in Telegram's own auto-download; of all else, one. */
    static final int SMALL = 3, LARGE = 1;
    /** So often a download is tried that fails, or that something else stops. */
    static final int FAILURES = 2, STOPS = 5;
    static final long AGAIN = 30_000L;
    /** One that takes longer lets the next one go; Telegram's loader goes on with it. */
    static final long LONG = 10 * 60_000L;

    static final class Item {
        final String name;
        final long dialogId;
        final int id, date;
        final boolean small;
        /** The message. */
        final Object message;
        /** It was started here, not by an open chat or Telegram itself. */
        boolean own;
        private int failures, stops;
        private long since, notBefore;

        Item(String name, long dialogId, int id, int date, boolean small, Object message) {
            this.name = name;
            this.dialogId = dialogId;
            this.id = id;
            this.date = date;
            this.small = small;
            this.message = message;
        }

        private boolean isNewerThan(Item other) {
            final int turns = failures + stops, others = other.failures + other.stops;
            return turns != others ? turns < others : date != other.date ? date > other.date : id > other.id;
        }
    }

    interface Loader {
        /** Whether the network and the settings allow it now. */
        boolean allows();

        void start(Item item);

        void stop(Item item);

        long now();

        /** {@link #check} is to be called again after so many milliseconds. */
        void wake(long after);
    }

    private final Loader loader;
    private final ArrayList<Item> waiting = new ArrayList<>();
    private final HashMap<String, Item> active = new HashMap<>();

    TGHubAheadQueue(Loader loader) {
        this.loader = loader;
    }

    void add(Item item) {
        if (active.containsKey(item.name)) {
            return;
        }
        int inChat = 0;
        Item oldest = null;
        for (Item other : waiting) {
            if (other.name.equals(item.name)) {
                return;
            }
            if (other.dialogId == item.dialogId) {
                inChat++;
                if (oldest == null || other.date < oldest.date || other.date == oldest.date && other.id < oldest.id) {
                    oldest = other;
                }
            }
        }
        if (inChat >= MOST_IN_CHAT) {
            if (item.date < oldest.date || item.date == oldest.date && item.id < oldest.id) {
                return;
            }
            waiting.remove(oldest);
        }
        waiting.add(item);
    }

    boolean isActive(Item item) {
        return active.get(item.name) == item;
    }

    boolean isEmpty() {
        return waiting.isEmpty() && active.isEmpty();
    }

    void clear() {
        waiting.clear();
        active.clear();
    }

    /** Starts what may start, or stops all when it is not allowed any more: it goes on when it is again. */
    void check() {
        if (!loader.allows()) {
            for (Item item : new ArrayList<>(active.values())) {
                active.remove(item.name);
                waiting.add(item);
                if (item.own) {
                    item.own = false;
                    loader.stop(item);
                }
            }
            return;
        }
        final long now = loader.now();
        int small = 0, large = 0;
        for (Iterator<Item> each = active.values().iterator(); each.hasNext(); ) {
            final Item item = each.next();
            if (now - item.since >= LONG) {
                each.remove();
            } else if (item.small) {
                small++;
            } else {
                large++;
            }
        }
        long wake = active.isEmpty() ? Long.MAX_VALUE : LONG;
        while (true) {
            Item next = null;
            for (Item item : waiting) {
                if (item.small ? small >= SMALL : large >= LARGE) {
                    continue;
                }
                if (item.notBefore > now) {
                    wake = Math.min(wake, item.notBefore - now);
                } else if (next == null || item.isNewerThan(next)) {
                    next = item;
                }
            }
            if (next == null) {
                break;
            }
            waiting.remove(next);
            next.since = now;
            active.put(next.name, next);
            wake = Math.min(wake, LONG);
            if (next.small) {
                small++;
            } else {
                large++;
            }
            loader.start(next);
        }
        if (wake != Long.MAX_VALUE) {
            loader.wake(wake);
        }
    }

    /** It is here, or not wanted any more. */
    void end(String name) {
        if (active.remove(name) != null) {
            check();
        }
    }

    void failed(String name, boolean stopped) {
        final Item item = active.remove(name);
        if (item == null) {
            return;
        }
        item.own = false;
        if (stopped ? ++item.stops < STOPS : ++item.failures < FAILURES) {
            item.notBefore = loader.now() + AGAIN;
            waiting.add(item);
        }
        check();
    }
}
