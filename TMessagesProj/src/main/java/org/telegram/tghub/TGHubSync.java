package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tghub.sync.Cbor;
import org.telegram.tghub.sync.Command;
import org.telegram.tghub.sync.GhostRules;
import org.telegram.tghub.sync.Host;
import org.telegram.tghub.sync.Http;
import org.telegram.tghub.sync.Link;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Progress;
import org.telegram.tghub.sync.Records;
import org.telegram.tghub.sync.Session;
import org.telegram.tghub.sync.Translator;
import org.telegram.ui.Components.ForegroundDetector;
import org.telegram.utils.proxy.ProxySettings;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * TGHub Sync of one account (spec docs/spec/sync-clients.md): the user's saved messages, media, settings and "seen"
 * marks on all of their devices, through a server they were invited to. Without a link it does nothing at all: no
 * requests, no keys, no rows.
 *
 * <p>It runs while the application is open and for a moment after. Whatever goes wrong here ends here: saving messages
 * does not depend on it. Nothing of it is sent to Telegram, but for its list of sessions when the user connects a
 * device or looks at the devices.
 */
public final class TGHubSync implements TGHubSyncClient.Env {

    /** What the screen says. */
    public static final int OFF = 0, CONNECTING = 1, SYNCING = 2, SYNCED = 3, UNREACHABLE = 4, STOPPED = 5, PROXY = 6, LEAVING = 7;

    private static final String PREFERENCES = "tghub_sync";
    private static final String KEY_UPLOAD = "upload", KEY_WIFI = "wifi", KEY_LOAD = "load", KEY_ENDED = "ended";
    /** Which way the space is being entered, until it is. */
    private static final String PENDING = TGHubSyncStore.PENDING;
    private static final byte[] CREATE = {1}, JOIN = {2};
    /** Connected to a space that was there before, whose history is not all here yet. */
    static final String CATCHING = "catching";
    /** What another device has turned off of Ghost Mode and the user has not seen yet. */
    private static final String GHOST_OFF = "ghost_off";
    /** The value all devices have of each of the five items of Ghost Mode: 0, 1, or -1 if none was ever set. */
    private static final String GHOST_COMMON = "ghost_common";
    /** News the engine tells once: kept until the user has seen them. */
    private static final String NOTICE = "notice_";
    /** For how long the server keeps copies (0) and media (1), if somebody has set that; and whether to look at it. */
    private static final String TERM = "term_", CHECK_TERMS = "check_terms";
    /** More is kept than before, and what had come until then is still to be asked for again. */
    private static final String WIDENED = TGHubSyncStore.WIDENED;
    /** Exceptions of chats of which it was not known whether they are channels: chat (8 bytes) and kind (1), one after another. */
    private static final String EXCEPTIONS = "exceptions";

    /** When it last had everything, and what went wrong last: four numbers. */
    private static final String PROGRESS = "progress";
    /** They are written no more often. */
    private static final long KEEP_AFTER = 60_000;

    private static final long GHOST_AGAIN = 2000;
    private static final long FINISH = 30_000, MARKS_AFTER = 500, MARKS_AT_LATEST = 2000, DAY = 24 * 60 * 60_000L, WIDEN_AFTER = 3000,
        LAST_SENT = 5000, HELD_AFTER = 1000, TRY_AGAIN = 60_000;

    private static final TGHubSync[] instances = new TGHubSync[UserConfig.MAX_ACCOUNT_COUNT];
    /** Starts and ends engines; never the interface, never a storage queue. */
    private static DispatchQueue queue;
    private static boolean listening;
    /** A setting that has come from another device is being applied on this thread: it does not go back. */
    private static final ThreadLocal<Boolean> applying = new ThreadLocal<>();

    private final int account;
    private long user;
    private TGHubSyncSecrets secrets;
    private volatile TGHubSyncClient client;
    /** Whether the account has a space; read from the database once it is open. */
    private volatile boolean connected;

    // What the screens show
    private volatile boolean synced, unreachable, pending, joining, leaving;
    /** How much is hidden because the other devices know nothing of it any more. */
    private volatile int gone;
    private volatile List<byte[]> goneBy = Collections.emptyList();
    /** How much would go for good if the user disconnected this device now, because other devices have erased it. */
    private volatile int erased;
    /** Nothing is deleted by its age until the user has confirmed the terms. */
    private volatile boolean agePaused;
    /** What the user is to look at after a stolen device was disconnected: the terms of the server in days, 0 for ever; or null. */
    private volatile long[] terms;
    /** Of the device a stop is about, or null. */
    private volatile byte[] stopAbout;
    private volatile int stops;
    private volatile long queued;
    private volatile int stop = -1;
    private volatile String code;
    private volatile long codeUntil;
    private volatile Session asks;
    private volatile int pairingFailure = -1;
    private volatile boolean approved, paired;
    private volatile List<Output.Device> devices = Collections.emptyList();
    private volatile Output.Usage usage;
    private volatile String host = "";
    /** What another device has turned off of Ghost Mode, until the user can see it. */
    private final GhostRules ghostRules = new GhostRules();
    private final TreeMap<String, Output.Event> warnings = new TreeMap<>();

    private final Progress progress = new Progress();

    // On the engine's queue
    private String keptProgress = "";
    private long keptAt = -KEEP_AFTER;
    private boolean ghostChanged;
    private volatile boolean catching;
    private volatile TGHubSyncChats chats;
    private boolean daily;
    /** A device has gone: if it was disconnected here, files on the server that nothing speaks of any more go as well. */
    private boolean cleanup;
    private final ArrayList<String> alerts = new ArrayList<>();

    public static TGHubSync getInstance(int account) {
        TGHubSync instance = instances[account];
        if (instance == null) {
            synchronized (TGHubSync.class) {
                instance = instances[account];
                if (instance == null) {
                    instances[account] = instance = new TGHubSync(account);
                }
            }
        }
        return instance;
    }

    private TGHubSync(int account) {
        this.account = account;
    }

    private static synchronized DispatchQueue queue() {
        if (queue == null) {
            queue = new DispatchQueue("tghubSync");
        }
        return queue;
    }

    private static boolean foreground() {
        final ForegroundDetector detector = ForegroundDetector.getInstance();
        return detector != null && detector.isForeground();
    }

    /** Whether the engine is open: the application is in use, or works in the background. */
    private static boolean awake() {
        return foreground() || TGHubBackground.isOn();
    }

    /** "Работать в фоне" was turned on or off. */
    static void onBackground() {
        each(TGHubBackground.isOn() ? TGHubSync::resume : TGHubSync::rest);
    }

    private TGHubSyncStore store() {
        return TGHubHistoryStore.getInstance(account).sync;
    }

    // --- the account and the application ---

