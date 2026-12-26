package org.telegram.tghub;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Iterator;

/**
 * "Работать в фоне" ({@link TGHubBackground}): the connection to Telegram stays while nobody looks at TGHub, so that
 * what is deleted or edited in chats without notifications arrives as well. tgnet keeps it
 * ({@code ConnectionsManager::keepsConnection}); here is what Android needs for that: the phone stays awake for moments,
 * and after a lost connection it is asked at once what was missed.
 *
 * <p>For Telegram the user stays offline: the application remains "paused" ({@code getPauseTime}), no status is sent
 * and none is changed here. With the switch off nothing of this class acts.
 *
 * <p>Each account that is logged in has a connection of its own; those that are not on the screen are paused for
 * Telegram even while TGHub is open, and are kept in the same way.
 */
public final class TGHubBackgroundConnection {

    /**
     * Each time with an end the system knows: a mistake here cannot keep the phone awake. Mostly they end sooner, with
     * the answer. All stay well below 10 seconds: some phones take a lock away then, as from an app that misbehaves.
     */
    private static final long UPDATE = 3000, LOST = 6000, PHOTO = 8000, ALARM = 4000;
    /** In one piece, however much comes: then the next update wakes the phone again. */
    private static final long MOST = 9000;
    /** After this a photo that has not come is forgotten. */
    private static final long PHOTO_GONE = 30_000;
    /** A connection that comes and goes all the time does not keep the phone awake for it. */
    private static final long LOST_AGAIN = 60_000;

    private static final Lock update = new Lock("tghub:update", TGHubBackgroundStats.AWAKE_UPDATE);
    private static final Lock lost = new Lock("tghub:lost", TGHubBackgroundStats.AWAKE_LOST);
    private static final Lock photo = new Lock("tghub:photo", TGHubBackgroundStats.AWAKE_PHOTO);
    private static final Lock alarm = new Lock("tghub:alarm", TGHubBackgroundStats.AWAKE_ALARM);

    private static final TGHubBackgroundConnection[] instances = new TGHubBackgroundConnection[UserConfig.MAX_ACCOUNT_COUNT];

    static {
        for (int account = 0; account < instances.length; account++) {
            instances[account] = new TGHubBackgroundConnection(account);
        }
    }

    private final int account;
    private final TGHubCatchUp catchUp = new TGHubCatchUp();
    private final Runnable ask = this::ask;
    private boolean away;
    private long lostAt;
    /** From a lost connection until the answer to what was missed. */
    private volatile boolean recovering;

    private TGHubBackgroundConnection(int account) {
        this.account = account;
    }

    /** Hook in {@code ConnectionsManager.init}; and whenever the switch moves. */
    public static void apply(int account) {
        ConnectionsManager.native_setKeepConnected(account, TGHubBackground.isOn());
        if (!TGHubBackground.isOn()) {
            instances[account].catchUp.forget();
            instances[account].recovering = false;
            for (Lock lock : new Lock[]{update, lost, photo, alarm}) {
                lock.release();
            }
        }
    }

    /** Whether this account is not in use, as Telegram sees it. */
    private static boolean isPaused(int account) {
        return ConnectionsManager.getInstance(account).getPauseTime() != 0;
    }

    // --- the connection is lost and comes back ---

    /** Hook in {@code ConnectionsManager.onConnectionStateChanged}: the network's thread, before anything can fall asleep. */
    public static void onState(int account, int state) {
        if (TGHubBackground.isOn() && UserConfig.getInstance(account).isClientActivated()) {
            instances[account].onState(state);
        }
    }

    private synchronized void onState(int state) {
        if (state == ConnectionsManager.ConnectionStateConnected) {
            if (away) {
                away = false;
                if (isPaused(account)) {
                    TGHubBackgroundStats.add(TGHubBackgroundStats.BACK, 1);
                    catchUp.want();
                    schedule(0);
                    stayAwake();
                }
            }
            return;
        }
        if (!away) {
            away = true;
            if (isPaused(account)) {
                TGHubBackgroundStats.add(TGHubBackgroundStats.LOST, 1);
            }
        }
        if (state != ConnectionsManager.ConnectionStateWaitingForNetwork && isPaused(account)) {
            stayAwake();
        }
    }

