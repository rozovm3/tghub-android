package org.telegram.tghub;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Iterator;

/**
 * "Работать в фоне" ({@link TGHubBackground}): the connection to Telegram stays while nobody looks at TGHub, so that
 * what is deleted or edited in chats without notifications arrives as well. tgnet keeps it
 * ({@code ConnectionsManager::keepsConnection}); here is what Android needs for that: the phone stays awake for moments.
 *
 * <p>For Telegram the user stays offline: the application remains "paused" ({@code getPauseTime}), no status is sent
 * and none is changed here. With the switch off nothing of this class acts.
 *
 * <p>Each account that is logged in has a connection of its own; those that are not on the screen are paused for
 * Telegram even while TGHub is open, and are kept in the same way.
 */
public final class TGHubBackgroundConnection {

    /** Each time with an end the system knows: a mistake here cannot keep the phone awake. */
    private static final long UPDATE = 3000, PHOTO = 30_000;
    private static final Lock update = new Lock("tghub:update", TGHubBackgroundStats.AWAKE_UPDATE);
    private static final Lock photo = new Lock("tghub:photo", TGHubBackgroundStats.AWAKE_PHOTO);

    private TGHubBackgroundConnection() {
    }

    /** Hook in {@code ConnectionsManager.init}; and whenever the switch moves. */
    public static void apply(int account) {
        ConnectionsManager.native_setKeepConnected(account, TGHubBackground.isOn());
        if (!TGHubBackground.isOn()) {
            for (Lock lock : new Lock[]{update, photo}) {
                lock.release();
            }
        }
    }

    /** Whether this account is not in use, as Telegram sees it. */
    private static boolean isPaused(int account) {
        return ConnectionsManager.getInstance(account).getPauseTime() != 0;
    }

    // --- something comes ---

    /** Hook in {@code ConnectionsManager.onUnparsedMessageReceived}: awake until it is saved. */
    public static void onUpdate(int account) {
        if (TGHubBackground.isOn() && isPaused(account)) {
            TGHubBackgroundStats.add(TGHubBackgroundStats.UPDATE, 1);
            update.hold(UPDATE);
        }
    }

    /**
     * Hook in {@code ConnectionsManager.onInternalPushReceived}. What the push speaks of comes through the connection
     * that is there, often before it: the official job would then wait a minute for it, with the phone awake.
     */
    public static boolean onPush(int account) {
        if (!TGHubBackground.isOn()) {
            return false;
        }
        update.hold(UPDATE);
        return true;
    }

    /** The photos that are being loaded, and since when. */
    private static final HashMap<String, Long> loading = new HashMap<>();

    /** Hook in {@code FileLoader}: a photo is loaded. */
    public static void onPhoto(int account, String name) {
        if (!TGHubBackground.isOn() || !isPaused(account)) {
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        synchronized (loading) {
            for (Iterator<Long> each = loading.values().iterator(); each.hasNext(); ) {
                if (now - each.next() > PHOTO) {
                    each.remove(); // cancelled without a word
                }
            }
            if (loading.put(account + "_" + name, now) == null) {
                TGHubBackgroundStats.add(TGHubBackgroundStats.PHOTO, 1);
                photo.hold(PHOTO);
            }
        }
    }

    /** Hook in {@code FileLoader}: a file is there, or cannot be loaded. */
    public static void onLoaded(int account, String name) {
        synchronized (loading) {
            if (loading.remove(account + "_" + name) != null && loading.isEmpty()) {
                photo.release();
            }
        }
    }

    static void print(PrintWriter out) {
        TGHubBackgroundStats.print(out);
        int accounts = 0, connected = 0;
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (UserConfig.getInstance(account).isClientActivated()) {
                accounts++;
                final int state = ConnectionsManager.getInstance(account).getConnectionState();
                if (state == ConnectionsManager.ConnectionStateConnected || state == ConnectionsManager.ConnectionStateUpdating) {
                    connected++;
                }
            }
        }
        out.println("connected: " + connected + " of " + accounts);
    }

    /** Keeps the phone awake while its screen is off. */
    private static final class Lock {

        private final String name;
        private final int counter;
        private PowerManager.WakeLock lock;
        private long until;

        Lock(String name, int counter) {
            this.name = name;
            this.counter = counter;
        }

        synchronized void hold(long time) {
            final long now = SystemClock.elapsedRealtime();
            if (ApplicationLoader.isScreenOn || until - now > time / 2) {
                return;
            }
            try {
                if (lock == null) {
                    final PowerManager power = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
                    lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, name);
                    lock.setReferenceCounted(false);
                }
                lock.acquire(time);
                TGHubBackgroundStats.add(counter, now + time - Math.max(until, now));
                until = now + time;
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        synchronized void release() {
            final long now = SystemClock.elapsedRealtime();
            if (until <= now) {
                return;
            }
            try {
                lock.release();
            } catch (Exception e) {
                FileLog.e(e);
            }
            TGHubBackgroundStats.add(counter, now - until);
            until = 0;
        }
    }
}
