package org.telegram.tghub.sync;

/**
 * What a person may ask of Sync: when it last had everything, and what went wrong last (spec docs/spec/sync-clients.md,
 * "Состояние и диагностика"). It only listens to what {@link Host} does anyway. Times in seconds. On the host's queue.
 */
public final class Progress {

    /** The kinds of errors, in words for the user; the numbers are kept on the device. */
    public static final int NONE = 0, NO_NETWORK = 1, NO_ANSWER = 2, REFUSED = 3, NOT_SECURE = 4, NO_ROOM = 5, FILE = 6, OTHER = 7;

    /** More exactly, for the copy: 100 to 599 is the status of an answer, {@link #ENGINE} and more what the core has said. */
    public static final int NAME = 1, TIMEOUT = 2, CLOSED_PORT = 3, NO_WAY = 4, BROKEN_OFF = 5, PROXY = 6, HANDSHAKE = 7, CERTIFICATE = 8,
        NOT_UNDERSTOOD = 9, FILE_READ = 10, FILE_WRITE = 11, FILE_NO_SPACE = 12, FILE_WRONG = 13, OTHER_SERVER = 14, INVITATION = 15, ENGINE = 1000;

    /** An interruption that is over sooner is no error. */
    static final int SHORT = 60;
    /** Seconds the core gives a plain call, and one with a file or records in it; one that waits for news is in between. */
    static final int PLAIN = 60, LARGE = 300;

    /** One error; never changed. */
    public static final class Failure {
        public final int kind, detail, time;

        public Failure(int kind, int detail, int time) {
            this.kind = kind;
            this.detail = detail;
            this.time = time;
        }
    }

    private volatile int syncedAt;
    private volatile Failure last;
    /** The connection that is interrupted now: since when, and the latest attempt. */
    private int since;
    private volatile Failure interrupted;
    /** Calls with a file or records fail, and since when: the others may be answered all the while. */
    private boolean largeFails;
    private int largeSince;

    /** Everything that is new has been read, and nothing has failed since. */
    private boolean current;
    /** An answer is being applied; it was to a call with a file or records, and says nothing of what is new. */
    private boolean answered, large;
    private long queued;

    /** From what was kept; null and 0: nothing. */
    public void restore(int syncedAt, Failure last) {
        this.syncedAt = syncedAt;
        this.last = last;
        since = 0;
        interrupted = null;
        current = answered = largeFails = false;
        queued = 0;
    }

    /** 0: never. */
    public int syncedAt() {
        return syncedAt;
    }

    /** The last error, or null. An interruption counts once it has lasted. */
    public Failure last(int now) {
        final Failure open = interrupted;
        return open != null && now - since >= SHORT ? open : last;
    }

    /** Whether the core gives this to the call that waits for news. */
    static boolean isNews(long timeout) {
        return timeout > PLAIN && timeout < LARGE;
    }

    /**
     * The server has answered as it should. {@code timeout}: what the call was given. {@code all}: it had nothing new, and
     * the core waits for news again, which it does only when it has read everything. For an answer may also say that the
     * server cannot answer now, or bring the first part of much. Before what the core says to it.
     */
    public void answered(long timeout, boolean all, int now) {
        if (interrupted != null) {
            if (now - since >= SHORT) {
                last = interrupted;
            }
            interrupted = null;
        }
        answered = true;
        large = timeout >= LARGE;
        largeFails &= !large;
        // After an interruption only the call that waits for news says whether there are any
        if (isNews(timeout)) {
            current = all;
        }
    }

    /** There was no answer, or a wrong one, to a call that was given {@code timeout}. */
    public void failed(long timeout, int kind, int detail, int now) {
        current = answered = false;
        if (interrupted == null) {
            since = now;
        }
        interrupted = new Failure(kind, detail, now);
        final boolean ofLarge = timeout >= LARGE;
        if (ofLarge && !largeFails) {
            largeFails = true;
            largeSince = now;
        }
        if (now - since >= SHORT || ofLarge && now - largeSince >= SHORT) {
            last = interrupted;
        }
    }

    /** An error that is one at once. */
    public void error(int kind, int detail, int now) {
        last = new Failure(kind, detail, now);
    }

    /** The server has answered, but that it does not do what it is asked. */
    public void refused(int kind, int detail, int now) {
        current = answered = false;
        error(kind, detail, now);
    }

    /** The core looks for everything that is new: until it says so, or listens again, there may be more. */
    public void asksAnew() {
        current = false;
    }

    /** The core has read everything. */
    public void synced() {
        current = true;
    }

    /** What came is applied, and so much waits to be sent. */
    public void saved(long queued, int now) {
        final boolean sent = this.queued > 0 && queued == 0;
        this.queued = queued;
        if (answered && current && queued == 0 && (!large || sent)) {
            syncedAt = now; // also if the clock was ahead before
        }
        answered = false;
    }
}