    /** The account's database is open (storage queue). */
    static void onStorageOpened(int account) {
        try {
            final TGHubSync sync = getInstance(account);
            final long user = UserConfig.getInstance(account).getClientUserId();
            if (user != 0) {
                sync.countGone();
            }
            if (user == 0 || !sync.store().connected()) {
                return;
            }
            sync.prepare(user);
            // After the listener of prepare() is there: whenever the application comes to the front, one of the two sees it
            AndroidUtilities.runOnUIThread(() -> queue().postRunnable(sync::resume));
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void prepare(long user) {
        this.user = user;
        chats = new TGHubSyncChats(account);
        secrets = new TGHubSyncSecrets(user);
        store().connectedAt(now());
        final byte[] at = store().state("host");
        host = at == null ? "" : new String(at, StandardCharsets.UTF_8);
        pending = store().state(PENDING) != null;
        joining = pending && store().state(PENDING)[0] == JOIN[0];
        final byte[] stopped = store().state("stop");
        stop = stopped == null ? -1 : stopped[0];
        stopAbout = stopped == null || stopped.length != 17 ? null : java.util.Arrays.copyOfRange(stopped, 1, 17);
        leaving = store().state("leaving") != null;
        restoreProgress(store().state(PROGRESS));
        countGone();
        terms = keptTerms();
        try {
            final byte[] known = store().state("devices");
            devices = known == null ? Collections.emptyList() : Output.Event.decode(known).devices;
        } catch (Cbor.Malformed e) {
            devices = Collections.emptyList(); // the engine tells them when it starts
        }
        synchronized (warnings) {
            for (byte[] notice : store().states(NOTICE)) {
                try {
                    final Output.Event event = Output.Event.decode(notice);
                    warnings.put(name(event), event);
                } catch (Cbor.Malformed ignored) {
                    // of another version
                }
            }
        }
        catching = store().state(CATCHING) != null;
        final byte[] off = store().state(GHOST_OFF);
        ghostRules.restore(off == null ? 0 : off[0]);
        connected = true;
        watch();
    }

    private void restoreProgress(byte[] kept) {
        int syncedAt = 0;
        Progress.Failure last = null;
        keptProgress = kept == null ? "" : new String(kept, StandardCharsets.US_ASCII);
        if (keptProgress.matches("[0-9]{1,10}( [0-9]{1,6}){2} [0-9]{1,10}")) {
            final String[] numbers = keptProgress.split(" ");
            syncedAt = (int) Long.parseLong(numbers[0]);
            final int kind = Integer.parseInt(numbers[1]);
            last = kind == Progress.NONE ? null : new Progress.Failure(kind, Integer.parseInt(numbers[2]), (int) Long.parseLong(numbers[3]));
        }
        progress.restore(syncedAt, last);
    }

    /** So that it is known after a restart. On the engine's queue, after a transaction. */
    private void keepProgress() {
        final long at = android.os.SystemClock.elapsedRealtime();
        if (client == null || at - keptAt < KEEP_AFTER) {
            return;
        }
        final Progress.Failure last = progress.last(seconds());
        final String now = progress.syncedAt() + (last == null ? " 0 0 0" : " " + last.kind + " " + last.detail + " " + last.time);
        if (!now.equals(keptProgress) && !now.equals("0 0 0 0")) {
            keptAt = at;
            try {
                store().setState(PROGRESS, now.getBytes(StandardCharsets.US_ASCII));
                keptProgress = now;
            } catch (RuntimeException e) {
                FileLog.e(e); // Sync goes on without
            }
        }
    }

    private int seconds() {
        return (int) (millis() / 1000);
    }

    private void countGone() {
        erased = store().erasedCount();
        agePaused = store().agePaused();
        gone = store().goneCount();
        goneBy = gone == 0 ? Collections.emptyList() : store().goneBy();
    }

    private static void watch() {
        AndroidUtilities.runOnUIThread(() -> {
            if (listening || ForegroundDetector.getInstance() == null) {
                return;
            }
            listening = true;
            ForegroundDetector.getInstance().addListener(new ForegroundDetector.Listener() {
                @Override
                public void onBecameForeground() {
                    each(TGHubSync::resume);
                }

                @Override
                public void onBecameBackground() {
                    if (TGHubBackground.isOn()) {
                        stayAwake();
                    }
                    each(TGHubSync::rest);
                }
            });
            for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                final int current = account;
                final boolean[] away = {false}, wifi = {ApplicationLoader.isConnectedToWiFi()};
                NotificationCenter.getInstance(account).addObserver((id, which, args) -> {
                    final int state = ConnectionsManager.getInstance(current).getConnectionState();
                    if (state == ConnectionsManager.ConnectionStateConnecting || state == ConnectionsManager.ConnectionStateWaitingForNetwork || state == ConnectionsManager.ConnectionStateConnectingToProxy) {
                        away[0] = true;
                    } else if (state == ConnectionsManager.ConnectionStateConnected && away[0]) {
                        away[0] = false; // the network is back, perhaps another one
                        final boolean otherNetwork = wifi[0] != ApplicationLoader.isConnectedToWiFi();
                        wifi[0] ^= otherNetwork;
                        // In the background Telegram's connection comes and goes with every message: only if there is a reason
                        if (instances[current] != null && instances[current].connected && (foreground() || otherNetwork || instances[current].unreachable)) {
                            queue().postRunnable(instances[current]::resume);
                        }
                    }
                }, NotificationCenter.didUpdateConnectionState);
            }
        });
    }

    private interface Do {
        void with(TGHubSync sync);
    }

    private static void each(Do what) {
        for (TGHubSync sync : instances) {
            if (sync != null && sync.connected) {
                queue().postRunnable(() -> what.with(sync));
            }
        }
    }

    /** The application is in use, or goes on in the background. */
    private synchronized void resume() {
        if (!connected || isRemoved() || !awake()) {
            return;
        }
        if (client == null) {
            if (joining) {
                end(true, -1); // the code it was entered with is of no use any more
                return;
            }
            start();
            if (store().state(WIDENED) != null) {
                widened();
            }
        }
        final TGHubSyncClient current = client;
        current.host().post(() -> takeSeen(current)); // what an end of the application has left
        client.host().listen(true);
        if (unreachable) {
            queue().cancelRunnable(tryReach);
            queue().postRunnable(tryReach, TRY_AGAIN);
        }
        client.host().pass();
        client.reconsider();
        change(this::passLater);
        tellGhostOff();
        AndroidUtilities.runOnUIThread(this::tellHeld, HELD_AFTER);
        passMarks(TGHubSeen.all(account)); // those that grew while there was no engine
    }

    private void start() {
        TGHubChatExceptions.preload(account); // not from inside a transaction
        client = new TGHubSyncClient(store(), this, "tghub-sync-" + account);
        synced = false;
        unreachable = false;
        changedLook();
    }

    /** The keys of the marks that have grown on this device and wait for {@link #marks}. */
    private final java.util.Set<String> moved = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Runnable marks = this::passMoved;
    /** When the first of {@link #moved} has grown, 0: none waits. */
    private final java.util.concurrent.atomic.AtomicLong movedSince = new java.util.concurrent.atomic.AtomicLong();

    /** How long the marks wait after one more move: until they stop, but not long while they go on. */
    private long marksWait(long now) {
        movedSince.compareAndSet(0, now);
        final long since = movedSince.get();
        return since == 0 ? MARKS_AFTER : Math.max(0, Math.min(MARKS_AFTER, since + MARKS_AT_LATEST - now));
    }

    private void passMoved() {
        movedSince.set(0);
        final Map<String, Integer> all = TGHubSeen.all(account), grown = new HashMap<>();
        for (String key : moved) {
            moved.remove(key);
            if (all.containsKey(key)) {
                grown.put(key, all.get(key));
            }
        }
        passMarks(grown);
    }

    /** The user has seen more here: the other devices are told when the mark has stopped moving, or every 2 seconds while it goes on. */
    static void onMark(int account, String key) {
        final TGHubSync sync = instances[account];
        if (sync != null && sync.connected) {
            sync.moved.add(key);
            queue().cancelRunnable(sync.marks);
            queue().postRunnable(sync.marks, sync.marksWait(android.os.SystemClock.elapsedRealtime()));
        }
    }

    // --- the open chat ---

    private static final long[] openChats = new long[UserConfig.MAX_ACCOUNT_COUNT];

    /** Hook in {@code ChatActivity}: the chat came to the front, or left it. Its files are fetched first. Interface thread. */
    public static void onChat(int account, long dialogId, boolean front) {
        synchronized (openChats) {
            if (!front && openChats[account] != dialogId) {
                return; // another one is there already
            }
            openChats[account] = front ? dialogId : 0;
        }
        final TGHubSync sync = instances[account];
        final TGHubSyncClient current = sync == null ? null : sync.client;
        if (front && current != null) {
            current.chatOpened();
        }
    }

    @Override
    public long openChat() {
        synchronized (openChats) {
            return openChats[account];
        }
    }

    private final Runnable finish = () -> {
        if (!awake()) {
            halt();
        }
    };

    /** The screen goes off with the application on it: the phone does not fall asleep before what waits is sent. */
    private static void stayAwake() {
        for (TGHubSync sync : instances) {
            if (sync != null && sync.client != null) {
                try {
                    final PowerManager power = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
                    power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tghub:sync").acquire(LAST_SENT);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                return;
            }
        }
    }

    private final Runnable tryReach = this::tryReach;

    /** The user looks at the state of Sync: if the server was out of reach, it is tried now. */
    public void tryNow() {
        if (connected && unreachable) {
            queue().postRunnable(tryReach);
        }
    }

    /**
     * The engine's pauses grow to hours while the server is out of reach. As long as the user has TGHub on the screen
     * they end after a minute; a pause the server itself has asked for stays.
     */
    private void tryReach() {
        queue().cancelRunnable(tryReach);
        final TGHubSyncClient current = client;
        if (connected && unreachable && current != null && foreground()) {
            current.host().listen(true);
            queue().postRunnable(tryReach, TRY_AGAIN);
        }
    }

    /** Works in the background, about every 10 minutes: a server that was out of reach is tried again. */
    static void onAlarm() {
        each(sync -> {
            final TGHubSyncClient current = sync.client;
            if (sync.unreachable && current != null && awake()) {
                current.host().listen(true);
            }
        });
    }

    /** The application is not in use any more: what waits is sent, then the engine is closed, unless it works in the background. */
    private void rest() {
        final TGHubSyncClient current = client;
        if (foreground() || current == null) {
            return;
        }
        queue().cancelRunnable(marks);
        moved.clear();
        movedSince.set(0);
        passMarks(TGHubSeen.all(account));
        if (awake()) {
            return;
        }
        current.host().listen(false);
        queue().cancelRunnable(finish);
        queue().postRunnable(finish, FINISH);
    }

    /** Afterwards nothing writes into the database any more. */
    private synchronized void halt() {
        final TGHubSyncClient current = client;
        client = null;
        if (current != null) {
            current.host().close();
        }
        code = null;
        asks = null;
    }

    /** The account logs out, and its database goes (storage queue). Sync does not hold that up with a request. */
    static void onWipe(int account) {
        final TGHubSync sync = instances[account];
        if (sync == null) {
            return;
        }
        sync.connected = false;
        sync.halt();
        synchronized (sync) {
            if (sync.secrets != null) {
                sync.secrets.delete();
                sync.secrets = null;
            }
        }
        sync.forget();
        sync.changedLook();
    }

    private void forget() {
        synced = unreachable = pending = joining = leaving = approved = paired = false;
        ghostRules.restore((byte) 0);
        queued = 0;
        gone = erased = 0;
        agePaused = false;
        goneBy = Collections.emptyList();
        terms = null;
        stop = -1;
        stopAbout = null;
        code = null;
        asks = null;
        pairingFailure = -1;
        devices = Collections.emptyList();
        usage = null;
        restoreProgress(null);
        host = "";
        synchronized (warnings) {
            warnings.clear();
        }
    }

    // --- connecting and leaving ---

    /** Whether this account uses Sync, or is about to. */
    public boolean isConnected() {
        return connected;
    }

    /** Connected for good: only then do questions name the other devices. */
    public boolean isMember() {
        return connected && !pending && !isRemoved();
    }

    /** Another device has disconnected this one. Nothing of Sync is deleted before the user has chosen what follows. */
    public boolean isRemoved() {
        return connected && stop == Output.Event.STOP_REMOVED;
    }

    /** The server this device was removed from, to begin there again; null if it cannot be read. */
    public Link formerLink() {
        try {
            final byte[] server = store().state("server");
            return server == null || host.isEmpty() ? null : Link.known(host, server);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The user does not want to go on after a removal. What was saved stays. */
    public void forgetRemoved() {
        queue().postRunnable(() -> {
            if (isRemoved()) {
                end(false, -1);
            }
        });
    }

    /** The first device: a space of its own, with the invitation or as a further account of the same person. */
    public void create(Link link, Utilities.Callback<String> failed) {
        connect(link, null, failed);
    }

    /** A further device, with the code a connected one shows. */
    public void join(Link link, String code, Utilities.Callback<String> failed) {
        connect(link, code, failed);
    }

    /** {@code failed}: what to tell the user if it cannot even begin (interface thread). */
    private void connect(Link link, String code, Utilities.Callback<String> failed) {
        final Utilities.Callback<String> fail = text -> AndroidUtilities.runOnUIThread(() -> failed.run(text));
        withSession(fail, session -> enter(link, code, session, fail));
    }

    /** The server does not know the person (any more): another invitation of the same server, and all goes on. */
    public void renew(Link link, Utilities.Callback<String> failed) {
        final Utilities.Callback<String> fail = text -> AndroidUtilities.runOnUIThread(() -> failed.run(text));
        if (link.token == null || !java.util.Arrays.equals(link.server, store().state("server"))) {
            fail.run(TGHubStrings.syncAlreadyConnected());
            return;
        }
        withSession(fail, session -> send(Command.create(link.token, null, session), result -> {
            if (result == Host.OK) {
                drop(Output.Event.WARN_INVITE_GONE);
                changedLook();
            } else {
                fail.run(TGHubStrings.syncCannotRun());
            }
        }));
    }

    /** Whether the server waits for another invitation. */
    public boolean needsInvitation() {
        synchronized (warnings) {
            for (Output.Event event : warnings.values()) {
                if (event.kind == Output.Event.WARNING && event.reason == Output.Event.WARN_INVITE_GONE) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code then} on the queue. */
    private void withSession(Utilities.Callback<String> fail, Utilities.Callback<Session> then) {
        ConnectionsManager.getInstance(account).sendRequest(new TL_account.getAuthorizations(), (response, error) -> queue().postRunnable(() -> {
            Session session = null;
            if (response instanceof TL_account.authorizations) {
                for (TLRPC.TL_authorization authorization : ((TL_account.authorizations) response).authorizations) {
                    if (authorization.current) {
                        session = new Session(0, authorization.date_created, authorization.api_id, authorization.platform, authorization.device_model);
                    }
                }
            }
            if (session == null) {
                fail.run(TGHubStrings.syncNoTelegram());
                return;
            }
            then.run(session);
        }));
    }

    private synchronized void enter(Link link, String code, Session session, Utilities.Callback<String> fail) {
        final long id = UserConfig.getInstance(account).getClientUserId();
        if (id == 0) {
            return;
        }
        if (isMember()) {
            fail.run(TGHubStrings.syncAlreadyConnected());
            return;
        }
        try {
            if (!TGHubSyncCore.usable()) {
                fail.run(TGHubStrings.syncCannotRun());
                return;
            }
            final byte[] member = code == null ? member(link.server) : null; // also of this account, if it was removed
            if (code == null && link.token == null && member == null) {
                fail.run(TGHubStrings.syncNeedsInvitation());
                return;
            }
            halt();
            final TGHubSyncStore store = store();
            store.begin();
            try {
                store.attempt();
                store.setState("host", link.host.getBytes(StandardCharsets.UTF_8));
                store.setState("server", link.server);
                store.setState(PENDING, code == null ? CREATE : JOIN);
                store.setState(CATCHING, code == null ? null : new byte[]{1});
                store.commit();
            } catch (RuntimeException e) {
                store.rollback();
                throw e;
            }
            forget();
            prepare(id);
            start();
            client.host().listen(awake());
            client.host().send(code == null ? Command.create(member == null ? link.token : null, member, session) : Command.join(code, session), result -> {
                if (result != Host.OK) {
                    queue().postRunnable(() -> end(true, -1));
                    fail.run(code != null && result == Host.INVALID ? TGHubStrings.syncWrongCode() : TGHubStrings.syncCannotRun());
                }
            });
        } catch (Exception e) {
            fail.run(TGHubStrings.syncCannotRun());
        }
    }

    /** The secret of the person, if another account here is connected to the same server. */
    private static byte[] member(byte[] server) {
        for (TGHubSync other : instances) {
            if (other == null || !other.connected || other.pending || other.secrets == null) {
                continue;
            }
            try {
                final byte[] wrapped = other.store().state("member");
                if (wrapped != null && java.util.Arrays.equals(server, other.store().state("server"))) {
                    return other.secrets.unwrap("member".getBytes(StandardCharsets.US_ASCII), wrapped);
                }
            } catch (Exception ignored) {
                // then the invitation is used
            }
        }
        return null;
    }

    /**
     * Sync ends here; what was saved stays. {@code left}: the user wants it so. {@code reason}: a stop to tell the user of,
     * or -1. A connection that was not made yet leaves everything as it was before the attempt.
     */
    private synchronized void end(boolean left, int reason) {
        if (!connected) {
            return;
        }
        halt();
        final boolean former;
        try {
            store().begin();
            try {
                if (store().state(PENDING) != null) {
                    store().giveUp();
                } else if (left) {
                    store().left();
                } else {
                    if (reason >= 0) {
                        pauseAge();
                    }
                    store().ended(stop == Output.Event.STOP_REMOVED);
                }
                former = store().connected();
                store().commit();
            } catch (RuntimeException e) {
                store().rollback();
                throw e;
            }
        } catch (RuntimeException e) {
            queue().postRunnable(() -> end(left, reason), 10_000);
            return;
        }
        for (Map.Entry<Long, HashSet<Integer>> entry : store().takeChanges().entrySet()) {
            TGHubHistory.onSynced(account, entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        forget();
        if (former) { // this device was removed from another space, and the user has still to choose what follows
            prepare(user);
            changedLook();
            return;
        }
        connected = false;
        if (secrets != null) {
            secrets.delete();
            secrets = null;
        }
        countGone(); // that waits for the user also without Sync
        if (reason >= 0) {
            preferences().edit().putInt(user + "_" + KEY_ENDED, reason).apply();
        }
        changedLook();
    }

    /** How many records other devices have erased that {@link #leave} could delete for good. */
    public int erased() {
        return erased;
    }

    /**
     * The user disconnects this device: what waits is sent first, for an hour at most. The engine says when it is done.
     * {@code delete}: the user was told of {@link #erased} and wants it so; otherwise all of that is shown again.
     */
    public void leave(boolean delete) {
        final TGHubSyncClient current = client;
        if (pending) {
            queue().postRunnable(() -> end(true, -1));
            return;
        } else if (current == null) {
            return;
        }
        final int before = stops;
        current.host().post(() -> {
            store().setState(TGHubSyncStore.DELETE_ERASED, delete ? new byte[]{1} : null); // before the engine can say that it is done
            current.host().send(Command.leave(), result -> {
                if (result == Host.OK) {
                    leaving = true;
                    store().setState("leaving", new byte[]{1});
                    goesOn(before);
                } else if (result != Host.CLOSED) {
                    queue().postRunnable(() -> end(true, -1)); // there is nothing left that could say goodbye
                }
            });
        });
    }

    /** What another device may have set is not used to delete anything before the user has looked at it. */
    private void pauseAge() {
        for (int type = 0; type < 3; type++) {
            if (TGHubHistorySettings.retentionDays(account, type) > 0) {
                store().pauseAge(true);
            }
        }
    }

    /** Whether the user has to confirm for how long this device keeps what it has saved. */
    public boolean agePaused() {
        return agePaused;
    }

    /** The terms are right as they are now. */
    public void ageSeen() {
        agePaused = false;
        queue().postRunnable(() -> {
            try {
                store().pauseAge(false);
            } catch (RuntimeException e) {
                FileLog.e(e);
                agePaused = true;
                changedLook();
                return;
            }
            if (connected && !isRemoved()) {
                change(this::postTerms);
            }
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistory.checkRetentionNow(account));
        });
        changedLook();
    }

    private void postTerms() {
        for (int type = 0; type < 3; type++) {
            store().post(Command.set(new Records.Setting(Records.SettingKey.saving(KEEP + type), TGHubHistorySettings.retentionDays(account, type))));
        }
    }

    /** Why Sync ended by itself: {@link Output.Event#STOP_LOG_LOST}, or -1. */
    public int ended() {
        return preferences().getInt(UserConfig.getInstance(account).getClientUserId() + "_" + KEY_ENDED, -1);
    }

    // --- what the screens ask for ---

    private void send(byte[] command, Host.Result result) {
        final TGHubSyncClient current = client;
        if (current != null) {
            current.host().send(command, result);
        } else if (result != null) {
            result.on(Host.CLOSED);
        }
    }

    /** {@code result} on the interface thread. */
    private void ask(byte[] command, Utilities.Callback<Integer> result) {
        send(command, code -> AndroidUtilities.runOnUIThread(() -> {
            if (result != null) {
                result.run(code);
            }
        }));
    }

    public void invite(boolean insist, Utilities.Callback<Integer> result) {
        code = null;
        asks = null;
        approved = paired = false;
        pairingFailure = -1;
        ask(Command.invite(insist), result);
    }

    public void approve(boolean yes) {
        asks = null;
        approved = yes;
        ask(Command.approve(yes), null);
        changedLook();
    }

    public void stopPairing() {
        code = null;
        asks = null;
        pairingFailure = -1;
        ask(Command.stopPairing(), null);
    }

    /**
     * {@code ended}: by Telegram's own list its session is over. Only then may a device of the first day do this, and never
     * with {@code since}.
     */
    public void revoke(byte[] device, boolean ended, Long since, Utilities.Callback<Integer> result) {
        final int before = stops;
        final Host.Result last = code -> {
            if (code == Host.OK) {
                store().setState("cleanup", new byte[]{1}); // on the engine's queue: before the server can have answered
                goesOn(before); // it works after most stops, and ends them
            }
            AndroidUtilities.runOnUIThread(() -> result.run(code));
        };
        send(Command.revoke(device, false, since), first -> {
            if (first == Host.TOO_YOUNG && ended && since == null) {
                send(Command.revoke(device, true, null), last);
            } else {
                last.on(first);
            }
        });
    }

    /** The engine has gone on after a stop, unless it has stopped again since. */
    private void goesOn(int before) {
        if (stop >= 0 && stops == before) {
            stop = -1;
            stopAbout = null;
            store().setState("stop", null);
        }
        changedLook();
    }

    /** How many saved messages and versions the other devices know nothing of any more: they are hidden here until the user decides. */
    public int gone() {
        return gone;
    }

    /** From which devices it may be. */
    public String goneBy() {
        return names(goneBy);
    }

    /** For how many days the server keeps copies and media, 0 for ever, if the user is to look at that; or null. */
    public long[] terms() {
        return terms;
    }

    /** {@code longer}: for ever, on all devices. Shorter terms are not set in this version. */
    public void termsSeen(boolean longer) {
        terms = null;
        change(() -> {
            store().setState(CHECK_TERMS, null);
            for (int item = 0; longer && item < 2; item++) {
                store().post(Command.set(new Records.Setting(Records.SettingKey.server(item), 0)));
            }
        });
        changedLook();
    }

    private long[] keptTerms() {
        if (store().state(CHECK_TERMS) == null) {
            return null;
        }
        final long[] result = new long[2];
        boolean any = false;
        for (int item = 0; item < 2; item++) {
            final byte[] days = store().state(TERM + item);
            result[item] = days == null ? 0 : Long.parseLong(new String(days, StandardCharsets.US_ASCII));
            any |= days != null;
        }
        return any ? result : null; // nobody has ever set one: nothing to look at
    }

    /** The user says that it was really theirs: all of it is shown again, and passed on once more. */
    public void takeBack() {
        decide(TGHubSyncStore::takeBack);
    }

    /** The user does not want it. */
    public void deleteGone() {
        decide(TGHubSyncStore::deleteGone);
    }

    /** One hidden record and what is known of it here. */
    public static final class HiddenRecord {
        final TGHubSyncStore.Hidden row;
        /** Null: the chat is not known here. */
        public final String chat;
        /** After the disconnecting of which devices, as far as they are known. */
        public final String devices;

        HiddenRecord(TGHubSyncStore.Hidden row, String chat, String devices) {
            this.row = row;
            this.chat = chat;
            this.devices = devices;
        }
    }

    /** The newest of {@link #gone}, for the interface thread; null if they cannot be read now. Asks nobody for anything. */
    void hiddenRecords(int limit, Utilities.Callback<ArrayList<HiddenRecord>> then) {
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            ArrayList<HiddenRecord> result = new ArrayList<>();
            try {
                final HashMap<Long, String> chats = new HashMap<>();
                for (TGHubSyncStore.Hidden row : store().hidden(limit)) {
                    if (!chats.containsKey(row.dialogId)) {
                        chats.put(row.dialogId, chatName(row.dialogId));
                    }
                    result.add(new HiddenRecord(row, chats.get(row.dialogId), names(row.by)));
                }
            } catch (RuntimeException e) {
                FileLog.e(e);
                result = null;
            }
            final ArrayList<HiddenRecord> all = result;
            AndroidUtilities.runOnUIThread(() -> then.run(all));
        });
    }

    /** From memory or Telegram's database, on its queue. */
    private String chatName(long dialogId) {
        if (dialogId > 0) {
            TLRPC.User user = MessagesController.getInstance(account).getUser(dialogId);
            if (user == null) {
                user = MessagesStorage.getInstance(account).getUser(dialogId);
            }
            return user == null ? null : UserObject.getUserName(user);
        }
        TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        if (chat == null) {
            chat = MessagesStorage.getInstance(account).getChat(-dialogId);
        }
        return chat == null ? null : chat.title;
    }

    /** The same for one of them. */
    public void takeBack(HiddenRecord record) {
        decide(store -> store.takeBack(record.row));
    }

    public void deleteGone(HiddenRecord record) {
        decide(store -> store.deleteGone(record.row));
    }

    private interface Decision {
        void on(TGHubSyncStore store);
    }

    private void decide(Decision decision) {
        final Runnable task = () -> {
            final TGHubSyncStore store = store();
            store.begin();
            try {
                decision.on(store);
                store.commit();
            } catch (RuntimeException e) {
                store.rollback();
                FileLog.e(e);
                return;
            }
            saved(store.takeChanges(), queued);
        };
        if (connected) {
            change(task);
        } else if (UserConfig.getInstance(account).getClientUserId() != 0) {
            queue().postRunnable(task); // what is hidden waits for the user also after Sync has ended
        }
    }

    /** The names of these devices, as far as they are known. */
    public String names(List<byte[]> ids) {
        final StringBuilder names = new StringBuilder();
        for (byte[] id : ids) {
            for (Output.Device device : devices) {
                if (java.util.Arrays.equals(device.id, id)) {
                    names.append(names.length() == 0 ? "" : ", ").append(device.session.model);
                }
            }
        }
        return names.toString();
    }

    private String nameOrUnknown(byte[] id) {
        final String name = id == null ? "" : names(Collections.singletonList(id));
        return name.isEmpty() ? TGHubStrings.syncUnknownDevice() : name;
    }

    /** What the screen says of the stop. */
    public String stopText() {
        return TGHubStrings.syncStopped(stop, stopAbout == null ? "" : names(Collections.singletonList(stopAbout)));
    }

    public String warningText(Output.Event warning) {
        if (warning.kind == Output.Event.REMOVED) {
            return TGHubStrings.syncRemovedEnded(nameOrUnknown(warning.bytes), warning.about.isEmpty() ? nameOrUnknown(null) : names(warning.about).isEmpty() ? nameOrUnknown(null) : names(warning.about));
        }
        return warning.kind == Output.Event.RECOVERY ? TGHubStrings.syncRecovery(warning.reason, names(warning.about))
            : TGHubStrings.syncWarning(warning.reason, names(warning.about), warning.time == null ? null : LocaleController.formatDateTime(warning.time / 1000, true));
    }

    /** After a stop, once the user has insisted. */
    public void tryAgain() {
        final int before = stops;
        send(Command.resume(), result -> {
            if (result == Host.OK) {
                goesOn(before);
            }
        });
    }

    public void askUsage() {
        ask(Command.usage(), null);
    }

    public int status() {
        if (!connected) {
            return OFF;
        } else if (stop >= 0) {
            return STOPPED;
        } else if (proxyInTheWay()) {
            return PROXY;
        } else if (leaving) {
            return LEAVING;
        } else if (unreachable) {
            return UNREACHABLE;
        } else if (pending) {
            return CONNECTING;
        }
        return synced && queued == 0 ? SYNCED : SYNCING;
    }

    public int stopReason() {
        return stop;
    }

    public String host() {
        return host;
    }

    public String code() {
        return code;
    }

    /** Milliseconds. */
    public long codeUntil() {
        return codeUntil;
    }

    /** Who wants to be connected, or null. */
    public Session asks() {
        return asks;
    }

    public boolean paired() {
        return paired;
    }

    /** Of {@code Output.Event.FAILED_...}, or -1. */
    public int pairingFailure() {
        return pairingFailure;
    }

    public List<Output.Device> devices() {
        return devices;
    }

    public Output.Usage usage() {
        return usage;
    }

    /** What the screens and "Скопировать диагностику" show. Nobody is asked for it. {@code done} on the interface thread. */
    void facts(Utilities.Callback<TGHubSyncDiagnostics.Facts> done) {
        queue().postRunnable(() -> {
            final TGHubSyncDiagnostics.Facts facts = new TGHubSyncDiagnostics.Facts();
            facts.now = seconds();
            facts.app = BuildVars.BUILD_VERSION_STRING;
            facts.core = TGHubSyncCore.version();
            facts.system = "Android " + Build.VERSION.RELEASE;
            facts.status = status();
            facts.stop = stop;
            facts.syncedAt = progress.syncedAt();
            facts.error = progress.last(facts.now);
            facts.records = facts.status == SYNCED ? 0 : queued; // both change meanwhile
            facts.uploads = uploadsMedia();
            facts.loads = loadsByItself();
            facts.wifi = wifiOnly();
            if (connected) {
                try {
                    facts.upload = facts.uploads ? store().filesToUpload() : 0;
                    facts.download = store().filesToDownload();
                } catch (Exception e) {
                    FileLog.e(e); // the account is just logging out
                }
            }
            final Output.Usage used = usage;
            if (used != null) {
                facts.media = used.blobs;
                facts.text = used.text;
                facts.used = used.userLimit == null ? used.blobs + used.text : used.user;
                facts.limit = used.userLimit == null ? -1 : used.userLimit;
            }
            for (Output.Device device : devices) {
                facts.devices += device.connected ? 1 : 0;
            }
            facts.warnings(warnings());
            AndroidUtilities.runOnUIThread(() -> done.run(facts));
        });
    }

    public List<Output.Event> warnings() {
        synchronized (warnings) {
            return new ArrayList<>(warnings.values());
        }
    }

    private static String name(Output.Event event) {
        return TGHubSyncStore.hex(event.encoded);
    }

    /** News of something that has happened, which the engine does not repeat; the others last as long as their reason. */
    private static boolean isOnce(Output.Event event) {
        if (event.kind == Output.Event.RECOVERY || event.kind == Output.Event.REMOVED) {
            return true;
        }
        switch (event.reason) {
            case Output.Event.WARN_RESTORED:
            case Output.Event.WARN_NOT_REMOVED:
            case Output.Event.WARN_CLOCK:
            case Output.Event.WARN_STILL_COUNTS:
            case Output.Event.WARN_CONTRADICTS:
            case Output.Event.WARN_ALSO_REMOVED:
            case Output.Event.WARN_NOTHING_SINCE:
                return true;
            default:
                return untilSynced(event);
        }
    }

    /** Told once as well, but true until the server answers as it should. */
    private static boolean untilSynced(Output.Event event) {
        return event.kind == Output.Event.WARNING && (event.reason == Output.Event.WARN_SERVER || event.reason == Output.Event.WARN_DENIED || event.reason == Output.Event.WARN_INVITE_GONE);
    }

    /** The user has seen these on the screen. */
    public void seen(Collection<Output.Event> shown) {
        final ArrayList<String> names = new ArrayList<>();
        synchronized (warnings) {
            for (Output.Event event : shown) {
                if (isOnce(event) && !untilSynced(event)) {
                    names.add(name(event));
                }
            }
            warnings.keySet().removeAll(names);
        }
        if (!names.isEmpty()) {
            change(() -> {
                for (String name : names) {
                    store().setState(NOTICE + name, null);
                }
            });
        }
    }

    /** {@code reason} -1: all that end with {@link Output.Event#SYNCED}. Engine's queue. */
    private void drop(int reason) {
        synchronized (warnings) {
            for (java.util.Iterator<Output.Event> all = warnings.values().iterator(); all.hasNext(); ) {
                final Output.Event event = all.next();
                if (untilSynced(event) && (reason < 0 || event.reason == reason)) {
                    all.remove();
                    store().setState(NOTICE + name(event), null);
                }
            }
        }
    }

    /** What the user should know. Returns whether it is new. */
    private boolean notice(Output.Event event) {
        if (isOnce(event)) {
            store().setState(NOTICE + name(event), event.encoded);
        }
        synchronized (warnings) {
            return warnings.put(name(event), event) == null;
        }
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private boolean option(String name) {
        return preferences().getBoolean(user + "_" + name, true);
    }

    private void setOption(String name, boolean value) {
        preferences().edit().putBoolean(user + "_" + name, value).apply();
        final TGHubSyncClient current = client;
        if (current != null) {
            current.reconsider();
        }
    }

    public boolean uploadsMedia() {
        return option(KEY_UPLOAD);
    }

    public void setUploadsMedia(boolean value) {
        setOption(KEY_UPLOAD, value);
    }

    public boolean wifiOnly() {
        return option(KEY_WIFI);
    }

    public void setWifiOnly(boolean value) {
        setOption(KEY_WIFI, value);
    }

    public boolean loadsByItself() {
        return option(KEY_LOAD);
    }

    public void setLoadsByItself(boolean value) {
        setOption(KEY_LOAD, value);
    }

    private void changedLook() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.tghubSyncChanged));
    }

    // --- what this device does ---

    /** Something was saved or erased that the other devices may want to know. Any thread. */
    static void changed(int account) {
        final TGHubSync sync = instances[account];
        final TGHubSyncClient client = sync == null ? null : sync.client;
        if (client != null) {
            client.host().pass();
        }
    }

    /** Puts a command into the queue that survives a restart. */
    private void post(byte[] command) {
        change(() -> store().post(command));
    }

    /** Writes down what is to be passed on, where nothing else writes for the engine at that moment. */
    private void change(Runnable what) {
        final TGHubSyncClient current = client;
        if (current != null) {
            current.host().post(() -> {
                what.run();
                current.host().pass();
            });
        } else {
            queue().postRunnable(() -> {
                if (connected) {
                    what.run();
                }
            });
        }
    }

    /**
     * The user deletes messages and does not keep them: the other devices, which see only that they are gone, must not
     * keep them either. Before Telegram's own deletion: afterwards nobody knows their dates.
     */
    static void onOwnDeletion(int account, long dialogId, Collection<Integer> ids) {
        final TGHubSync sync = instances[account];
        if (sync == null || !sync.connected) {
            return;
        }
        final ArrayList<Integer> copy = new ArrayList<>(ids);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> eraseNow(account, dialogId, copy));
    }

    /** {@link #onOwnDeletion}, on the storage queue. */
    public static void eraseNow(int account, long dialogId, Collection<Integer> ids) {
        final TGHubSync sync = instances[account];
        if (sync == null || !sync.connected || ids == null || ids.isEmpty() || !Translator.travels(dialogId, sync.user)) {
            return;
        }
        try {
            final HashMap<Records.Peer, ArrayList<Records.MsgId>> found = new HashMap<>();
            final StringBuilder list = new StringBuilder();
            int count = 0;
            for (Integer id : ids) {
                if (id == null || id <= 0) {
                    continue;
                }
                list.append(list.length() == 0 ? "" : ",").append(id.intValue());
                if (++count % 500 == 0) {
                    sync.keys("uid = " + dialogId + " AND mid IN(" + list + ")", found);
                    list.setLength(0);
                }
            }
            if (list.length() > 0) {
                sync.keys("uid = " + dialogId + " AND mid IN(" + list + ")", found);
            }
            for (Map.Entry<Records.Peer, ArrayList<Records.MsgId>> entry : found.entrySet()) {
                sync.store().postErasure(entry.getKey(), entry.getValue());
            }
            changed(account);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** What Telegram has on the phone, by the names all devices use: date and id. Storage queue. */
    private void keys(String where, HashMap<Records.Peer, ArrayList<Records.MsgId>> found) throws Exception {
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        if (database == null) {
            return;
        }
        final SQLiteCursor cursor = database.queryFinalized("SELECT data FROM messages_v2 WHERE " + where);
        try {
            while (cursor.next()) {
                final Records.MsgKey key = key(cursor);
                if (key != null) {
                    ArrayList<Records.MsgId> ids = found.get(key.peer);
                    if (ids == null) {
                        found.put(key.peer, ids = new ArrayList<>());
                    }
                    ids.add(key.within());
                }
            }
        } finally {
            cursor.dispose();
        }
    }

    private static Records.MsgKey key(SQLiteCursor cursor) throws Exception {
        final NativeByteBuffer data = cursor.byteBufferValue(0);
        if (data == null) {
            return null;
        }
        try {
            final TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
            return message == null || message.peer_id == null || message.id <= 0 || message.date <= 0 ? null : Translator.key(message);
        } finally {
            data.reuse();
        }
    }

    /** The user clears a chat or leaves it: the other devices do not take that for deletions to be kept. */
    static void onOwnClear(int account, long dialogId) {
        final TGHubSync sync = instances[account];
        if (sync == null || !sync.connected || !Translator.travels(dialogId, sync.user)) {
            return;
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            try {
                final HashMap<Records.Peer, ArrayList<Records.MsgId>> found = new HashMap<>();
                sync.keys("uid = " + dialogId + " AND mid > 0 ORDER BY date DESC, mid DESC LIMIT 1", found);
                for (Map.Entry<Records.Peer, ArrayList<Records.MsgId>> entry : found.entrySet()) {
                    sync.store().post(Command.record(new Records.OwnClear(entry.getKey(), entry.getValue().get(0), sync.now())));
                }
                changed(account);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    // --- marks of what was seen ---

    /** Those of the marks that the engine does not know yet. */
    private void passMarks(Map<String, Integer> all) {
        final TGHubSyncClient current = client;
        if (current == null || pending || all.isEmpty()) {
            return;
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
            if (database == null || client != current) {
                return;
            }
            boolean any = false;
            for (Map.Entry<String, Integer> entry : all.entrySet()) {
                try {
                    any |= passMark(database, entry.getKey(), entry.getValue());
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (any) {
                current.host().pass();
            }
        });
    }

    private boolean passMark(SQLiteDatabase database, String mark, int id) throws Exception {
        if (id <= 0 || mark.startsWith("c")) {
            return false; // comments: not in this version
        }
        final int split = mark.indexOf('_');
        final long dialogId = Long.parseLong(split < 0 ? mark : mark.substring(0, split));
        final long topic = split < 0 ? 0 : Long.parseLong(mark.substring(split + 1));
        if (!Translator.travels(dialogId, user) || topic < 0 || topic > Integer.MAX_VALUE || MessagesController.getInstance(account).isMonoForum(dialogId) || id <= store().seen(mark)) {
            return false;
        }
        final SQLiteCursor cursor = database.queryFinalized("SELECT data FROM " + (topic == 0 ? "messages_v2 WHERE " : "messages_topics WHERE topic_id = " + topic + " AND ") + "uid = " + dialogId + " AND mid = " + id);
        Records.MsgKey key;
        try {
            key = cursor.next() ? key(cursor) : null;
        } finally {
            cursor.dispose();
        }
        if (key == null) {
            key = store().deletedKey(dialogId, id); // the last one the user has seen was deleted
        }
        if (key == null) {
            return false;
        }
        store().post(Command.record(new Records.Seen(key.peer, topic == 0 ? null : topic, key.within())));
        store().setSeen(mark, id);
        return true;
    }

    /** All devices know this mark now; 0: none. One of this device's that they do not know yet is kept. */
    private void seen(Records.Peer peer, Long root, int id) {
        final long dialogId = Translator.dialogId(peer);
        final String mark = root == null ? String.valueOf(dialogId) : dialogId + "_" + root;
        final int known = store().seen(mark);
        store().seenCame(mark, known, id);
        seenCame = true;
    }

    /** Marks of other devices wait in {@link TGHubSyncStore#seenDue}. */
    private boolean seenCame;

    /** They are taken over, by the interface thread as all marks are, and wait until that is saved. On the engine's queue. */
    private void takeSeen(TGHubSyncClient current) {
        final Map<String, Integer> due = store().seenDue(), taken = new HashMap<>();
        if (due.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Integer> entry : due.entrySet()) {
            final String mark = entry.getKey();
            final int id = store().seen(mark), split = mark.indexOf('_');
            taken.put(mark, id);
            TGHubSeen.fromSync(account, Long.parseLong(split < 0 ? mark : mark.substring(0, split)), split < 0 ? 0 : Long.parseLong(mark.substring(split + 1)), entry.getValue(), id);
        }
        AndroidUtilities.runOnUIThread(() -> current.host().post(() -> {
            TGHubSeen.flush();
            store().seenTaken(taken);
        }));
    }

    // --- settings ---

    private static final String[] SAVING = {"deleted", "deleted_0", "deleted_1", "deleted_2", "edits", "edits_0", "edits_1", "edits_2",
        "media", "media_0", "media_1", "media_2", "media_3", "media_4", "formatting", "reactions", "bots"};
    /** The first of the three terms. */
    private static final int KEEP = 21;
    /** The first of the five numbers that say which media is not saved ({@link TGHubHistorySettings#MEDIA_SKIP}). */
    private static final int SKIP = 24;
    static final int READ_AFTER_ACTION = 5, SCHEDULED = 6, SILENT = 7, SUGGEST_STORIES = 8;

    /** A switch of "Сохранение сообщений" was turned by the user, or a term chosen. */
    static void onSaving(int account, String name, int value, boolean wider) {
        final TGHubSync sync = here(account);
        if (sync == null) {
            return;
        }
        final int item = item(name);
        if (item >= 0) {
            sync.post(Command.set(new Records.Setting(Records.SettingKey.saving(item), value)));
        }
        if (wider) {
            sync.wider();
        }
    }

    private static int item(String name) {
        if (name.startsWith("retention_")) {
            return KEEP + name.charAt(name.length() - 1) - '0';
        }
        for (int i = 0; i < SAVING.length; i++) {
            if (SAVING[i].equals(name)) {
                return i;
            }
        }
        for (int i = 0; i < TGHubHistorySettings.MEDIA_SKIP.length; i++) {
            if (TGHubHistorySettings.MEDIA_SKIP[i].equals(name)) {
                return SKIP + i;
            }
        }
        return -1; // marks, icons, what is downloaded at once: each device has its own
    }

    /** The account's Sync if it is on and this is the user's doing. */
    private static TGHubSync here(int account) {
        final TGHubSync sync = instances[account];
        return sync == null || !sync.connected || applying.get() != null ? null : sync;
    }

    /** The user has turned an item of the common switch of Ghost Mode on or off. {@code pass}: for all devices. */
    static void onGhostHere(int account, int item, boolean on, boolean pass) {
        final TGHubSync sync = here(account);
        if (sync == null) {
            return;
        }
        sync.ghostRules.changedHere(item);
        queue().postRunnable(sync::keepGhostOff);
        if (pass) {
            sync.post(Command.set(new Records.Setting(Records.SettingKey.ghost(item), on ? 1 : 0)));
        }
    }

    /** Whether turning something off could mean the other devices as well. */
    boolean hasOthers() {
        if (!isMember()) {
            return false;
        }
        final List<Output.Device> known = devices;
        for (Output.Device device : known) {
            if (device.connected && !device.current) {
                return true;
            }
        }
        return known.isEmpty(); // not known yet
    }

    /** Another option of Ghost Mode was changed: other devices follow only to more privacy. */
    static void onGhost(int account, int item, int value) {
        final TGHubSync sync = here(account);
        if (sync != null && (item == READ_AFTER_ACTION ? value == 0 : value > 0)) {
            sync.post(Command.set(new Records.Setting(Records.SettingKey.ghost(item), value)));
        }
    }

    /** An exception of a chat was changed, from one value to another. */
    static void onException(int account, long dialogId, int kind, int before, int value) {
        final TGHubSync sync = here(account);
        if (sync == null || before == value || !Translator.travels(dialogId, sync.user)) {
            return;
        }
        if (kind == TGHubChatExceptions.KIND_SAVE || privacy(value) > privacy(before) && value != TGHubChatExceptions.ALWAYS) {
            final Records.Peer peer = sync.chats.peer(dialogId);
            if (peer != null) {
                sync.post(Command.set(new Records.Setting(Records.SettingKey.exception(peer, kind), value)));
            } else {
                AndroidUtilities.runOnUIThread(() -> { // when the new value is in place
                    sync.change(() -> sync.later(dialogId, kind));
                    sync.change(sync::passLater);
                });
            }
        }
        if (kind == TGHubChatExceptions.KIND_SAVE) {
            sync.wider();
        }
    }

    /** Of the exceptions "Чтение" and "Печатает": always, as the account, never. */
    private static int privacy(int value) {
        return value == TGHubChatExceptions.ALWAYS ? 0 : value == TGHubChatExceptions.DEFAULT ? 1 : 2;
    }

    /** An exception waits until it is known what the chat is: under a wrong kind it would be another chat. */
    private void later(long dialogId, int kind) {
        final byte[] before = store().state(EXCEPTIONS);
        final ByteBuffer all = ByteBuffer.allocate((before == null ? 0 : before.length) + 9);
        if (before != null) {
            all.put(before);
        }
        store().setState(EXCEPTIONS, all.putLong(dialogId).put((byte) kind).array());
    }

    /** Looks once for the chats of the exceptions that wait. */
    private void passLater() {
        final Set<Long> unknown = passKnown();
        if (!unknown.isEmpty()) {
            chats.find(unknown, () -> change(this::passKnown));
        }
    }

    /** Returns the chats that are still unknown. */
    private Set<Long> passKnown() {
        final Set<Long> unknown = new HashSet<>();
        final byte[] waiting = store().state(EXCEPTIONS);
        if (waiting == null) {
            return unknown;
        }
        final TGHubSyncStore store = store();
        store.begin();
        try {
            store.setState(EXCEPTIONS, null);
            final ByteBuffer all = ByteBuffer.wrap(waiting);
            while (all.remaining() >= 9) {
                final long dialogId = all.getLong();
                final int kind = all.get();
                final int value = TGHubChatExceptions.get(account, dialogId, kind); // as it is by now
                final Records.Peer peer = chats.peer(dialogId);
                if (peer == null) {
                    later(dialogId, kind);
                    unknown.add(dialogId);
                } else if (kind == TGHubChatExceptions.KIND_SAVE || value != TGHubChatExceptions.ALWAYS) {
                    store.post(Command.set(new Records.Setting(Records.SettingKey.exception(peer, kind), value)));
                }
            }
            store.commit();
        } finally {
            store.rollback(); // nothing, if it is saved
        }
        return unknown;
    }

    /** More is kept than before: what had come and was not wanted is asked for once more. */
    private void widened() {
        queue().cancelRunnable(repeat);
        queue().postRunnable(repeat, WIDEN_AFTER);
    }

    private final Runnable repeat = () -> {
        final TGHubSyncClient current = client;
        if (current != null && !pending && !catching) { // once all has come: see SYNCED
            current.host().send(Command.show(null), result -> {
                if (result == Host.OK) {
                    store().setState(WIDENED, null);
                }
            });
            current.reconsider();
        }
    };

    /** The user keeps more. */
    private void wider() {
        change(() -> store().setState(WIDENED, new byte[]{1}));
        widened();
    }

    /** Everything again, page by page. Ghost Mode is left out: what was turned off here would come on again. */
    private void show(TGHubSyncClient current, byte[] from) {
        current.host().send(Command.show(from), null);
    }

    /**
     * Which media is not saved could be chosen before the core knew of it: the other devices are told once, after an update.
     * Only when all has come: what they have told meanwhile is newer and is this device's by now. Engine's queue, in its transaction.
     */
    private void tellSkipped() {
        final TGHubSyncStore store = store();
        if (store.state(TGHubSyncStore.SKIP_TO_TELL) == null) {
            return;
        }
        store.setState(TGHubSyncStore.SKIP_TO_TELL, null);
        for (int i = 0; i < TGHubHistorySettings.MEDIA_SKIP.length; i++) {
            final int skip = TGHubHistorySettings.mediaSkip(account, i);
            if (skip != 0) {
                store.post(Command.set(new Records.Setting(Records.SettingKey.saving(SKIP + i), skip)));
            }
        }
        change(this::passLater);
    }

    /** All settings, once, when the user's first device makes the space. Engine's queue, in its transaction. */
    private void passSettings() {
        final TGHubSyncStore store = store();
        for (int i = 0; i < SAVING.length; i++) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.saving(i), TGHubHistorySettings.byName(account, SAVING[i]) ? 1 : 0)));
        }
        for (int i = 0; i < TGHubHistorySettings.MEDIA_SKIP.length; i++) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.saving(SKIP + i), TGHubHistorySettings.mediaSkip(account, i))));
        }
        if (!store.agePaused()) {
            postTerms(); // otherwise once they are confirmed
        }
        final TGHubGhostMode ghost = TGHubGhostMode.getInstance(account);
        for (TGHubGhostMode.Option option : TGHubGhostMode.Option.values()) {
            if (ghost.isEnabled(option)) {
                store.post(Command.set(new Records.Setting(Records.SettingKey.ghost(option.ordinal()), 1)));
            }
        }
        if (!ghost.readAfterAction()) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.ghost(READ_AFTER_ACTION), 0)));
        }
        if (ghost.useScheduledMessages()) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.ghost(SCHEDULED), 1)));
        }
        if (ghost.sendWithoutSound() > 0) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.ghost(SILENT), ghost.sendWithoutSound())));
        }
        if (ghost.suggestForStories()) {
            store.post(Command.set(new Records.Setting(Records.SettingKey.ghost(SUGGEST_STORIES), 1)));
        }
        for (Map.Entry<Long, int[]> entry : TGHubChatExceptions.all(account).entrySet()) {
            for (int kind = 0; kind < 3; kind++) {
                final int value = entry.getValue()[kind];
                if (Translator.travels(entry.getKey(), user) && (kind == TGHubChatExceptions.KIND_SAVE ? value != 0 : value == TGHubChatExceptions.NEVER)) {
                    later(entry.getKey(), kind);
                }
            }
        }
    }

    /** Whose word the event is that is being applied: one of {@link GhostRules}. Engine's queue. */
    private int source() {
        final TGHubSyncClient current = client;
        final byte[] asked = current == null ? null : current.host().asked();
        return Command.isSet(asked) ? GhostRules.OWN : Command.isShow(asked) ? GhostRules.REPEATED : catching ? GhostRules.CATCHING_UP : GhostRules.OTHER_DEVICE;
    }

    /** Settings are kept outside of the database: they are on the disk before the engine's rows. */
    private boolean settingsCame;

    @Override
    public void committing() {
        if (settingsCame) {
            settingsCame = false;
            TGHubHistorySettings.flush();
            TGHubGhostMode.flush();
        }
    }

    /** {@code value} null: the default again. */
    private void set(Records.SettingKey key, Long value) {
        settingsCame = true;
        final int source = source();
        final boolean showing = source == GhostRules.REPEATED;
        boolean wider = false;
        applying.set(true);
        try {
            if (key.group == Records.SettingKey.SAVING) {
                // The engine may repeat what is so already
                if (key.item < SAVING.length) {
                    final boolean before = TGHubHistorySettings.byName(account, SAVING[key.item]);
                    if (value == null || before != (value != 0)) {
                        TGHubHistorySettings.putByName(account, SAVING[key.item], value == null ? null : value != 0);
                        wider = !before && TGHubHistorySettings.byName(account, SAVING[key.item]);
                    }
                } else if (key.item >= KEEP && key.item < KEEP + 3) {
                    // An older application may not know the term another one offers: longer is safer than shorter
                    final int days = value == null || value > 3650 ? 0 : value.intValue();
                    final int before = TGHubHistorySettings.retentionDays(account, key.item - KEEP);
                    if (before != days) {
                        wider = before != 0 && (days == 0 || days > before);
                        TGHubHistorySettings.setRetentionDays(account, key.item - KEEP, days);
                    }
                } else if (key.item >= SKIP && key.item < SKIP + TGHubHistorySettings.MEDIA_SKIP.length) {
                    final int skip = value == null ? 0 : value.intValue(), before = TGHubHistorySettings.mediaSkip(account, key.item - SKIP);
                    if (before != skip) {
                        wider = (before & ~skip) != 0;
                        TGHubHistorySettings.setMediaSkip(account, key.item - SKIP, skip);
                    }
                }
            } else if (key.group == Records.SettingKey.SERVER) {
                if (key.item < 2) {
                    store().setState(TERM + key.item, value == null ? null : String.valueOf(value).getBytes(StandardCharsets.US_ASCII));
                    terms = keptTerms();
                }
            } else if (key.group == Records.SettingKey.GHOST && key.item < GhostRules.ITEMS) {
                if (ghostRules.came(ghostNow(), key.item, value, common(key.item, value), source)) {
                    TGHubGhostMode.getInstance(account).setFromSync(TGHubGhostMode.Option.values()[key.item], true);
                    ghostChanged = true;
                }
                keepGhostOff();
            } else if (key.group == Records.SettingKey.GHOST && value != null && !showing) {
                ghost(key.item, value.intValue());
            } else if (key.group == Records.SettingKey.EXCEPTION) {
                final long dialogId = Translator.dialogId(key.peer);
                final int to = value == null || value > TGHubChatExceptions.ALWAYS ? TGHubChatExceptions.DEFAULT : value.intValue();
                final int now = TGHubChatExceptions.get(account, dialogId, key.item);
                if (key.item == TGHubChatExceptions.KIND_SAVE ? now != to : value != null && !showing && privacy(to) > privacy(now)) {
                    TGHubChatExceptions.setFromSync(account, dialogId, key.item, to);
                    wider = key.item == TGHubChatExceptions.KIND_SAVE;
                }
            }
        } finally {
            applying.remove();
        }
        if (wider) { // what had come before and was not wanted here is asked for once more
            store().setState(WIDENED, new byte[]{1});
            widened();
        }
    }

    /** Writes down the value all devices have now of an item of Ghost Mode; returns the one before. */
    private Long common(int item, Long value) {
        byte[] all = store().state(GHOST_COMMON);
        if (all == null || all.length != GhostRules.ITEMS) {
            all = new byte[GhostRules.ITEMS];
            java.util.Arrays.fill(all, (byte) -1);
        }
        final byte before = all[item], now = (byte) (value == null ? -1 : value != 0 ? 1 : 0);
        if (before != now) {
            all[item] = now;
            store().setState(GHOST_COMMON, all);
        }
        return before < 0 ? null : (long) before;
    }

    private void ghost(int item, int value) {
        final TGHubGhostMode ghost = TGHubGhostMode.getInstance(account);
        if (item == READ_AFTER_ACTION && value == 0 && ghost.readAfterAction()) {
            ghost.setReadAfterAction(false);
            ghostChanged = true;
        } else if (item == SCHEDULED && value != 0 && !ghost.useScheduledMessages()) {
            ghost.setUseScheduledMessages(true);
            ghostChanged = true;
        } else if (item == SILENT && value <= TGHubGhostMode.SILENT_ALWAYS && value > ghost.sendWithoutSound()) {
            ghost.setSendWithoutSound(value);
            ghostChanged = true;
        } else if (item == SUGGEST_STORIES && value != 0 && !ghost.suggestForStories()) {
            ghost.setSuggestForStories(true);
            ghostChanged = true;
        }
    }

    private GhostRules.Mode ghostNow() {
        final TGHubGhostMode ghost = TGHubGhostMode.getInstance(account);
        final TGHubGhostMode.Option[] options = TGHubGhostMode.Option.values();
        return new GhostRules.Mode() {
            @Override
            public boolean on(int item) {
                return ghost.isEnabled(options[item]);
            }

            @Override
            public boolean locked(int item) {
                return ghost.isLocked(options[item]);
            }
        };
    }

    /** What waits outlives a restart. Not on the interface's thread. */
    private void keepGhostOff() {
        if (!connected) {
            return;
        }
        final byte waiting = ghostRules.waiting();
        final byte[] kept = store().state(GHOST_OFF);
        if (waiting != (kept == null ? 0 : kept[0])) {
            store().setState(GHOST_OFF, waiting == 0 ? null : new byte[]{waiting});
        }
    }

    private void tellGhostOff() {
        if (ghostRules.waiting() != 0) {
            AndroidUtilities.cancelRunOnUIThread(ghostOff);
            AndroidUtilities.runOnUIThread(ghostOff);
        }
    }

    /**
     * Another device has turned Ghost Mode off: that takes effect here together with the notice of it, so only while the
     * user looks at this account and nothing covers the screen. Otherwise it is tried again, as long as the application
     * is in use. Interface thread.
     */
    private final Runnable ghostOff = new Runnable() {
        @Override
        public void run() {
            final List<Integer> items = connected ? ghostRules.due(ghostNow()) : Collections.emptyList();
            if (items.isEmpty() || !foreground()) {
                return;
            }
            final TGHubGhostMode ghost = TGHubGhostMode.getInstance(account);
            if (!TGHubSyncUi.ghostTurnedOff(account, () -> ghost.keepOn(items))) {
                AndroidUtilities.runOnUIThread(this, GHOST_AGAIN);
                return;
            }
            for (int item : items) {
                ghostRules.changedHere(item);
                ghost.setFromSync(TGHubGhostMode.Option.values()[item], false);
            }
            queue().postRunnable(TGHubSync.this::keepGhostOff);
        }
    };

    // --- for the engine ---

    @Override
    public long self() {
        return user;
    }

    @Override
    public int now() {
        return ConnectionsManager.getInstance(account).getCurrentTime();
    }

    @Override
    public long millis() {
        return ConnectionsManager.getInstance(account).getCurrentTimeMillis();
    }

    @Override
    public int chatType(long dialogId) {
        return TGHubHistorySettings.chatType(account, dialogId);
    }

    @Override
    public Boolean isProtected(long dialogId) {
        final Boolean known = chats.isProtected(dialogId);
        if (known == null) {
            chats.find(Collections.singleton(dialogId), () -> change(() -> { }));
        }
        return known;
    }

    @Override
    public boolean keepsDeleted(long dialogId) {
        return TGHubHistorySettings.keepsDeleted(account, dialogId);
    }

    @Override
    public boolean keepsEdits(long dialogId) {
        return TGHubHistorySettings.keepsEdits(account, dialogId);
    }

    @Override
    public int retentionDays(int chatType) {
        return TGHubHistorySettings.retentionDays(account, chatType);
    }

    @Override
    public Translator.Ids ids() {
        return new Translator.Ids() {
            @Override
            public int local() {
                return SharedConfig.getLastLocalId();
            }

            @Override
            public long random() {
                return Utilities.random.nextLong();
            }
        };
    }

    @Override
    public Host.Engine engine(long user, byte[] server) {
        return TGHubSyncCore.open(user, server);
    }

    @Override
    public byte[] wrap(byte[] name, byte[] secret) throws Exception {
        return secrets.wrap(name, secret);
    }

    @Override
    public byte[] unwrap(byte[] name, byte[] wrapped) throws Exception {
        return secrets.unwrap(name, wrapped);
    }

    private boolean proxyInTheWay() {
        if (!SharedConfig.isProxyEnabled() || socks() != null) {
            return false;
        }
        final Http.Address address = Http.Address.parse(host);
        return address == null || !address.local;
    }

    /** The user's SOCKS proxy for Telegram, or null. */
    private static Http.Socks socks() {
        final SharedConfig.ProxyInfo proxy = SharedConfig.currentProxy;
        if (!SharedConfig.isProxyEnabled() || proxy == null || proxy.settings.getType() != ProxySettings.Type.SOCKS5) {
            return null;
        }
        return new Http.Socks(proxy.settings.getAddress(), proxy.settings.getPort(), proxy.settings.getUser(), proxy.settings.getPassword());
    }

    /** Never past the user's proxy: that would tell the server the address they hide. */
    @Override
    public Http route(String host) {
        final Http.Address address = Http.Address.parse(host);
        if (address == null) {
            return null;
        }
        if (address.local) {
            return new Http(address, null); // does not leave the phone
        }
        final Http.Socks socks = socks();
        return socks == null && SharedConfig.isProxyEnabled() ? null : new Http(address, socks);
    }

    @Override
    public void reached(boolean reached) {
        if (unreachable == reached) {
            unreachable = !reached;
            queue().cancelRunnable(tryReach);
            if (unreachable) {
                queue().postRunnable(tryReach, TRY_AGAIN);
            }
            changedLook();
        }
    }

    @Override
    public void asksAnew() {
        progress.asksAnew();
    }

    /** {@code timeout} in seconds, as {@link Output.Task} has it. */
    @Override
    public void heard(long timeout, boolean all, int kind, int detail) {
        if (kind == Progress.NONE) {
            progress.answered(timeout, all, seconds());
        } else {
            final boolean nowhere = kind == Progress.NO_ANSWER && detail < 100 && !ApplicationLoader.isNetworkOnline();
            progress.failed(timeout, nowhere ? Progress.NO_NETWORK : kind, detail, seconds());
        }
    }

    @Override
    public void failed(int kind, int detail) {
        progress.error(kind, detail, seconds());
    }

    @Override
    public boolean networkAllows() {
        return !wifiOnly() || ApplicationLoader.isConnectedToWiFi();
    }

    @Override
    public boolean uploads() {
        return !pending && uploadsMedia() && networkAllows();
    }

    @Override
    public boolean loads(long dialogId, int kind) {
        return (kind == TGHubHistoryStore.KIND_PHOTO || kind == TGHubHistoryStore.KIND_VOICE) && loadsByItself() && networkAllows()
            && TGHubHistorySettings.keepsMedia(account, dialogId, TGHubHistorySettings.mediaBit(kind));
    }

    @Override
    public void event(Output.Event event) {
        switch (event.kind) {
            case Output.Event.SYNCED:
                synced = true;
                progress.synced();
                drop(-1);
                entered();
                if (store().state(CATCHING) != null) {
                    store().showUnnamed();
                    store().setState(CATCHING, null);
                    if (store().state(WIDENED) != null) {
                        widened();
                    }
                }
                tellSkipped();
                daily = cleanup = true;
                break;
            case Output.Event.DEVICES:
                devices = event.devices;
                if (approved) { // the one that was asked about is among them now
                    approved = false;
                    paired = true;
                }
                break;
            case Output.Event.REMOVED:
                cleanup = true;
                // Not of what was before this device came, nor of its own doing
                if (event.reason == 1 && !catching && !isCurrent(event.bytes) && !isCurrentAmong(event.about) && notice(event)) {
                    alerts.add(warningText(event));
                }
                break;
            case Output.Event.DISTRUSTED:
                // A term that device had made longer stays so: the user should look
                store().setState(CHECK_TERMS, new byte[]{1});
                terms = keptTerms();
                break;
            case Output.Event.RECOVERY:
                if (notice(event)) {
                    alerts.add(warningText(event));
                }
                break;
            case Output.Event.MEMBER:
                try {
                    store().setState("member", secrets.wrap("member".getBytes(StandardCharsets.US_ASCII), event.bytes));
                } catch (Exception e) {
                    throw new IllegalStateException(e); // not saved: the engine gives it once more
                }
                break;
            case Output.Event.MERGED:
                if (event.body instanceof Records.Seen) {
                    final Records.Seen seen = (Records.Seen) event.body;
                    seen(seen.peer, seen.root, seen.last.id);
                }
                break;
            case Output.Event.GONE:
                if (event.reason == Output.Event.LOST_SEEN) {
                    seen(event.peer, event.root, 0);
                } else if (event.reason == Output.Event.LOST_SETTING) {
                    set(event.settingKey, null);
                }
                break;
            case Output.Event.SETTING:
                if (event.setting.number != null) {
                    set(event.setting.key, event.setting.number);
                }
                break;
            case Output.Event.SHOWN:
                if (event.bytes != null) {
                    final TGHubSyncClient current = client;
                    if (current != null) {
                        show(current, event.bytes);
                    }
                }
                break;
            case Output.Event.CODE:
                code = event.text;
                codeUntil = event.time;
                break;
            case Output.Event.ASKS:
                asks = event.session;
                break;
            case Output.Event.PAIRED:
                paired = true;
                code = null;
                asks = null;
                entered();
                break;
            case Output.Event.PAIRING_FAILED:
                pairingFailure = event.reason;
                approved = false;
                code = null;
                asks = null;
                break;
            case Output.Event.USAGE:
                usage = event.usage;
                break;
            case Output.Event.WARNING:
                if (event.reason == Output.Event.WARN_NOT_CONNECTED) {
                    lost();
                    break;
                }
                if (event.reason == Output.Event.WARN_UNSENT) {
                    alerts.add(warningText(event)); // Sync ends with the next event, and the screen with it
                    break;
                }
                switch (event.reason) {
                    case Output.Event.WARN_NO_ROOM:
                        progress.refused(Progress.NO_ROOM, Progress.ENGINE + (int) event.offset, seconds());
                        break;
                    case Output.Event.WARN_DENIED:
                        progress.refused(Progress.REFUSED, Progress.ENGINE + (int) event.offset, seconds());
                        break;
                    case Output.Event.WARN_INVITE_GONE:
                        progress.refused(Progress.REFUSED, Progress.INVITATION, seconds());
                        break;
                    case Output.Event.WARN_SERVER:
                        progress.refused(Progress.NOT_SECURE, Progress.OTHER_SERVER, seconds());
                        break;
                }
                final boolean fresh = notice(event);
                if (event.reason == Output.Event.WARN_WITHHELD || event.reason == Output.Event.WARN_LEFT_OUT) {
                    alertOnce("warning" + event.reason, warningText(event)); // it comes with every start
                } else if (fresh && (event.reason == Output.Event.WARN_RESTORED || event.reason == Output.Event.WARN_STILL_COUNTS || event.reason == Output.Event.WARN_CONTRADICTS
                    || event.reason == Output.Event.WARN_ALSO_REMOVED || event.reason == Output.Event.WARN_NOTHING_SINCE)) {
                    alerts.add(warningText(event));
                }
                break;
            case Output.Event.STOPPED:
                stops++;
                stopped(event.reason, event.about.isEmpty() ? null : event.about.get(0));
                break;
        }
    }

    private boolean isCurrentAmong(List<byte[]> ids) {
        for (byte[] id : ids) {
            if (isCurrent(id)) {
                return true;
            }
        }
        return false;
    }

    private boolean isCurrent(byte[] id) {
        for (Output.Device device : devices) {
            if (device.current && java.util.Arrays.equals(device.id, id)) {
                return true;
            }
        }
        return false;
    }

    /** The account has a space from now on. */
    private void entered() {
        final byte[] way = store().state(PENDING);
        if (way == null) {
            return;
        }
        store().setState(PENDING, null);
        store().entered();
        preferences().edit().remove(user + "_" + KEY_ENDED).apply();
        if (way[0] == CREATE[0]) {
            store().own();
            passSettings();
            change(this::passLater);
        }
        pending = joining = false;
    }

    private void stopped(int reason, byte[] about) {
        switch (reason) {
            case Output.Event.STOP_LEFT:
                queue().postRunnable(() -> end(true, -1));
                break;
            case Output.Event.STOP_REMOVED:
                if (store().state(PENDING) != null) { // never connected
                    queue().postRunnable(() -> end(false, -1));
                    break;
                }
                store().showErased();
                pauseAge();
                stop = reason;
                stopAbout = null;
                store().setState("stop", new byte[]{(byte) reason});
                alertOnce("stopped" + reason, stopText());
                queue().postRunnable(this::halt);
                break;
            case Output.Event.STOP_LOG_LOST:
                queue().postRunnable(() -> {
                    end(false, reason);
                    alert(TGHubStrings.syncStopped(reason, ""));
                });
                break;
            default:
                if (reason == Output.Event.STOP_DAMAGED) {
                    pauseAge();
                }
                stop = reason;
                stopAbout = about;
                final byte[] kept = new byte[about == null ? 1 : 17];
                kept[0] = (byte) reason;
                if (about != null) {
                    System.arraycopy(about, 0, kept, 1, 16);
                }
                store().setState("stop", kept);
                alertOnce("stopped" + reason, stopText());
        }
    }

    /** Important news come once in a window as well. */
    private void alertOnce(String name, String text) {
        if (store().state(name) == null) {
            store().setState(name, new byte[]{1});
            alerts.add(text);
        }
    }

    /** What came while nobody looked, and is told when TGHub is opened. Interface thread. */
    private final ArrayList<String> held = new ArrayList<>();

    private void alert(String text) {
        AndroidUtilities.runOnUIThread(() -> {
            if (foreground()) {
                TGHubSyncUi.alert(account, text);
            } else {
                held.add(text); // the Sync screen says it as well
            }
        });
    }

    private void tellHeld() {
        if (foreground() && !held.isEmpty()) {
            if (SharedConfig.appLocked || SharedConfig.isWaitingForPasscodeEnter) {
                AndroidUtilities.runOnUIThread(this::tellHeld, HELD_AFTER); // not over the passcode
                return;
            }
            final ArrayList<String> texts = new ArrayList<>(held);
            held.clear();
            for (String text : texts) {
                TGHubSyncUi.alert(account, text);
            }
        }
    }

    @Override
    public void saved(HashMap<Long, HashSet<Integer>> changes, long queued) {
        this.queued = queued;
        progress.saved(queued, seconds());
        keepProgress();
        final TGHubSyncClient now = client;
        if (now != null && now.address() != null) {
            host = now.address(); // the server may have moved
        }
        countGone();
        for (String text : alerts) {
            alert(text);
        }
        alerts.clear();
        if (ghostChanged) {
            ghostChanged = false;
            AndroidUtilities.runOnUIThread(TGHubSyncUi::ghostChanged);
        }
        catching = catching && store().state(CATCHING) != null; // only now it is saved
        tellGhostOff();
        final TGHubSyncClient current = client;
        if (seenCame && current != null) {
            seenCame = false;
            takeSeen(current);
        }
        if (daily && current != null) {
            daily = false;
            final byte[] last = store().state("held");
            final long day = millis() / DAY;
            if (last == null || Long.parseLong(new String(last, StandardCharsets.US_ASCII)) != day) {
                store().setState("held", String.valueOf(day).getBytes(StandardCharsets.US_ASCII));
                current.host().send(Command.held(store().held()), null);
            }
        }
        if (cleanup && current != null) {
            cleanup = false;
            if (store().state("cleanup") != null) {
                current.host().send(Command.cleanup(), result -> {
                    if (result == Host.OK) {
                        store().setState("cleanup", null);
                    }
                });
            }
        }
        if (!changes.isEmpty()) {
            for (Map.Entry<Long, HashSet<Integer>> entry : changes.entrySet()) {
                TGHubHistory.onSynced(account, entry.getKey(), new ArrayList<>(entry.getValue()));
            }
        }
        changedLook();
    }

    /** A file has come, or not: the message looks different. */
    @Override
    public void file(Records.Target target) {
        final Records.MsgKey key = target.message();
        if (target.copy != null) {
            TGHubHistory.redraw(account, Translator.dialogId(key.peer), key.id);
        }
        changedLook();
    }

    @Override
    public void lost() {
        queue().postRunnable(() -> {
            end(false, Output.Event.STOP_LOG_LOST);
            alert(TGHubStrings.syncWarning(Output.Event.WARN_NOT_CONNECTED, "", null));
        });
    }

    // --- files that are not here ---

    /** What stands in place of a medium that is not on this device. */
    static final class Absent {
        final String text;
        /** Pressed: the file is loaded. Null: there is nothing to load. */
        final String address;

        Absent(String text, String address) {
            this.text = text;
            this.address = address;
        }
    }

    /** Null: the message is shown as always. */
    static Absent absent(int account, TGHubHistoryStore.Saved item) {
        final TGHubSync sync = instances[account];
        if (sync == null || !sync.connected || sync.isRemoved()) {
            return item.received ? new Absent(TGHubStrings.syncFileElsewhere(), null) : null;
        }
        try {
            final Records.Target target = item.edit ? Records.Target.of(Translator.versionKey(item.message)) : Records.Target.of(Translator.key(item.message));
            switch (sync.store().fileState(target)) {
                case -1:
                    return item.received ? new Absent(TGHubStrings.syncFileElsewhere(), null) : null;
                case TGHubSyncStore.LOADING:
                    return new Absent(TGHubStrings.syncFileLoading(), null);
                default:
                    return new Absent(TGHubStrings.syncFileOnServer(), Translator.LOAD + TGHubSyncStore.hex(Cbor.encode(target)));
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Links of sponsored messages that look like one of Sync's: they stay what Telegram makes of them. */
    private static final HashSet<String> adLinks = new HashSet<>();

    /** Hook where a sponsored message is pressed, before its link opens. Interface thread. */
    public static void onAd(String url, List<TLRPC.MessageEntity> entities) {
        if (url != null && Link.looksLike(url)) {
            adLinks.add(android.net.Uri.parse(url).toString());
        }
        if (entities != null) {
            for (TLRPC.MessageEntity entity : entities) {
                onAd(entity.url, null);
            }
        }
    }

    /** A link was pressed. Returns whether it was one of Sync's. */
    public static boolean onLink(int account, String url) {
        if (url == null || adLinks.contains(url)) {
            return false;
        }
        if (url.startsWith(Translator.LOAD)) {
            final TGHubSyncClient client = getInstance(account).client;
            try {
                final Records.Target target = Cbor.decode(Utilities.hexToBytes(url.substring(Translator.LOAD.length())), Records.Target::read);
                if (client != null) {
                    client.load(target);
                }
            } catch (Exception ignored) {
                // written by somebody else
            }
            return true;
        }
        if (Link.looksLike(url)) {
            TGHubSyncUi.openLink(account, url);
            return true;
        }
        return false;
    }
}
