package org.telegram.tghub;

import org.telegram.messenger.LocaleController;

import java.util.Calendar;
import java.util.Date;

/** Times as TGHub writes them where the day matters only when it is not today. Seconds since 1970. */
final class TGHubTimes {

    private TGHubTimes() {
    }

    static boolean sameDay(int first, int second) {
        final Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        a.setTimeInMillis(first * 1000L);
        b.setTimeInMillis(second * 1000L);
        return a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) && a.get(Calendar.YEAR) == b.get(Calendar.YEAR);
    }

    static String time(int date) {
        return LocaleController.getInstance().getFormatterDay(date * 1000L).format(new Date(date * 1000L));
    }

    /** Null for today. */
    static String day(int date) {
        final long now = System.currentTimeMillis();
        if (sameDay(date, (int) (now / 1000))) {
            return null;
        }
        final LocaleController locale = LocaleController.getInstance();
        return (Math.abs(now - date * 1000L) < 31536000000L ? locale.getFormatterDayMonth() : locale.getFormatterYear()).format(new Date(date * 1000L));
    }

    /** "26 дек., 23:18"; today only the time. */
    static String dayAndTime(int date) {
        final String day = day(date);
        return day == null ? time(date) : day + ", " + time(date);
    }
}
