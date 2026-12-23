package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;

import java.text.DecimalFormatSymbols;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;

/**
 * "Время и числа": seconds in the time of past events, exact numbers, the relative last seen time. Called from the
 * official formatting functions; with a setting off each of them does what it did.
 */
public final class TGHubFormat {

    /** A message just sent may be a moment ahead of the clock. */
    private static final int CLOCK_TOLERANCE_SECONDS = 60;

    /**
     * The plural strings that count people, messages, views, reactions and votes. Money, stars, durations, limits
     * and sizes go through the same official functions and stay as they are.
     */
    private static final HashSet<String> COUNT_KEYS = new HashSet<>(Arrays.asList(
        "Members", "Subscribers", "OnlineCount", "BotUsers", "BotUsersShort", "Participants", "Users", "UsersCount",
        "Views", "ViewersWatching", "LiveStoryWatching", "LiveStoryTopPanelWatching", "PeopleJoined",
        "Comments", "CommentsCount", "Replies", "ViewReplies", "ReactionsCount",
        "Vote", "Answer", "PollVotesCount", "ShowVotes", "PollViewVotesAsAdmin",
        "NewMessages", "messages", "ForwardedMessageCount", "BlockedUsersCount", "JoinUsersRequests",
        "AccDescrNumberOfViews", "AccDescrNumberOfReplies", "AccDescrNumberOfPeopleReactions", "AccDescrUnreadCount"
    ));

    private static volatile Locale separatorLocale;
    private static volatile char separator;

    private TGHubFormat() {
    }

    // --- time ---

    /** Whether the time of this moment is shown with seconds: only of the past, never of what is scheduled. */
    public static boolean withSeconds(long dateMillis) {
        if (!TGHubInterface.is(TGHubInterface.Option.SECONDS)) {
            return false;
        }
        final long now = Math.max(System.currentTimeMillis() / 1000, ConnectionsManager.getInstance(UserConfig.selectedAccount).getCurrentTime());
        return dateMillis / 1000 <= now + CLOCK_TOLERANCE_SECONDS;
    }

    // --- numbers ---

    public static boolean exactNumbers() {
        return TGHubInterface.is(TGHubInterface.Option.EXACT_NUMBERS);
    }

    private static char separator() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        if (locale == null) {
            locale = Locale.getDefault();
        }
        if (!locale.equals(separatorLocale)) {
            separator = DecimalFormatSymbols.getInstance(locale).getGroupingSeparator();
            separatorLocale = locale;
        }
        return separator;
    }

    /** The whole number with the app language's separator: 1 234 or 1,234. */
    public static String grouped(long number) {
        return LocaleController.formatNumber(number, separator());
    }

    /** A counter that is not a plural string: exact, or as the official app wrote it. */
    public static String count(long number, String official) {
        return exactNumbers() ? grouped(number) : official;
    }

    /** Hook in {@code LocaleController.formatPluralString}: whether this string's number is a count to be separated. */
    public static boolean separates(String key, int number) {
        return (number >= 1000 || number <= -1000) && COUNT_KEYS.contains(key) && exactNumbers();
    }

    /** Hook in {@code LocaleController.formatPluralStringComma}. */
    public static char separator(String key, char official) {
        return COUNT_KEYS.contains(key) && exactNumbers() ? separator() : official;
    }

    /** The separator for a string {@link #separates} named. */
    public static char countSeparator() {
        return separator();
    }

    // --- last seen ---

    private static boolean refreshScheduled;

    /** Hook in {@code LocaleController.formatDateOnline}: "5 minutes ago" within 12 hours, or null for the exact time. */
    public static String relativeLastSeen(long dateSeconds) {
        if (!TGHubInterface.is(TGHubInterface.Option.RELATIVE_LAST_SEEN)) {
            return null;
        }
        final long passed = ConnectionsManager.getInstance(UserConfig.selectedAccount).getCurrentTime() - dateSeconds;
        final int minutes = (int) (passed / 60);
        final String text;
        if (passed < 60) {
            text = TGHubStrings.lastSeenJustNow();
        } else if (minutes < 60) {
            text = TGHubStrings.lastSeenMinutesAgo(minutes);
        } else if (minutes < 12 * 60) {
            text = TGHubStrings.lastSeenHoursAgo(minutes / 60);
        } else {
            return null;
        }
        scheduleRefresh();
        return text;
    }

    /** "5 minutes ago" grows old by itself: while it is on the screen, the statuses are written again once a minute. */
    private static void scheduleRefresh() {
        AndroidUtilities.runOnUIThread(() -> {
            if (refreshScheduled) {
                return;
            }
            refreshScheduled = true;
            AndroidUtilities.runOnUIThread(TGHubFormat::refresh, 60_000);
        });
    }

    private static void refresh() {
        if (ApplicationLoader.mainInterfacePaused) { // the texts are still there when the app is opened again
            AndroidUtilities.runOnUIThread(TGHubFormat::refresh, 60_000);
            return;
        }
        refreshScheduled = false;
        NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_STATUS);
    }
}
