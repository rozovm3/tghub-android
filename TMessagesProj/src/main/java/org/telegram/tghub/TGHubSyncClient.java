package org.telegram.tghub;

import org.telegram.tghub.sync.Command;
import org.telegram.tghub.sync.Host;
import org.telegram.tghub.sync.Http;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Progress;
import org.telegram.tghub.sync.Records;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * Between the engine of TGHub Sync and what this device has saved: rows, records, files. What it needs of Android and
 * of the account it asks {@link Env} for.
 */
final class TGHubSyncClient implements Host.Client {

    static final long MOST = 100L * 1024 * 1024, MOST_LARGE = 1024L * 1024 * 1024;
    private static final int AT_ONCE = 8;
    /** The engine says nothing of an upload that has become needless: after this time its place is free again. */
    private static final long GIVEN_UP = 10 * 60_000_000_000L;
    private static final int OFFERS = 50;
    /** Room that stays free when files come from the server. */
    private static final long SPARE = 200L * 1024 * 1024;

    interface Env extends TGHubSyncStore.Policy {
        long millis();

        /** Null: the core cannot be used. */
        Host.Engine engine(long user, byte[] server);

        byte[] wrap(byte[] name, byte[] secret) throws Exception;

        /** Null: the key is gone for good. Throws: not now. */
        byte[] unwrap(byte[] name, byte[] wrapped) throws Exception;

        Http route(String host);

        /** Whether the switches and the network allow uploads now. */
        boolean uploads();

        /** Whether files of this kind come by themselves in this chat. */
        boolean loads(long dialogId, int kind);

        /** The chat on the screen, 0 if none: its files come first. */
        default long openChat() {
            return 0;
        }

        /** Whether files may be loaded over this network at all. */
        boolean networkAllows();

        /** Events about anything but saved messages and their files; on the queue, inside the transaction. */
        void event(Output.Event event);

        /** The transaction is about to succeed: what was changed outside of the database is saved first. On the queue. */
        default void committing() {
        }

        void saved(HashMap<Long, HashSet<Integer>> changes, long queued);

        /** The file of this message is being loaded, has come, or cannot. On the queue, after a transaction. */
        void file(Records.Target target);

        /** Whether the server has answered. On any thread. */
        void reached(boolean reached);

        /** See {@link Host.Client#asksAnew}. On the queue. */
        default void asksAnew() {
        }

        /** What became of a call, see {@link Host.Client#heard}. On the queue. */
        default void heard(long timeout, boolean all, int kind, int detail) {
        }

        /** Something else than a call has gone wrong, as {@link Progress} calls it. On the queue. */
        default void failed(int kind, int detail) {
        }

        void lost();
    }

    final TGHubSyncStore store;
    private final Env env;
    private final Host host;
    private volatile String address;

    /** Where the server is now: it may move. */
    String address() {
        return address;
    }

    // On the queue
    private final HashSet<Records.Target> hashing = new HashSet<>();
    private final HashMap<Records.Target, Long> started = new HashMap<>();
    /** Whether the engine has saved anything since this was last set to false. */
    private boolean changed;
    private final ArrayList<Records.Target> missing = new ArrayList<>();
    private final ArrayList<Records.Target> cancelled = new ArrayList<>();
    private final ArrayList<Records.Target> redrawn = new ArrayList<>();
    private Boolean uploads;
    /** The file of the open chat the engine was asked for last. */
    private Records.Target urgent;

    TGHubSyncClient(TGHubSyncStore store, Env env, String name) {
        this.store = store;
        this.env = env;
        host = new Host(this, name);
    }

    Host host() {
        return host;
    }

    // --- for the host ---

    @Override
    public long now() {
        return env.millis();
    }

    @Override
    public Host.Engine open() throws Exception {
        final byte[] server = store.state("server"), at = store.state("host");
        if (server == null || at == null) {
            return null;
        }
        address = new String(at, StandardCharsets.UTF_8);
        uploads = null;
        urgent = null;
        hashing.clear();
        started.clear();
        final Host.Engine engine = env.engine(env.self(), server);
        if (engine == null) {
            return null;
        }
        boolean done = false;
        try {
            final boolean[] damaged = {false}, later = {false};
            final boolean whole = store.loadRows(new TGHubSyncStore.Rows() {
                @Override
                public byte[] open(byte[] key, byte[] wrapped) throws Exception {
                    return env.unwrap(key, wrapped);
                }

                @Override
                public void row(byte[] key, byte[] value) {
                    final int result = engine.load(key, value);
                    damaged[0] |= result == Host.DAMAGED;
                    later[0] |= result != Host.OK;
                }
            });
            if (!whole || damaged[0]) {
                throw new Host.Lost(); // the key of this phone is gone for good, or the engine says so itself
            }
            if (later[0]) {
                return null; // no reason to delete anything: it is tried again
            }
            done = true;
            host.post(this::resume);
            return engine;
        } finally {
            if (!done) {
                engine.close();
            }
        }
    }

