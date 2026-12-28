package org.telegram.tghub;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;

/**
 * TGHub: the saved deleted messages of an open chat that are not in its list yet, and what the list says about those the
 * user has not seen ({@code TGHubUnseen}). One that came from another device, or was saved a moment ago, is counted
 * before it has its place on the screen: until it has, showing the end of the chat does not make it seen.
 *
 * <p>UI thread. Nothing of Android here: {@code OpenCopiesTest}.
 */
public final class OpenCopies {

    /** The list of the open chat. */
    public interface Rows {
        boolean has(int id);

        /** Whether the place of this message is in the part of the history that is loaded. */
        boolean covers(int id);
    }

    /** What is read for the open chat at once. */
    static final int MOST = 200;

    private final Rows rows;
    /** They wait for the part of the history they belong to, or to be read. */
    private final HashSet<Integer> waiting = new HashSet<>();
    /** They are being read. */
    private final HashSet<Integer> asked = new HashSet<>();
    /** They were read, and this chat does not show them: of another topic, or there is nothing to show. */
    private final HashSet<Integer> absent = new HashSet<>();

    public OpenCopies(Rows rows) {
        this.rows = rows;
    }

    /** Other devices have saved these, or they could not take their place just now. */
    public void came(Collection<Integer> ids) {
        waiting.addAll(ids);
        absent.removeAll(ids);
    }

    /** Whether {@link #take} would give some. */
    public boolean ready() {
        for (int id : waiting) {
            if (!rows.has(id) && rows.covers(id)) {
                return true;
            }
        }
        return false;
    }

    /** Those to read now, newest first; {@link #taken} is told when it is done. */
    public ArrayList<Integer> take() {
        final ArrayList<Integer> now = new ArrayList<>();
        for (int id : new ArrayList<>(waiting)) {
            final boolean has = rows.has(id);
            if (has || rows.covers(id)) {
                waiting.remove(id);
                if (!has && !asked.contains(id)) {
                    now.add(id);
                }
            }
        }
        Collections.sort(now, Collections.reverseOrder());
        if (now.size() > MOST) {
            now.subList(MOST, now.size()).clear(); // the unseen ones of the rest are asked for by seenTill
        }
        asked.addAll(now);
        return now;
    }

    /** These were read, and those that belong here have been put into the list. True: some have no place in it. */
    public boolean taken(Collection<Integer> ids) {
        boolean any = false;
        for (int id : ids) {
            asked.remove(id);
            if (!rows.has(id) && !waiting.contains(id)) {
                absent.add(id);
                any = true;
            }
        }
        return any;
    }

    /**
     * How far the unseen copies are seen when the list has shown its messages up to {@code shown}: the last of those
     * before the first one that has not been shown, 0: none. One that has no row where the list should have it stops this
     * too, wherever its place is, and is asked for ({@link #ready}); if this chat does not show it, it does not.
     *
     * @param unseen the unseen copies of this chat or topic, oldest first
     * @param end nothing in the list is newer than {@code shown}, and nothing newer is to be loaded
     */
    public int seenTill(int[] unseen, int shown, boolean end) {
        int till = 0;
        boolean stopped = false;
        for (int id : unseen) {
            final boolean seen;
            if (rows.has(id)) {
                seen = id <= shown;
            } else if (absent.contains(id)) {
                seen = id <= shown || end;
            } else if (rows.covers(id)) {
                seen = false;
                if (!asked.contains(id)) {
                    waiting.add(id);
                }
            } else {
                seen = id <= shown; // far above, as Telegram takes its own messages there
            }
            stopped |= !seen;
            if (!stopped) {
                till = id;
            }
        }
        return till;
    }
}
