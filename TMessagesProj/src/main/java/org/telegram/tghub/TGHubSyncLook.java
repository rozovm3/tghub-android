package org.telegram.tghub;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;

/** An open screen follows Sync, but not more than once a second. Interface thread. */
final class TGHubSyncLook {

    private static final long PAUSE = 1000;

    private final Runnable draw;
    private final Runnable now = this::now;
    private boolean waiting;
    private long last;

    TGHubSyncLook(Runnable draw) {
        this.draw = draw;
    }

    void changed() {
        if (!waiting) {
            waiting = true;
            AndroidUtilities.runOnUIThread(now, Math.max(0, last + PAUSE - SystemClock.elapsedRealtime()));
        }
    }

    private void now() {
        waiting = false;
        last = SystemClock.elapsedRealtime();
        draw.run();
    }

    void stop() {
        waiting = false;
        AndroidUtilities.cancelRunOnUIThread(now);
    }
}
