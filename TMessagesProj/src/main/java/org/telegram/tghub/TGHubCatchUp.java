package org.telegram.tghub;

/**
 * When an account may ask what it has missed while its connection was lost ({@code updates.getDifference}): at once,
 * but never twice within a minute, however often the connection comes and goes; after an error later and later, and not
 * before the time the server names. Only times, so that it can be tested. One for each account.
 */
final class TGHubCatchUp {

    static final long LEAST = 60_000, MOST = 30 * 60_000;

    /** The connection was lost and is back, and nothing has been asked since. */
    private boolean wanted;
    private boolean asked;
    private long notBefore;
    private int failures;

    synchronized void want() {
        wanted = true;
    }

    synchronized void forget() {
        wanted = false;
    }

    synchronized boolean isWanted() {
        return wanted;
    }

    /** How long until it may be asked, 0: now. */
    synchronized long pause(long now) {
        return asked ? Math.max(0, notBefore - now) : 0;
    }

    /** It is being asked, by whomever: what was wanted until now is answered with it. */
    synchronized void onAsked(long now) {
        wanted = false;
        later(now + LEAST);
    }

    /** It could not be asked now: an older question is still on its way, or the account is not ready. */
    synchronized void onHeld(long now) {
        later(now + LEAST);
    }

    synchronized void onAnswer(long now) {
        failures = 0;
        later(now + LEAST);
    }

    synchronized void onError(long now, String text) {
        final long pause = Math.min(MOST, LEAST << Math.min(failures++, 5));
        later(now + Math.max(pause, named(text)));
        wanted = true;
    }

    private void later(long time) {
        notBefore = asked ? Math.max(notBefore, time) : time;
        asked = true;
    }

    /** What the server asks for: FLOOD_WAIT_17, in milliseconds. */
    static long named(String text) {
        final int at = text == null ? -1 : text.indexOf("_WAIT_");
        if (at < 0) {
            return 0;
        }
        long seconds = 0;
        for (int i = at + 6; i < text.length() && Character.isDigit(text.charAt(i)) && seconds < 10_000_000; i++) {
            seconds = seconds * 10 + text.charAt(i) - '0';
        }
        return seconds * 1000;
    }
}