    /** For the way back, and for what was missed. */
    private void stayAwake() {
        final long now = SystemClock.elapsedRealtime();
        if (lostAt == 0 || now - lostAt >= LOST_AGAIN) {
            lostAt = now;
            recovering = true;
            lost.hold(LOST);
        }
    }

    /** The answer is there, or there is none for now: awake only until it is saved, unless another account waits. */
    private void onRecovered() {
        if (!recovering) {
            return;
        }
        recovering = false;
        for (TGHubBackgroundConnection each : instances) {
            if (each.recovering) {
                return;
            }
        }
        update.hold(UPDATE);
        lost.release();
    }

    private void schedule(long wait) {
        Utilities.stageQueue.cancelRunnable(ask);
        Utilities.stageQueue.postRunnable(ask, Math.max(wait, catchUp.pause(SystemClock.elapsedRealtime())));
    }

    /** Telegram's own question for what was missed; on its queue. */
    private void ask() {
        if (!catchUp.isWanted() || !TGHubBackground.isOn() || !UserConfig.getInstance(account).isClientActivated()) {
            catchUp.forget();
            return;
        }
        if (catchUp.pause(SystemClock.elapsedRealtime()) == 0) {
            MessagesController.getInstance(account).getDifference(); // says so in onAsked
            if (!catchUp.isWanted()) {
                return;
            }
            catchUp.onHeld(SystemClock.elapsedRealtime());
        }
        schedule(0);
    }

    /** Hook in {@code MessagesController.getDifference}: it is sent, by whomever. */
    public static void onAsked(int account) {
        if (TGHubBackground.isOn()) {
            instances[account].catchUp.onAsked(SystemClock.elapsedRealtime());
            if (isPaused(account)) {
                TGHubBackgroundStats.add(TGHubBackgroundStats.ASKED, 1);
            }
        }
    }

    /** Hook in {@code MessagesController.getDifference}: the answer. tgnet itself waits when the server says FLOOD_WAIT. */
    public static void onAnswer(int account, TLRPC.TL_error error) {
        if (!TGHubBackground.isOn()) {
            return;
        }
        final TGHubBackgroundConnection connection = instances[account];
        connection.onRecovered();
        if (error == null) {
            connection.catchUp.onAnswer(SystemClock.elapsedRealtime());
        } else {
            connection.catchUp.onError(SystemClock.elapsedRealtime(), error.text);
            if (isPaused(account)) {
                TGHubBackgroundStats.add(TGHubBackgroundStats.ERROR, 1);
                connection.schedule(0);
            } else {
                connection.catchUp.forget(); // on the screen Telegram does it its own way
            }
        }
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
                if (now - each.next() > PHOTO_GONE) {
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

    // --- the alarm ---

    /** About every 10 minutes ({@link TGHubBackgroundService}): a timer stands still while the phone sleeps. */
    static void onAlarm() {
        if (!TGHubBackground.isOn()) {
            return;
        }
        TGHubBackgroundStats.add(TGHubBackgroundStats.ALARM, 1);
        TGHubBackgroundStats.saveSoon();
        alarm.hold(ALARM);
        for (int account = 0; account < instances.length; account++) {
            if (UserConfig.getInstance(account).isClientActivated() && isPaused(account)) {
                apply(account); // a ping now, or another try to connect
                ConnectionsManager.getInstance(account).resumeNetworkMaybe(); // tgnet's timers run for a moment, as after a push
                if (instances[account].catchUp.isWanted()) {
                    instances[account].schedule(0);
                }
            }
        }
        TGHubSync.onAlarm();
    }

    static void print(PrintWriter out) {
        TGHubBackgroundStats.print(out);
        int accounts = 0, connected = 0;
        for (int account = 0; account < instances.length; account++) {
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
        private long since, until;

        Lock(String name, int counter) {
            this.name = name;
            this.counter = counter;
        }

        synchronized void hold(long time) {
            final long now = SystemClock.elapsedRealtime();
            if (ApplicationLoader.isScreenOn || until - now > time / 2) {
                return;
            }
            if (until <= now) {
                since = now;
            } else if (now + time - since > MOST) {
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