    @Override
    public void begin() {
        missing.clear();
        cancelled.clear();
        redrawn.clear();
        store.begin();
    }

    @Override
    public void commit() {
        env.committing(); // the engine does not tell of it again once its rows are saved
        store.commit();
    }

    @Override
    public void rollback() {
        store.rollback();
    }

    @Override
    public void save(Output.Change change) throws Exception {
        changed = true;
        final boolean secret = change.kind == Output.Change.SECRET && change.value != null;
        store.saveRow(change.key, secret ? env.wrap(change.key, change.value) : change.value, change.kind);
    }

    @Override
    public byte[] row(byte[] key) {
        return store.row(key);
    }

    @Override
    public List<Host.Offer> offers() {
        final ArrayList<Host.Offer> result = new ArrayList<>();
        for (TGHubSyncStore.Waiting item : store.waiting(OFFERS, env)) {
            result.add(new Host.Offer() {
                @Override
                public byte[] command() {
                    return item.command;
                }

                @Override
                public void taken(int code) {
                    store.passed(item, code == Host.OK);
                }
            });
        }
        return result;
    }

    @Override
    public Http route() {
        final String at = address;
        return at == null ? null : env.route(at);
    }

    @Override
    public void reached(boolean reached) {
        env.reached(reached);
    }

    @Override
    public void asksAnew() {
        env.asksAnew();
    }

    @Override
    public void heard(long timeout, boolean all, int kind, int detail) {
        env.heard(timeout, all, kind, detail);
    }

    @Override
    public void lost() {
        env.lost();
    }

    @Override
    public void event(Output.Event event) {
        if (event.kind == Output.Event.DEVICES) {
            store.setState("devices", event.encoded); // the names are asked for also while no engine runs
        }
        if (event.kind == Output.Event.MERGED && event.body instanceof Records.StoredFile) {
            replaced((Records.StoredFile) event.body);
        }
        if (store.apply(event, env)) {
            return;
        }
        switch (event.kind) {
            case Output.Event.UPLOADED:
                started.remove(event.file.target);
                hashing.remove(event.file.target); // answered at once: the server had the same contents
                store.stored(event.file);
                store.setFileState(event.file.target, TGHubSyncStore.LOADED);
                break;
            case Output.Event.PART:
                part(event);
                break;
            case Output.Event.DOWNLOADED:
                store.fetched(event.file);
                redrawn.add(event.file.target);
                break;
            case Output.Event.FILE_FAILED:
                started.remove(event.target);
                if (event.reason != Output.Event.FILE_GONE) { // that one is the server's
                    final boolean wrong = event.reason == Output.Event.FILE_WRONG; // it changed meanwhile, or what came is not the file
                    env.failed(wrong ? Progress.OTHER : Progress.FILE, wrong ? Progress.FILE_WRONG : Progress.FILE_READ);
                }
                if (store.uploading(event.target)) {
                    store.uploaded(event.target, TGHubSyncStore.NEVER);
                } else {
                    failed(event.target);
                }
                break;
            case Output.Event.MISSING:
                if (event.body instanceof Records.StoredFile) {
                    missing.add(((Records.StoredFile) event.body).target);
                }
                break;
            case Output.Event.WARNING:
                if (event.reason == Output.Event.WARN_MOVED) {
                    final Http.Address now = address == null ? null : Http.Address.parse(address);
                    if (now != null && now.mayMoveTo(Http.Address.parse(event.text))) {
                        store.setState("host", event.text.getBytes(StandardCharsets.UTF_8));
                        address = event.text; // the engine sees by its key whether it is the same server
                    }
                } else {
                    env.event(event);
                }
                break;
            default:
                env.event(event);
        }
    }

