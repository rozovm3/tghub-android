package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;

import java.util.Calendar;
import java.util.Date;

/**
 * Times as TGHub writes them where the day matters only when it is not today. Seconds since 1970. And what the
 * switches of "Онлайн и прочтение" do in all accounts at once; the records stay in each account's own database.
 */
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

    /** Never with seconds, whatever the setting says. */
    static String shortTime(int date) {
        return LocaleController.getInstance().getFormatterDay().format(new Date(date * 1000L));
    }

    static boolean isYesterday(int date) {
        final Calendar day = Calendar.getInstance();
        day.add(Calendar.DAY_OF_YEAR, -1);
        return sameDay(date, (int) (day.getTimeInMillis() / 1000));
    }

    /** "26 дек., 23:18"; today only the time. */
    static String dayAndTime(int date) {
        final String day = day(date);
        return day == null ? time(date) : day + ", " + time(date);
    }

    // --- all accounts ---

    /** Whether an account has a record. */
    static boolean any() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (UserConfig.getInstance(account).isClientActivated() && (TGHubReadDates.any(account) || TGHubLastSeen.any(account))) {
                return true;
            }
        }
        return false;
    }

    /** "Очистить": the records of all accounts, each on its own queue. {@code cleared}: on the UI thread, after each. */
    static void clear(Runnable cleared) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            final int account = a;
            if (UserConfig.getInstance(account).isClientActivated()) {
                MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                    TGHubHistoryStore.getInstance(account).clearTimes(0);
                    AndroidUtilities.runOnUIThread(cleared);
                });
            }
        }
    }

    /** What shows them is drawn again. */
    static void refresh() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (UserConfig.getInstance(account).isClientActivated()) {
                TGHubReadDates.refresh(account);
            }
        }
    }
}
