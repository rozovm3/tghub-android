package org.telegram.tghub;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TreeMap;

/**
 * What "Работать в фоне" costs, hour by hour: numbers for {@code dumpsys activity service} (the system resets its own
 * battery statistics when the cable comes). Numbers only: no chats, no accounts. A small file of this device keeps them
 * when the system ends the process; it is never sent or backed up, and goes when the switch is turned off.
 */
final class TGHubBackgroundStats {

    static final int UPDATE = 0, LOST = 1, BACK = 2, ASKED = 3, ERROR = 4, ALARM = 5, PHOTO = 6, START = 7,
        /** Deleted messages saved although Telegram's database did not have them, and those whose content never came. */
        RESCUED = 8, UNKNOWN = 9,
        AWAKE_UPDATE = 10, AWAKE_LOST = 11, AWAKE_PHOTO = 12, AWAKE_ALARM = 13, SIZE = 14;

    private static final String[] NAMES = {"updates", "lost", "back", "asked", "errors", "alarms", "photos", "starts",
        "deleted:rescued", "deleted:unknown", "awake:update", "awake:lost", "awake:photo", "awake:alarm"};
    private static final int HOURS = 48, STARTS = 30;
    private static final long HOUR = 60 * 60_000L;
    /** What the system's end of the process may cost of the numbers. */
    private static final long EVERY = 60_000;
    /** The numbers above in this order; another version begins anew. */
    private static final String VERSION = "1 " + SIZE;

    /** Hours since 1970, not since the start: they go on after a restart of the process or the phone. */
    private static final TreeMap<Long, long[]> counted = new TreeMap<>();
    /** When the service was started, the last ones. */
    private static final ArrayList<Long> starts = new ArrayList<>();
    private static boolean read, waiting;

    private TGHubBackgroundStats() {
    }

    static void add(int what, long value) {
        add(what, value, System.currentTimeMillis());
    }

    static synchronized void add(int what, long value, long time) {
        read();
        final long hour = time / HOUR;
        long[] line = counted.get(hour);
        if (line == null) {
            counted.put(hour, line = new long[SIZE]);
            while (counted.size() > HOURS) {
                counted.remove(counted.firstKey());
            }
        }
        line[what] += value;
        if (!waiting) {
            waiting = true;
            Utilities.globalQueue.postRunnable(TGHubBackgroundStats::save, EVERY);
        }
    }

    static synchronized void onStart(long time) {
        read();
        starts.add(time);
        while (starts.size() > STARTS) {
            starts.remove(0);
        }
        add(START, 1, time);
        saveSoon();
    }

    /** With the alarm: the queue's timer stands still while the phone sleeps. */
    static void saveSoon() {
        Utilities.globalQueue.postRunnable(TGHubBackgroundStats::save);
    }

    /** The switch was turned off. */
    static synchronized void clear() {
        read = true;
        counted.clear();
        starts.clear();
        try {
            final File file = file();
            if (file.exists() && !file.delete()) {
                FileLog.e(new IOException("not deleted"));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // --- the file ---

    private static File file() {
        return new File(ApplicationLoader.applicationContext.getNoBackupFilesDir(), "tghub_background.txt");
    }

    /** Not forced to the disk: the end of the process does not lose it, only that of the phone. */
    private static synchronized void save() {
        waiting = false;
        if (!TGHubBackground.isOn()) {
            return;
        }
        read();
        final StringBuilder text = new StringBuilder(VERSION).append('\n').append('s');
        for (long start : starts) {
            text.append(' ').append(start);
        }
        for (Long hour : counted.keySet()) {
            text.append('\n').append(hour);
            for (long value : counted.get(hour)) {
                text.append(' ').append(value);
            }
        }
        try {
            final File file = file(), part = new File(file.getPath() + ".part");
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(text.append('\n').toString().getBytes(StandardCharsets.US_ASCII));
            }
            if (!part.renameTo(file) && !(file.delete() && part.renameTo(file))) {
                throw new IOException("not renamed");
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void read() {
        if (read) {
            return;
        }
        read = true;
        try {
            final File file = file();
            if (!file.exists()) {
                return;
            }
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.US_ASCII))) {
                if (!VERSION.equals(in.readLine())) {
                    return;
                }
                for (String row; (row = in.readLine()) != null; ) {
                    final String[] numbers = row.split(" ");
                    if (numbers[0].equals("s")) {
                        for (int i = 1; i < numbers.length; i++) {
                            starts.add(Long.parseLong(numbers[i]));
                        }
                    } else if (numbers.length == SIZE + 1) {
                        final long[] line = new long[SIZE];
                        for (int what = 0; what < SIZE; what++) {
                            line[what] = Long.parseLong(numbers[what + 1]);
                        }
                        counted.put(Long.parseLong(numbers[0]), line);
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e); // what could be read stays
        }
    }

    // --- dumpsys ---

    /** The seconds the phone was kept awake may overlap: they are what was asked for. Hours without anything are left out. */
    static synchronized void print(PrintWriter out) {
        read();
        final StringBuilder head = new StringBuilder("hour");
        for (String name : NAMES) {
            head.append(' ').append(name);
        }
        out.println(head.append(" (awake in seconds)"));
        final SimpleDateFormat hours = new SimpleDateFormat("MM-dd/HH", Locale.US);
        for (Long hour : counted.keySet()) {
            final StringBuilder row = new StringBuilder(hours.format(new Date(hour * HOUR)));
            final long[] line = counted.get(hour);
            for (int what = 0; what < SIZE; what++) {
                row.append(' ').append(what >= AWAKE_UPDATE ? (line[what] + 500) / 1000 : line[what]);
            }
            out.println(row);
        }
        final SimpleDateFormat times = new SimpleDateFormat("MM-dd/HH:mm:ss", Locale.US);
        final StringBuilder row = new StringBuilder("started:");
        for (long start : starts) {
            row.append(' ').append(times.format(new Date(start)));
        }
        out.println(row);
    }

    /** What the system says of the last ends of the process: when, why, by which signal, and how much memory it had. */
    static void printEnds(Context context, PrintWriter out) {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        try {
            final SimpleDateFormat times = new SimpleDateFormat("MM-dd/HH:mm:ss", Locale.US);
            for (ApplicationExitInfo end : ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getHistoricalProcessExitReasons(null, 0, 16)) {
                out.println("ended: " + times.format(new Date(end.getTimestamp())) + " reason " + end.getReason() + " status " + end.getStatus()
                    + " importance " + end.getImportance() + " pss " + end.getPss() / 1024 + " rss " + end.getRss() / 1024 + " MB, " + end.getDescription());
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