    /** The server still has the file whose place this one takes, for a while: it is not loaded to the end. */
    private void replaced(Records.StoredFile file) {
        final Records.StoredFile old = store.file(file.target);
        if (old != null && !java.util.Arrays.equals(old.blob, file.blob) && store.fileState(file.target) == TGHubSyncStore.LOADING) {
            store.temporary(old.blob).delete();
            if (!store.uploading(file.target)) { // that would be cancelled with it
                cancelled.add(file.target);
            }
        }
    }

    private void part(Output.Event event) {
        final Records.StoredFile file = store.fileOf(event.bytes);
        if (file == null || event.offset < 0 || event.offset + event.data.length > MOST_LARGE + 1024) {
            return;
        }
        // On the disk before the engine's rows are: it will not give this part again
        try (RandomAccessFile out = new RandomAccessFile(store.temporary(event.bytes), "rw")) {
            out.seek(event.offset);
            out.write(event.data);
            out.getFD().sync();
        } catch (IOException e) {
            env.failed(Progress.FILE, Progress.FILE_WRITE);
            failed(file.target); // no room: everything else goes on
            cancelled.add(file.target);
        }
    }

    private void failed(Records.Target target) {
        final Records.StoredFile file = store.file(target);
        if (file != null && store.fileState(target) == TGHubSyncStore.LOADING) { // or it was the one before
            store.temporary(file.blob).delete();
            store.setFileState(target, TGHubSyncStore.FAILED);
            redrawn.add(target);
        }
    }

