package org.telegram.tghub;

import android.os.SystemClock;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Locale;

/**
 * What "Работать в фоне" costs, hour by hour since the process began: numbers for {@code dumpsys activity service} (the
 * system resets its own battery statistics when the cable comes). Numbers only: no chats, no accounts. Kept in memory,
 * never written or sent.
 */
final class TGHubBackgroundStats {

    static final int UPDATE = 0, LOST = 1, BACK = 2, ASKED = 3, ERROR = 4, ALARM = 5, PHOTO = 6,
        AWAKE_UPDATE = 7, AWAKE_LOST = 8, AWAKE_PHOTO = 9, AWAKE_ALARM = 10, SIZE = 11;

    private static final String[] NAMES = {"updates", "lost", "back", "asked", "errors", "alarms", "photos",
        "awake:update", "awake:lost", "awake:photo", "awake:alarm"};
    private static final int HOURS = 48;
    private static final long HOUR = 60 * 60_000L;

    private static final long since = SystemClock.elapsedRealtime();
    private static final long[][] counted = new long[HOURS][SIZE];
    /** Which hour each line of {@link #counted} is of. */
    private static final long[] hours = new long[HOURS];

    private TGHubBackgroundStats() {
    }

    static void add(int what, long value) {
        add(what, value, SystemClock.elapsedRealtime() - since);
    }

    static synchronized void add(int what, long value, long time) {
        final long hour = time / HOUR;
        final int line = (int) (hour % HOURS);
        if (hours[line] != hour) {
            hours[line] = hour;
            Arrays.fill(counted[line], 0);
        }
        counted[line][what] += value;
    }

    static void print(PrintWriter out) {
        print(out, SystemClock.elapsedRealtime() - since);
    }

    /** The seconds the phone was kept awake may overlap: they are what was asked for. */
    static synchronized void print(PrintWriter out, long time) {
        final long last = time / HOUR;
        out.println("hours since the start: " + String.format(Locale.US, "%.1f", time / (double) HOUR) + ", awake in seconds");
        final StringBuilder head = new StringBuilder("hour");
        for (String name : NAMES) {
            head.append(' ').append(name);
        }
        out.println(head);
        for (long hour = Math.max(0, last - HOURS + 1); hour <= last; hour++) {
            final int line = (int) (hour % HOURS);
            final StringBuilder row = new StringBuilder().append(hour);
            for (int what = 0; what < SIZE; what++) {
                final long value = hours[line] == hour ? counted[line][what] : 0;
                row.append(' ').append(what >= AWAKE_UPDATE ? (value + 500) / 1000 : value);
            }
            out.println(row);
        }
    }
}