    @Override
    public byte[] read(Output.Task task) {
        final File file;
        if (task.upload == null) {
            file = store.temporary(task.blob);
        } else {
            final TGHubSyncStore.Medium medium = store.medium(task.upload);
            file = medium == null || medium.path == null ? null : new File(medium.path);
        }
        if (file == null || task.length < 0) {
            return null;
        }
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            if (task.offset + task.length > in.length()) {
                return null;
            }
            final byte[] result = new byte[task.length];
            in.seek(task.offset);
            in.readFully(result);
            return result;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public void saved(long queued) {
        env.saved(store.takeChanges(), queued);
        for (Records.Target target : cancelled) {
            host.send(Command.cancel(target), null);
        }
        cancelled.clear();
        for (Records.Target target : missing) {
            upload(store.medium(target), true);
        }
        missing.clear();
        for (Records.Target target : redrawn) {
            env.file(target);
        }
        redrawn.clear();
        transfer();
    }

    // --- files ---

    /** Starts what may be uploaded and downloaded now. On the queue. */
    private void transfer() {
        final boolean allowed = env.uploads();
        if (uploads == null || uploads != allowed) {
            uploads = allowed;
            host.send(Command.uploads(allowed), null);
        }
        for (java.util.Iterator<Long> times = started.values().iterator(); times.hasNext(); ) {
            if (System.nanoTime() - times.next() > GIVEN_UP) {
                times.remove();
            }
        }
        final int free = AT_ONCE - hashing.size() - started.size();
        if (allowed && free > 0) {
            for (TGHubSyncStore.Medium medium : store.toUpload(AT_ONCE, env.self())) {
                upload(medium, medium.again);
                if (hashing.size() + started.size() >= AT_ONCE) {
                    break;
                }
            }
        }
        fetch();
    }

    /**
     * The engine loads one file at a time, the one asked for last before all others. So the next is only asked for when
     * nothing is loaded, or when it is more urgent: of the open chat, or newer than all that is loaded.
     */
    private void fetch() {
        final long chat = env.openChat();
        while (chat != 0) {
            final Records.StoredFile file = choose(store.filesOf(chat, OFFERS));
            if (file == null) {
                break;
            }
            if (file.target.equals(urgent) && store.fileState(file.target) == TGHubSyncStore.LOADING || download(file)) {
                urgent = file.target;
                return;
            }
        }
        Records.StoredFile file;
        do {
            file = choose(store.notFetched(OFFERS));
        } while (file != null && !download(file));
    }

    /** The first of those that may come by themselves; photos and the like before the large ones. */
    private Records.StoredFile choose(ArrayList<Records.StoredFile> files) {
        Records.StoredFile large = null;
        for (Records.StoredFile file : files) {
            final TGHubSyncStore.Medium medium = store.medium(file.target);
            if (store.fileState(file.target) != TGHubSyncStore.LOADING) {
                if (medium == null || (medium.gone ? medium.path == null && !env.networkAllows() : medium.cleared || !env.loads(medium.dialogId, medium.kind))) {
                    store.setFileState(file.target, TGHubSyncStore.ON_DEMAND);
                    continue;
                } else if (medium.path != null && !store.replaceable(medium)) {
                    store.setFileState(file.target, TGHubSyncStore.LOADED);
                    continue;
                }
            }
            if (medium != null && medium.kind != TGHubHistoryStore.KIND_VIDEO && medium.kind != TGHubHistoryStore.KIND_FILE) {
                return file;
            }
            large = large == null ? file : large;
        }
        return large;
    }

    /** Another chat is on the screen. */
    void chatOpened() {
        host.post(this::fetch);
    }

    /** After a change of the switches or the network. */
    void reconsider() {
        host.post(() -> {
            store.reconsiderFiles();
            transfer();
        });
    }

    static long limit(int kind) {
        return kind == TGHubHistoryStore.KIND_VIDEO || kind == TGHubHistoryStore.KIND_FILE ? MOST_LARGE : MOST;
    }

    private void upload(TGHubSyncStore.Medium medium, boolean asked) {
        if (medium == null || medium.path == null || !hashing.add(medium.target)) {
            return;
        }
        final Thread thread = new Thread(() -> {
            final File file = new File(medium.path);
            final long size = file.length();
            final byte[] hash = size > 0 && size <= limit(medium.kind) ? sha256(file) : null;
            host.post(() -> {
                if (hash == null || medium.whole && !asked && store.isThere(medium, size)) {
                    hashing.remove(medium.target);
                    store.uploaded(medium.table, medium.row, TGHubSyncStore.NEVER);
                    transfer();
                    return;
                }
                // At once: a larger one that came in between would give way to this one
                final boolean again = asked || medium.whole && store.file(medium.target) != null;
                changed = false;
                host.sendNow(Command.upload(medium.target, size, hash, again), result -> {
                    if (result != Host.OK && result != Host.INVALID && result != Host.TOO_LONG) {
                        return; // the engine takes none now: it stays in the list until the engine is opened again
                    }
                    if (!hashing.remove(medium.target)) {
                        return;
                    }
                    if (result == Host.OK) {
                        // It says nothing if there is nothing to do, e.g. for media another device has erased by its kind
                        if (changed && (store.file(medium.target) == null || again)) {
                            store.uploaded(medium.table, medium.row, 1);
                            started.put(medium.target, System.nanoTime());
                        } else {
                            store.uploaded(medium.table, medium.row, TGHubSyncStore.NEVER);
                        }
                    } else {
                        store.uploaded(medium.table, medium.row, TGHubSyncStore.NEVER);
                    }
                });
            });
        }, "tghub-sync-hash");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.setDaemon(true);
        thread.start();
    }

    private static byte[] sha256(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] buffer = new byte[256 * 1024];
            for (int count; (count = in.read(buffer)) > 0; ) {
                digest.update(buffer, 0, count);
            }
            return digest.digest();
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether the engine is asked for it. */
    private boolean download(Records.StoredFile file) {
        final boolean room = store.temporary(file.blob).getParentFile().getUsableSpace() >= file.size + SPARE;
        if (!room) {
            env.failed(Progress.FILE, Progress.FILE_NO_SPACE);
        }
        if (file.size > MOST_LARGE || !room) {
            store.setFileState(file.target, TGHubSyncStore.FAILED);
            return false;
        }
        store.setFileState(file.target, TGHubSyncStore.LOADING);
        ask(file);
        return true;
    }

    /** What is said to be loading may not have been asked for any more before the end. Asked twice it goes on as it was. */
    private void resume() {
        final ArrayList<Records.StoredFile> files = store.loading();
        for (int i = files.size() - 1; i >= 0; i--) { // the one asked for last comes first
            ask(files.get(i));
        }
    }

    private void ask(Records.StoredFile file) {
        host.send(Command.download(file), result -> {
            if (result != Host.OK) { // refused for good, or the engine takes none now: then it is asked again later
                store.setFileState(file.target, result == Host.INVALID || result == Host.TOO_LONG ? TGHubSyncStore.FAILED : TGHubSyncStore.KNOWN);
            }
        });
    }

    /** The user wants this file. */
    void load(Records.Target target) {
        host.post(() -> {
            final Records.StoredFile file = store.file(target);
            if (file != null && store.fileState(target) != TGHubSyncStore.LOADING) {
                download(file);
                env.file(target);
            }
        });
    }
}
